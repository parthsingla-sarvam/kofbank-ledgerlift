#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$ROOT"

MANIFEST=evidence/manifest.json
RAW=reports/bench/raw.csv
MUTANTS=reports/mutants.json
GOLDEN=demo/golden-outputs.json
OUT=demo/demo-data.js

for f in "$MANIFEST" "$RAW" "$MUTANTS" "$GOLDEN"; do
    if [ ! -f "$f" ]; then
        echo "[demo-page] missing $f; run make evidence / make bench-smoke first" >&2
        exit 1
    fi
done

TMP=$(mktemp -d)
cleanup() {
    rm -rf "$TMP"
}
trap cleanup EXIT

cat > "$TMP/mutants.awk" <<'AWK'
/"property":/ {
    line = $0
    sub(/^[^:]*: *"/, "", line)
    sub(/",?$/, "", line)
    prop = line
    next
}
/"tests_failed":/ {
    line = $0
    sub(/^[^:]*: */, "", line)
    sub(/,?$/, "", line)
    tf = line
    next
}
/"proof_failed":/ {
    line = $0
    sub(/^[^:]*: */, "", line)
    sub(/,?$/, "", line)
    pf = line
    next
}
/"killed":/ {
    line = $0
    sub(/^[^:]*: */, "", line)
    sub(/,?$/, "", line)
    killed = line
    id = prop
    sub(/ .*/, "", id)
    desc = prop
    sub(/^[^ ]+ /, "", desc)
    gsub(/\\/, "\\\\", desc)
    gsub(/"/, "\\\"", desc)
    print id "\t" desc "\t" tf "\t" pf "\t" killed
    next
}
AWK
tr -d '\r' < "$MUTANTS" | awk -f "$TMP/mutants.awk" > "$TMP/mutants.tsv"

cat > "$TMP/meta.awk" <<'AWK'
function emit(k, v) {
    gsub(/\r$/, "", v)
    print k "\t" v
}
/^  "generated_at": "/ {
    v = $0
    sub(/^  "generated_at": "/, "", v)
    sub(/",?$/, "", v)
    emit("generated_at", v)
    next
}
/^  "upstream_commit": "/ {
    v = $0
    sub(/^  "upstream_commit": "/, "", v)
    sub(/",?$/, "", v)
    emit("upstream_commit", v)
    next
}
/^  "proof_results": \{/ { mode = "proof"; next }
/^  \},?$/ { mode = ""; next }
mode == "proof" && /^    "[a-z_]+": / {
    line = $0
    sub(/^    "/, "", line)
    idx = index(line, "\": ")
    if (idx == 0) {
        next
    }
    key = substr(line, 1, idx - 1)
    val = substr(line, idx + 3)
    sub(/,$/, "", val)
    if (substr(val, 1, 1) == "\"" && substr(val, length(val), 1) == "\"") {
        val = substr(val, 2, length(val) - 2)
    }
    emit("proof_" key, val)
}
AWK
awk -f "$TMP/meta.awk" "$MANIFEST" > "$TMP/meta.tsv"

cat > "$TMP/props.awk" <<'AWK'
/^    "properties": \{/ { on = 1; next }
on && /^    \},?$/ { on = 0; next }
on && /^      "[A-Z][0-9]": "[a-z-]+",?$/ {
    line = $0
    sub(/^      "/, "", line)
    id = line
    sub(/".*$/, "", id)
    status = line
    sub(/^.*": "/, "", status)
    sub(/",?$/, "", status)
    print id "\t" status
}
AWK
awk -f "$TMP/props.awk" "$MANIFEST" > "$TMP/props.tsv"

cat > "$TMP/groups.awk" <<'AWK'
/^  "source_group_summary": \{/ { on = 1; next }
on && /^  \},?$/ { on = 0; next }
on && /^    "[a-z_]+": \{"file_count": [0-9]+, "tree_sha256": "[0-9a-f]+"\},?$/ {
    line = $0
    sub(/^    "/, "", line)
    group = line
    sub(/".*$/, "", group)
    n = line
    sub(/^.*"file_count": /, "", n)
    sub(/,.*$/, "", n)
    h = line
    sub(/^.*"tree_sha256": "/, "", h)
    sub(/".*$/, "", h)
    print group "\t" n "\t" h
}
AWK
awk -f "$TMP/groups.awk" "$MANIFEST" > "$TMP/groups.tsv"

cat > "$TMP/bench.awk" <<'AWK'
function comma(x, dec,   s, neg, dp, whole, frac, out, i, len) {
    s = sprintf("%.*f", dec, x + 0)
    neg = 0
    if (substr(s, 1, 1) == "-") {
        neg = 1
        s = substr(s, 2)
    }
    dp = index(s, ".")
    if (dp > 0) {
        whole = substr(s, 1, dp - 1)
        frac = substr(s, dp)
    } else {
        whole = s
        frac = ""
    }
    len = length(whole)
    out = ""
    for (i = 1; i <= len; i++) {
        out = out substr(whole, i, 1)
        if ((len - i) % 3 == 0 && i < len) {
            out = out ","
        }
    }
    return (neg ? "-" : "") out frac
}
function signed_comma(x, dec) {
    if (x + 0 < 0) {
        return comma(x, dec)
    }
    return "+" comma(x, dec)
}
function signed_pct(delta, base,   p) {
    if (base + 0 == 0) {
        return "n/a"
    }
    p = delta / base * 100
    if (p < 0) {
        return comma(p, 1) "%"
    }
    return "+" comma(p, 1) "%"
}
NR == 1 {
    sub(/\r$/, "", $0)
    for (i = 1; i <= NF; i++) {
        col[$i] = i
    }
    next
}
{
    sub(/\r$/, "", $0)
    impl = $col["implementation"]
    if (impl != "cobol" && impl != "java") {
        next
    }
    seen[impl] = 1
    for (name in col) {
        val[impl, name] = $col[name]
    }
}
END {
    c = "cobol"
    j = "java"
    if (!seen[c] || !seen[j]) {
        print "[demo-page] reports/bench/raw.csv needs cobol and java rows" > "/dev/stderr"
        exit 1
    }
    tpc = val[c, "throughput_pps"] + 0
    tpj = val[j, "throughput_pps"] + 0
    ratio = (tpc > 0) ? tpj / tpc : 0
    p50c = val[c, "p50_ms"] + 0
    p50j = val[j, "p50_ms"] + 0
    rssc = val[c, "peak_rss_kb"] + 0
    rssj = val[j, "peak_rss_kb"] + 0
    stc = val[c, "startup_ms"] + 0
    stj = val[j, "startup_ms"] + 0
    artc = val[c, "artifact_bytes"] + 0
    artj = val[j, "artifact_bytes"] + 0
    mrc = val[c, "median_run_ms"] + 0
    mrj = val[j, "median_run_ms"] + 0
    print "{"
    print "    \"profile\": \"" val[c, "profile"] "\","
    print "    \"workloadId\": \"" val[c, "workload_id"] "\","
    print "    \"accounts\": \"" comma(val[c, "accounts"], 0) "\","
    print "    \"journals\": \"" comma(val[c, "journals"], 0) "\","
    print "    \"postings\": \"" comma(val[c, "postings"], 0) "\","
    print "    \"seed\": \"" val[c, "seed"] "\","
    print "    \"measuredRuns\": \"" val[c, "measured_runs"] "\","
    print "    \"warmupRuns\": \"" val[c, "warmup_runs"] "\","
    print "    \"workloadSha256\": \"" val[c, "workload_sha256"] "\","
    print "    \"ratio\": \"" sprintf("%.2f", ratio) "\","
    print "    \"throughputCobol\": \"" comma(tpc, 2) "\","
    print "    \"throughputJava\": \"" comma(tpj, 2) "\","
    print "    \"throughputPct\": \"" signed_pct(tpj - tpc, tpc) "\","
    print "    \"p50Cobol\": \"" comma(p50c, 3) "\","
    print "    \"p50Java\": \"" comma(p50j, 3) "\","
    print "    \"p50Pct\": \"" signed_pct(p50j - p50c, p50c) "\","
    print "    \"medianCobol\": \"" comma(mrc, 3) "\","
    print "    \"medianJava\": \"" comma(mrj, 3) "\","
    print "    \"medianPct\": \"" signed_pct(mrj - mrc, mrc) "\","
    print "    \"rssCobol\": \"" comma(rssc, 0) "\","
    print "    \"rssJava\": \"" comma(rssj, 0) "\","
    print "    \"rssPct\": \"" signed_pct(rssj - rssc, rssc) "\","
    print "    \"startupCobol\": \"" comma(stc, 3) "\","
    print "    \"startupJava\": \"" comma(stj, 3) "\","
    print "    \"startupPct\": \"" signed_pct(stj - stc, stc) "\","
    print "    \"artifactCobol\": \"" comma(artc, 0) "\","
    print "    \"artifactJava\": \"" comma(artj, 0) "\","
    print "    \"artifactPct\": \"" signed_pct(artj - artc, artc) "\","
    print "    \"rows\": ["
    printf "      {\"label\": \"Throughput\", \"unit\": \"postings/s\", \"cobol\": \"%s\", \"java\": \"%s\", \"delta\": \"%s (%s)\"},\n", comma(tpc, 2), comma(tpj, 2), signed_comma(tpj - tpc, 2), signed_pct(tpj - tpc, tpc)
    printf "      {\"label\": \"Median run wall time\", \"unit\": \"ms\", \"cobol\": \"%s\", \"java\": \"%s\", \"delta\": \"%s (%s)\"},\n", comma(mrc, 3), comma(mrj, 3), signed_comma(mrj - mrc, 3), signed_pct(mrj - mrc, mrc)
    printf "      {\"label\": \"p50 batch latency\", \"unit\": \"ms\", \"cobol\": \"%s\", \"java\": \"%s\", \"delta\": \"%s (%s)\"},\n", comma(p50c, 3), comma(p50j, 3), signed_comma(p50j - p50c, 3), signed_pct(p50j - p50c, p50c)
    printf "      {\"label\": \"p95 batch latency\", \"unit\": \"ms\", \"cobol\": \"%s\", \"java\": \"%s\", \"delta\": \"%s (%s)\"},\n", comma(val[c, "p95_ms"], 3), comma(val[j, "p95_ms"], 3), signed_comma(val[j, "p95_ms"] - val[c, "p95_ms"], 3), signed_pct(val[j, "p95_ms"] - val[c, "p95_ms"], val[c, "p95_ms"])
    printf "      {\"label\": \"p99 batch latency\", \"unit\": \"ms\", \"cobol\": \"%s\", \"java\": \"%s\", \"delta\": \"%s (%s)\"},\n", comma(val[c, "p99_ms"], 3), comma(val[j, "p99_ms"], 3), signed_comma(val[j, "p99_ms"] - val[c, "p99_ms"], 3), signed_pct(val[j, "p99_ms"] - val[c, "p99_ms"], val[c, "p99_ms"])
    printf "      {\"label\": \"Peak RSS\", \"unit\": \"KB\", \"cobol\": \"%s\", \"java\": \"%s\", \"delta\": \"%s (%s)\"},\n", comma(rssc, 0), comma(rssj, 0), signed_comma(rssj - rssc, 0), signed_pct(rssj - rssc, rssc)
    printf "      {\"label\": \"Startup time\", \"unit\": \"ms\", \"cobol\": \"%s\", \"java\": \"%s\", \"delta\": \"%s (%s)\"},\n", comma(stc, 3), comma(stj, 3), signed_comma(stj - stc, 3), signed_pct(stj - stc, stc)
    printf "      {\"label\": \"Artifact size\", \"unit\": \"bytes\", \"cobol\": \"%s\", \"java\": \"%s\", \"delta\": \"%s (%s)\"}\n", comma(artc, 0), comma(artj, 0), signed_comma(artj - artc, 0), signed_pct(artj - artc, artc)
    print "    ]"
    print "  }"
}
AWK
tr -d '\r' < "$RAW" | awk -F',' -f "$TMP/bench.awk" > "$TMP/bench.js"

meta() {
    awk -F'\t' -v k="$1" '$1 == k { print substr($0, index($0, "\t") + 1); exit }' "$TMP/meta.tsv"
}

counts=$(awk -F'\t' '
{
    n++
    if ($5 == "true") k++
    if ($3 == "true") t++
    if ($4 == "true") p++
    if ($3 == "true" && $4 != "true") o++
}
END {
    printf "%s\t%s\t%s\t%s\t%s", n + 0, k + 0, t + 0, p + 0, o + 0
}
' "$TMP/mutants.tsv")
IFS=$'\t' read -r M_TOTAL M_KILLED M_TESTS_FAILED M_PROOFS_FAILED M_TESTS_ONLY <<< "$counts"

GEN_AT=$(meta generated_at)
UPSTREAM=$(meta upstream_commit)
PROOF_STATUS=$(meta proof_status)
PROOF_PROVED=$(meta proof_proved_count)
PROOF_TESTED=$(meta proof_tested_only_count)
PROOF_UNKNOWN=$(meta proof_unknown_count)

mkdir -p demo
{
    printf 'window.LEDGERLIFT_GOLDEN = '
    cat "$GOLDEN"
    printf ';\n\n'
    printf 'window.LEDGERLIFT_DEMO = {\n'
    printf '  "generatedAt": "%s",\n' "$GEN_AT"
    printf '  "upstreamCommit": "%s",\n' "$UPSTREAM"
    printf '  "proof": {\n'
    printf '    "status": "%s",\n' "$PROOF_STATUS"
    printf '    "proved": %s,\n' "$PROOF_PROVED"
    printf '    "testedOnly": %s,\n' "$PROOF_TESTED"
    printf '    "unknown": %s,\n' "$PROOF_UNKNOWN"
    printf '    "properties": [\n'
    awk -F'\t' 'BEGIN { first = 1 } { if (!first) { print "," } printf "      {\"id\": \"%s\", \"status\": \"%s\"}", $1, $2; first = 0 } END { print "" }' "$TMP/props.tsv"
    printf '    ]\n'
    printf '  },\n'
    printf '  "mutationSummary": {\n'
    printf '    "total": %s,\n' "$M_TOTAL"
    printf '    "killed": %s,\n' "$M_KILLED"
    printf '    "testsFailed": %s,\n' "$M_TESTS_FAILED"
    printf '    "proofFailed": %s,\n' "$M_PROOFS_FAILED"
    printf '    "testsOnly": %s\n' "$M_TESTS_ONLY"
    printf '  },\n'
    printf '  "mutants": [\n'
    awk -F'\t' 'BEGIN { first = 1 } { if (!first) { print "," } printf "    {\"id\": \"%s\", \"name\": \"%s\", \"testsFailed\": %s, \"proofFailed\": %s, \"killed\": %s}", $1, $2, $3, $4, $5; first = 0 } END { print "" }' "$TMP/mutants.tsv"
    printf '  ],\n'
    printf '  "benchmark": '
    cat "$TMP/bench.js"
    printf ',\n'
    printf '  "sourceGroups": [\n'
    awk -F'\t' 'BEGIN { first = 1 } { if (!first) { print "," } printf "    {\"group\": \"%s\", \"files\": %s, \"treeSha256\": \"%s\"}", $1, $2, $3; first = 0 } END { print "" }' "$TMP/groups.tsv"
    printf '  ]\n'
    printf '};\n'
} > "$OUT"

echo "[demo-page] wrote $OUT"
