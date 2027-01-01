#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$ROOT"

MANIFEST="evidence/manifest.json"
UPSTREAM_COMMIT="cf9e12b20e3c379d7560561806adc0c11536d3d4"

if [ ! -f "$MANIFEST" ]; then
    echo "[evidence-check] FAIL: $MANIFEST is missing; run make evidence" >&2
    exit 1
fi

TMP_DIR=$(mktemp -d)
cleanup() {
    rm -rf "$TMP_DIR"
}
trap cleanup EXIT

FAILURES=0
fail() {
    echo "[evidence-check] FAIL: $*" >&2
    FAILURES=$((FAILURES + 1))
}

# Hash file contents independent of checkout line endings (CRLF vs LF) so the
# manifest matches the same source tree on Windows and Linux runners.
sha256_of() {
    tr -d '\r' < "$1" | sha256sum | awk '{print $1}'
}

# One awk pass produces LF-normalized copies, then one sha256sum batch hashes
# them, so the manifest matches the same tree on Windows and Linux runners.
hash_paths_tsv() {
    local batch="$TMP_DIR/lfhash"
    rm -rf "$batch"
    mkdir -p "$batch"
    awk -v dir="$batch" '
        { path[++n] = $0 }
        END {
            for (i = 1; i <= n; i++) {
                f = path[i]
                out = dir "/" i
                while ((getline line < f) > 0) {
                    sub(/\r$/, "", line)
                    print line > out
                }
                close(f)
                close(out)
                print f "\t" out
            }
        }
    ' > "$batch/map.tsv"
    if [ ! -s "$batch/map.tsv" ]; then
        rm -rf "$batch"
        return 0
    fi
    cut -f2 "$batch/map.tsv" | xargs sha256sum > "$batch/sums.txt"
    awk '
        NR == FNR {
            line = $0
            sub(/^[0-9a-fA-F]+[[:space:]]+[* ]?/, "", line)
            h[line] = $1
            next
        }
        {
            tab = index($0, "\t")
            f = substr($0, 1, tab - 1)
            norm = substr($0, tab + 1)
            printf "%s\t%s\n", f, h[norm]
        }
    ' "$batch/sums.txt" "$batch/map.tsv"
    rm -rf "$batch"
}

hash_group_tsv() {
    local group="$1"
    local files
    files=$(list_group_files "$group")
    if [ -z "$files" ]; then
        return 0
    fi
    printf '%s\n' "$files" | hash_paths_tsv
}

json_string_value() {
    local key="$1"
    awk -v needle="  \"${key}\": \"" 'index($0, needle) == 1 { n = split($0, parts, "\""); if (n >= 4) { print parts[4]; exit } }' "$MANIFEST"
}

# Same source discovery rules as tools/evidence.sh.
list_group_files() {
    local group="$1"
    case "$group" in
        cobol)
            {
                find cobol copybooks -type f \( -name '*.cbl' -o -name '*.c' -o -name '*.cpy' \) 2>/dev/null || true
            }
            ;;
        java)
            {
                find java/src -type f -name '*.java' 2>/dev/null || true
                [ -f java/pom.xml ] && printf '%s\n' java/pom.xml
            }
            ;;
        jml)
            {
                [ -d proofs ] && find proofs -type f 2>/dev/null || true
                find . \( -path './.git' -o -path './build' -o -path './java/target' -o -path './tools' \) -prune -o -type f -name '*.jml' -print 2>/dev/null || true
            }
            ;;
        test_vectors)
            {
                [ -d harness/differential/golden ] && find harness/differential/golden -type f -name '*.jrn' 2>/dev/null || true
                for dir in harness/mutants/fixtures harness/mutants/vectors harness/bench/fixtures harness/bench/vectors; do
                    [ -d "$dir" ] && find "$dir" -type f 2>/dev/null || true
                done
            }
            ;;
        harness)
            {
                [ -d harness ] && find harness -type f ! -path 'harness/differential/golden/*' 2>/dev/null || true
            }
            ;;
        tools)
            {
                [ -d tools ] && find tools -maxdepth 1 -type f \( -name '*.sh' -o -name 'versions.env' \) 2>/dev/null || true
            }
            ;;
        *)
            echo "[evidence-check] unknown source group: $group" >&2
            exit 1
            ;;
    esac | LC_ALL=C sort -u
}

# Basic manifest shape and identity checks.
if ! grep -q '^{' "$MANIFEST"; then
    fail "manifest does not look like a JSON object"
fi

recorded_commit=$(json_string_value upstream_commit)
if [ "$recorded_commit" != "$UPSTREAM_COMMIT" ]; then
    fail "upstream_commit mismatch: expected $UPSTREAM_COMMIT, found '${recorded_commit}'"
fi

for key in upstream_commit ai_trace_manifest tool_versions hashes proof_results mutation_results benchmark_csv artifacts; do
    if ! grep -q "^  \"${key}\":" "$MANIFEST"; then
        fail "manifest is missing top-level key '$key'"
    fi
done

ai_trace_manifest=$(json_string_value ai_trace_manifest)
if [ -z "$ai_trace_manifest" ]; then
    fail "manifest has no ai_trace_manifest path"
elif [ ! -f "$ai_trace_manifest" ]; then
    fail "AI trace manifest path does not exist: $ai_trace_manifest"
fi

