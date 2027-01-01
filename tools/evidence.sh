#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$ROOT"

# Local tool discovery for recorded tool versions when the caller did not
# preconfigure PATH.
for _p in /usr/bin /bin; do
    if [ -d "$_p" ]; then
        case ":$PATH:" in
            *":$_p:"*) ;;
            *) PATH="$PATH:$_p" ;;
        esac
    fi
done
if ! command -v java >/dev/null 2>&1; then
    for _d in "$ROOT"/../tools/jdk17/* "$ROOT"/../tools/jdk/*; do
        if [ -x "$_d/bin/java" ]; then
            PATH="$_d/bin:$PATH"
            break
        fi
    done
fi
if ! command -v mvn >/dev/null 2>&1 && [ -x "$ROOT/../tools/maven/apache-maven-3.9.9/bin/mvn" ]; then
    PATH="$ROOT/../tools/maven/apache-maven-3.9.9/bin:$PATH"
fi
if [ -x /c/msys64/ucrt64/bin/cobc.exe ]; then
    case ":$PATH:" in
        *"/c/msys64/ucrt64/bin:"*) ;;
        *) PATH="$PATH:/c/msys64/ucrt64/bin" ;;
    esac
fi
export PATH

UPSTREAM_COMMIT="cf9e12b20e3c379d7560561806adc0c11536d3d4"
AI_TRACE_MANIFEST="docs/AI_USAGE.md"

missing=()
for path in \
    "$AI_TRACE_MANIFEST" \
    docs/PROOF.md \
    reports/parity.md \
    reports/mutants.json \
    reports/bench/raw.csv \
    reports/bench/summary.md
do
    if [ ! -f "$path" ]; then
        missing+=("$path")
    fi
done

if [ "${#missing[@]}" -gt 0 ]; then
    echo "[evidence] missing required inputs; run the producing targets first:" >&2
    for path in "${missing[@]}"; do
        echo "  - $path" >&2
    done
    exit 1
fi

TMP_DIR=$(mktemp -d)
cleanup() {
    rm -rf "$TMP_DIR"
}
trap cleanup EXIT

# Source groups hashed into the manifest. tools/evidence-check.sh defines the
# same discovery rules so added, removed, and modified files are all detected.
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
            echo "[evidence] unknown source group: $group" >&2
            exit 1
            ;;
    esac | LC_ALL=C sort -u
}

list_charts() {
    if [ -d reports/bench/charts ]; then
        find reports/bench/charts -type f 2>/dev/null | LC_ALL=C sort
    fi
}

# Hash file contents independent of checkout line endings (CRLF vs LF) so the
# manifest matches the same source tree on Windows and Linux runners.
sha256_of() {
    tr -d '\r' < "$1" | sha256sum | awk '{print $1}'
}

# Hash a newline-delimited list of paths from stdin, emitting path<TAB>sha256
# lines. Paths in this repository contain no spaces. One awk pass produces
# LF-normalized copies, then one sha256sum batch hashes them.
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

json_escape() {
    sed -e 's/\\/\\\\/g' -e 's/"/\\"/g' -e 's/	/ /g' | tr -d '\r'
}

tool_version() {
    local cmd="$1"
    shift
    if command -v "$cmd" >/dev/null 2>&1; then
        "$cmd" "$@" 2>&1 | awk 'NR == 1' | json_escape
    else
        printf 'not available'
    fi
}

OPENJML_PINNED="21.0.30"
Z3_PINNED="4.16.0"
if [ -f tools/versions.env ]; then
    OPENJML_PINNED=$( (set -a; . tools/versions.env; printf '%s' "${OPENJML_VERSION:-21.0.30}") )
    Z3_PINNED=$( (set -a; . tools/versions.env; printf '%s' "${Z3_VERSION:-4.16.0}") )
fi

JAVA_VERSION=$(tool_version java -version)
JAVAC_VERSION=$(tool_version javac -version)
MAVEN_VERSION=$(tool_version mvn -version)
COBOL_VERSION=$(tool_version cobc --version)
GIT_VERSION=$(tool_version git --version)
OS_NAME=$(uname -srm 2>/dev/null | json_escape || printf 'unknown')
GIT_BRANCH=$(git rev-parse --abbrev-ref HEAD 2>/dev/null || printf 'unknown')
GIT_HEAD=$(git rev-parse HEAD 2>/dev/null || printf 'unknown')
GENERATED_AT=$(date -u '+%Y-%m-%dT%H:%M:%SZ')

for group in cobol java jml test_vectors harness tools; do
    hash_group_tsv "$group" | LC_ALL=C sort > "$TMP_DIR/${group}.tsv"
done

# Proof results: prefer the OpenJML log if present, otherwise record the
# property statuses from docs/PROOF.md.
PROOF_LOG="build/openjml/openjml-esc.log"
proof_log_present=false
proof_log_hash=""
proof_status="documented"
if [ -f "$PROOF_LOG" ]; then
    proof_log_present=true
    # Normalize the timing fields OpenJML prints so the hash is reproducible
    # across proof runs of the same proof set.
    proof_log_hash=$(sed -E 's/\[[0-9.]+ secs\]//g; s/^[[:space:]]*DURATION:.*$//' "$PROOF_LOG" | tr -d '\r' | sha256sum | awk '{print $1}')
    if grep -q 'ESC passed' "$PROOF_LOG"; then
        if grep -Eiq 'unproven|error:|fatal' "$PROOF_LOG"; then
            proof_status="failed"
        else
            proof_status="passed"
        fi
    else
        proof_status="failed"
    fi
fi

PROOF_PROPERTIES="$TMP_DIR/proof_properties.tsv"
: > "$PROOF_PROPERTIES"
proof_proved=0
proof_tested_only=0
proof_unknown=0
for id in C1 C2 C3 C4 C5 C6 S1 S2 S3; do
    row=$(grep -E "^\|[[:space:]]*${id}[[:space:]]*\|" docs/PROOF.md | awk 'NR == 1' || true)
    if [ -z "$row" ]; then
        continue
    fi
    if printf '%s\n' "$row" | grep -q 'tested-only'; then
        status="tested-only"
        proof_tested_only=$((proof_tested_only + 1))
    elif printf '%s\n' "$row" | grep -q 'proved'; then
        status="proved"
        proof_proved=$((proof_proved + 1))
    else
        status="unknown"
        proof_unknown=$((proof_unknown + 1))
    fi
    printf '%s\t%s\n' "$id" "$status" >> "$PROOF_PROPERTIES"
done

MUTANTS_NORM="$TMP_DIR/mutants.json"
tr -d '\r' < reports/mutants.json > "$MUTANTS_NORM"
mutant_entries=$( (grep -o '"killed"' "$MUTANTS_NORM" || true) | wc -l | tr -d ' ' )
mutant_killed_true=$( (grep -oE '"killed"[[:space:]]*:[[:space:]]*true' "$MUTANTS_NORM" || true) | wc -l | tr -d ' ' )
mutant_proof_failed_true=$( (grep -oE '"proof_failed"[[:space:]]*:[[:space:]]*true' "$MUTANTS_NORM" || true) | wc -l | tr -d ' ' )
mutant_tests_failed_true=$( (grep -oE '"tests_failed"[[:space:]]*:[[:space:]]*true' "$MUTANTS_NORM" || true) | wc -l | tr -d ' ' )

mkdir -p evidence reports

# Static evidence index. No server, no network fetch, no external assets.
INDEX_TMP="$TMP_DIR/index.html"
{
    cat <<'HTML'
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>LedgerLift evidence bundle</title>
<style>
body { font-family: system-ui, -apple-system, "Segoe UI", sans-serif; margin: 2rem auto; max-width: 56rem; line-height: 1.5; color: #1b1f23; }
h1 { font-size: 1.6rem; }
h2 { font-size: 1.15rem; margin-top: 1.75rem; }
li { margin: 0.35rem 0; }
code { background: #f2f4f7; padding: 0.1rem 0.3rem; border-radius: 3px; }
a { color: #0b57d0; }
.note { color: #57606a; }
</style>
</head>
<body>
<h1>LedgerLift evidence bundle</h1>
<p>Static index for the proof-carrying LedgerLift modernization. Every link is a relative file link; the page has no server-side dependency, no JavaScript fetch, and no external assets.</p>
<ul>
  <li><a href="../evidence/manifest.json">evidence/manifest.json</a> &mdash; upstream commit, source hashes, tool versions, proof results, mutation results, benchmark CSV hash, AI trace manifest</li>
  <li><a href="mutants.json">reports/mutants.json</a> &mdash; mutation gate results</li>
  <li><a href="parity.md">reports/parity.md</a> &mdash; parity versus hardening report</li>
  <li><a href="bench/raw.csv">reports/bench/raw.csv</a> &mdash; raw benchmark measurements</li>
  <li><a href="bench/summary.md">reports/bench/summary.md</a> &mdash; benchmark comparison summary</li>
  <li><a href="bench/charts/">reports/bench/charts/</a> &mdash; benchmark charts</li>
  <li><a href="../docs/PROOF.md">docs/PROOF.md</a> &mdash; property proof status</li>
  <li><a href="../docs/KNOWN_DIFFERENCES.md">docs/KNOWN_DIFFERENCES.md</a> &mdash; known differences</li>
  <li><a href="../docs/AI_USAGE.md">docs/AI_USAGE.md</a> &mdash; AI usage and trace manifest</li>
  <li><a href="../docs/DEMO.md">docs/DEMO.md</a> &mdash; two-minute demo script</li>
</ul>
<h2>Benchmark charts</h2>
<ul>
HTML
    CHART_COUNT=0
    while IFS= read -r chart; do
        [ -n "$chart" ] || continue
        CHART_COUNT=$((CHART_COUNT + 1))
        rel=${chart#reports/}
        printf '  <li><a href="%s">%s</a></li>\n' "$rel" "$chart"
    done < <(list_charts)
    if [ "$CHART_COUNT" -eq 0 ]; then
        printf '  <li class="note">No chart files found under reports/bench/charts/ yet.</li>\n'
    fi
    cat <<'HTML'
</ul>
<p class="note">Generated by <code>make evidence</code> (tools/evidence.sh). Verify freshness with <code>make evidence-check</code>.</p>
</body>
</html>
HTML
} > "$INDEX_TMP"
mv "$INDEX_TMP" reports/index.html

MANIFEST_TMP="$TMP_DIR/manifest.json"

emit_hashes_group() {
    local group="$1"
    local first=1
    local file hash
    printf '    "%s": {' "$group"
    while IFS=$'\t' read -r file hash; do
        [ -n "$file" ] || continue
        if [ "$first" -eq 1 ]; then
            printf '\n      "%s": "%s"' "$file" "$hash"
            first=0
        else
            printf ',\n      "%s": "%s"' "$file" "$hash"
        fi
    done < "$TMP_DIR/${group}.tsv"
    printf '\n    }'
}

emit_group_summary() {
    local first=1
    local group count tree
    printf '  "source_group_summary": {\n'
    for group in cobol java jml test_vectors harness tools; do
        count=$(wc -l < "$TMP_DIR/${group}.tsv" | tr -d ' ')
        tree=$(awk -F '\t' '{ print $2 "  " $1 }' "$TMP_DIR/${group}.tsv" | sha256sum | awk '{print $1}')
        if [ "$first" -eq 1 ]; then
            printf '    "%s": {"file_count": %s, "tree_sha256": "%s"}' "$group" "$count" "$tree"
            first=0
        else
            printf ',\n    "%s": {"file_count": %s, "tree_sha256": "%s"}' "$group" "$count" "$tree"
        fi
    done
    printf '\n  },'
}

emit_proof_properties() {
    local first=1
    local id status
    printf '    "properties": {'
    while IFS=$'\t' read -r id status; do
        [ -n "$id" ] || continue
        if [ "$first" -eq 1 ]; then
            printf '\n      "%s": "%s"' "$id" "$status"
            first=0
        else
            printf ',\n      "%s": "%s"' "$id" "$status"
        fi
    done < "$PROOF_PROPERTIES"
    printf '\n    }'
}

emit_charts() {
    local first=1
    local chart
    printf '    "charts": ['
    while IFS= read -r chart; do
        [ -n "$chart" ] || continue
        if [ "$first" -eq 1 ]; then
            printf '\n      "%s"' "$chart"
            first=0
        else
            printf ',\n      "%s"' "$chart"
        fi
    done < <(list_charts)
    if [ "$first" -eq 0 ]; then
        printf '\n    ]'
    else
        printf ']'
    fi
}

ARTIFACT_PATHS=(
    reports/mutants.json
    reports/parity.md
    reports/bench/raw.csv
    reports/bench/runs.csv
    reports/bench/summary.md
    reports/index.html
    docs/PROOF.md
    docs/AI_USAGE.md
    docs/KNOWN_DIFFERENCES.md
    docs/DEMO.md
    docs/ai-traces/manifest.json
)

ARTIFACT_TSV="$TMP_DIR/artifacts.tsv"
: > "$ARTIFACT_TSV"
ARTIFACT_COUNT=0
for path in "${ARTIFACT_PATHS[@]}"; do
    if [ -f "$path" ]; then
        printf '%s\n' "$path"
        ARTIFACT_COUNT=$((ARTIFACT_COUNT + 1))
    fi
done > "$TMP_DIR/artifact_paths.txt"
while IFS= read -r chart; do
    if [ -n "$chart" ] && [ -f "$chart" ]; then
        printf '%s\n' "$chart" >> "$TMP_DIR/artifact_paths.txt"
        ARTIFACT_COUNT=$((ARTIFACT_COUNT + 1))
    fi
done < <(list_charts)
if [ "$ARTIFACT_COUNT" -gt 0 ]; then
    while IFS= read -r artifact; do
        [ -n "$artifact" ] || continue
        printf '%s\t%s\n' "$artifact" "$(sha256_of "$artifact")" >> "$ARTIFACT_TSV"
    done < "$TMP_DIR/artifact_paths.txt"
fi

emit_artifacts() {
    local first=1
    local path hash
    printf '  "artifacts": {'
    while IFS=$'\t' read -r path hash; do
        [ -n "$path" ] || continue
        if [ "$first" -eq 1 ]; then
            printf '\n    "%s": "%s"' "$path" "$hash"
            first=0
        else
            printf ',\n    "%s": "%s"' "$path" "$hash"
        fi
    done < "$ARTIFACT_TSV"
    printf '\n  }'
}

RAW_CSV_HASH=$(sha256_of reports/bench/raw.csv)
SUMMARY_HASH=$(sha256_of reports/bench/summary.md)
MUTANTS_HASH=$(sha256_of reports/mutants.json)

{
    cat <<EOF
{
  "schema": "ledgerlift-evidence-v1",
  "generated_at": "${GENERATED_AT}",
  "upstream_repo": "https://github.com/melmonfre/kofbank",
  "upstream_commit": "${UPSTREAM_COMMIT}",
  "repository": {
    "branch": "${GIT_BRANCH}",
    "commit": "${GIT_HEAD}"
  },
  "ai_trace_manifest": "${AI_TRACE_MANIFEST}",
  "ai_trace_manifest_path": "${AI_TRACE_MANIFEST}",
  "ai_trace_index": "docs/ai-traces/manifest.json",
  "tool_versions": {
    "java": "${JAVA_VERSION}",
    "javac": "${JAVAC_VERSION}",
    "maven": "${MAVEN_VERSION}",
    "gnucobol": "${COBOL_VERSION}",
    "openjml": "${OPENJML_PINNED} (pinned; tools/versions.env)",
    "z3": "${Z3_PINNED} (pinned; tools/versions.env)",
    "git": "${GIT_VERSION}",
    "os": "${OS_NAME}"
  },
EOF
    emit_group_summary
    printf '\n  "hashes": {\n'
    first_group=1
    for group in cobol java jml test_vectors harness tools; do
        if [ "$first_group" -eq 1 ]; then
            first_group=0
        else
            printf ',\n'
        fi
        emit_hashes_group "$group"
    done
    printf '\n  },\n'
    cat <<EOF
  "proof_results": {
    "status": "${proof_status}",
    "tool": "OpenJML ${OPENJML_PINNED}",
    "command": "tools/run-openjml.sh (make verify)",
    "proof_doc": "docs/PROOF.md",
    "log_path": "${PROOF_LOG}",
    "log_present": ${proof_log_present},
    "log_sha256": "${proof_log_hash}",
    "proved_count": ${proof_proved},
    "tested_only_count": ${proof_tested_only},
    "unknown_count": ${proof_unknown},
EOF
    emit_proof_properties
    printf '\n  },\n'
    cat <<EOF
  "mutation_results": {
    "report_path": "reports/mutants.json",
    "report_sha256": "${MUTANTS_HASH}",
    "entries": ${mutant_entries},
    "killed_true": ${mutant_killed_true},
    "proof_failed_true": ${mutant_proof_failed_true},
    "tests_failed_true": ${mutant_tests_failed_true},
    "report":
EOF
    cat "$MUTANTS_NORM"
    printf '\n  },\n'
    cat <<EOF
  "benchmark_csv": {
    "path": "reports/bench/raw.csv",
    "sha256": "${RAW_CSV_HASH}"
  },
  "benchmark_csv_path": "reports/bench/raw.csv",
  "benchmark_csv_sha256": "${RAW_CSV_HASH}",
  "benchmark": {
    "csv_path": "reports/bench/raw.csv",
    "csv_sha256": "${RAW_CSV_HASH}",
    "summary_path": "reports/bench/summary.md",
    "summary_sha256": "${SUMMARY_HASH}",
    "charts_directory": "reports/bench/charts",
EOF
    emit_charts
    printf '\n  },\n'
    emit_artifacts
    printf ',\n'
    cat <<EOF
  "reports": {
    "index": "reports/index.html",
    "parity": "reports/parity.md",
    "mutants": "reports/mutants.json",
    "benchmark_raw_csv": "reports/bench/raw.csv",
    "benchmark_summary": "reports/bench/summary.md"
  }
}
EOF
} > "$MANIFEST_TMP"

mv "$MANIFEST_TMP" evidence/manifest.json

echo "[evidence] wrote evidence/manifest.json"
echo "[evidence] wrote reports/index.html"
echo "[evidence] upstream commit: ${UPSTREAM_COMMIT}"
echo "[evidence] source files hashed: cobol=$(wc -l < "$TMP_DIR/cobol.tsv" | tr -d ' ') java=$(wc -l < "$TMP_DIR/java.tsv" | tr -d ' ') jml=$(wc -l < "$TMP_DIR/jml.tsv" | tr -d ' ') test_vectors=$(wc -l < "$TMP_DIR/test_vectors.tsv" | tr -d ' ')"