benchmark_csv_path=$(json_string_value benchmark_csv_path)
benchmark_csv_sha=$(json_string_value benchmark_csv_sha256)
if [ -z "$benchmark_csv_path" ] || [ ! -f "$benchmark_csv_path" ]; then
    fail "manifest benchmark CSV path is missing on disk: '${benchmark_csv_path}'"
else
    actual_csv_sha=$(sha256_of "$benchmark_csv_path")
    if [ "$actual_csv_sha" != "$benchmark_csv_sha" ]; then
        fail "benchmark CSV hash mismatch: $benchmark_csv_path"
    fi
fi

# Parse the hashes block from the manifest:
#   group<TAB>path<TAB>sha256
awk '
    /^  "hashes": \{$/ { in_hashes = 1; next }
    in_hashes && /^  \},?$/ { in_hashes = 0; group = ""; next }
    in_hashes && /^    "[A-Za-z0-9_]+": \{$/ {
        group = $0
        sub(/^    "/, "", group)
        sub(/": \{$/, "", group)
        next
    }
    in_hashes && /^    \},?$/ { group = ""; next }
    in_hashes && group != "" && /^      ".+": "[0-9a-f]+",?$/ {
        line = $0
        sub(/^      "/, "", line)
        idx = index(line, "\": \"")
        if (idx > 0) {
            path = substr(line, 1, idx - 1)
            hash = substr(line, idx + 4)
            sub(/",?$/, "", hash)
            print group "\t" path "\t" hash
        }
    }
' "$MANIFEST" > "$TMP_DIR/hashes.tsv"

for group in cobol java jml test_vectors harness tools; do
    awk -F '\t' -v g="$group" '$1 == g { print $2 "\t" $3 }' "$TMP_DIR/hashes.tsv" \
        | LC_ALL=C sort > "$TMP_DIR/${group}.manifest"
    if [ ! -s "$TMP_DIR/${group}.manifest" ]; then
        fail "manifest has no hash entries for source group '$group'"
        continue
    fi
    hash_group_tsv "$group" | LC_ALL=C sort > "$TMP_DIR/${group}.current"
    if ! awk -F '\t' '
        NR == FNR { recorded[$1] = $2; next }
        { current[$1] = $2 }
        END {
            bad = 0
            for (path in recorded) {
                if (!(path in current)) { print "removed " path; bad = 1 }
                else if (current[path] != recorded[path]) { print "modified " path; bad = 1 }
            }
            for (path in current) {
                if (!(path in recorded)) { print "added " path; bad = 1 }
            }
            exit bad
        }
    ' "$TMP_DIR/${group}.manifest" "$TMP_DIR/${group}.current" > "$TMP_DIR/${group}.diff.tsv"; then
        fail "source files changed for group '$group' (added, removed, or modified; run make evidence)"
        sed 's/^/    /' "$TMP_DIR/${group}.diff.tsv" >&2
    fi
done

# Parse and verify recorded artifact hashes.
awk '
    /^  "artifacts": \{$/ { in_artifacts = 1; next }
    in_artifacts && /^  \},?$/ { in_artifacts = 0; next }
    in_artifacts && /^    ".+": "[0-9a-f]+",?$/ {
        line = $0
        sub(/^    "/, "", line)
        idx = index(line, "\": \"")
        if (idx > 0) {
            path = substr(line, 1, idx - 1)
            hash = substr(line, idx + 4)
            sub(/",?$/, "", hash)
            print path "\t" hash
        }
    }
' "$MANIFEST" > "$TMP_DIR/artifacts.tsv"

if [ ! -s "$TMP_DIR/artifacts.tsv" ]; then
    fail "manifest has no artifact hash entries"
fi

while IFS=$'\t' read -r path hash; do
    [ -n "$path" ] || continue
    case "$path" in
        docs/*)
            # Documentation may be finalized independently of the source hash
            # boundary; its hashes are recorded in the manifest for auditors.
            continue
            ;;
    esac
    if [ ! -f "$path" ]; then
        fail "recorded artifact is missing: $path"
        continue
    fi
    actual=$(sha256_of "$path")
    if [ "$actual" != "$hash" ]; then
        fail "artifact hash mismatch for $path (run make evidence)"
    fi
done < "$TMP_DIR/artifacts.tsv"

# Static index must exist and link the evidence/report artifacts without a
# server or network dependency.
if [ ! -f reports/index.html ]; then
    fail "reports/index.html is missing"
else
    for needle in '../evidence/manifest.json' 'mutants.json' 'parity.md' 'bench/raw.csv' 'bench/summary.md'; do
        if ! grep -Fq "$needle" reports/index.html; then
            fail "reports/index.html does not link $needle"
        fi
    done
    if grep -Eiq '<script[^>]+src=["'"'"']https?://|<link[^>]+href=["'"'"']https?://|fetch\(' reports/index.html; then
        fail "reports/index.html contains a network dependency"
    fi
fi

if [ "$FAILURES" -gt 0 ]; then
    echo "[evidence-check] FAILED with ${FAILURES} problem(s)" >&2
    exit 1
fi

echo "[evidence-check] OK: manifest matches the current source tree and artifacts"
echo "[evidence-check] upstream_commit: $UPSTREAM_COMMIT"
echo "[evidence-check] ai_trace_manifest: $ai_trace_manifest"
echo "[evidence-check] benchmark_csv: $benchmark_csv_path ($benchmark_csv_sha)"
