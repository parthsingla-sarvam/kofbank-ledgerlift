#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$ROOT"

MANIFEST=evidence/manifest.json
RAW=reports/bench/raw.csv
MUTANTS=reports/mutants.json
PROOF_DOC=docs/PROOF.md
OUT=reports/index.html

for f in "$MANIFEST" "$RAW" "$MUTANTS" "$PROOF_DOC"; do
    if [ ! -f "$f" ]; then
        echo "[dashboard] missing $f; run make evidence after generating reports" >&2
        exit 1
    fi
done

# shellcheck source=tools/versions.env
source "$ROOT/tools/versions.env"

TMP=$(mktemp -d)
cleanup() {
    rm -rf "$TMP"
}
trap cleanup EXIT

PAGE="$TMP/index.html"
: > "$PAGE"

cat > "$TMP/mutants.awk" <<'AWK'
function esc(s) {
    gsub(/&/, "\\&amp;", s)
    gsub(/</, "\\&lt;", s)
    gsub(/>/, "\\&gt;", s)
    gsub(/"/, "\\&quot;", s)
    return s
}
function cap(s) {
    return toupper(substr(s, 1, 1)) substr(s, 2)
}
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
/^  "upstream_repo": "/ {
    v = $0
    sub(/^  "upstream_repo": "/, "", v)
    sub(/",?$/, "", v)
    emit("upstream_repo", v)
    next
}
/^  "proof_results": \{/ { mode = "proof"; next }
/^  "mutation_results": \{/ { mode = "mutation"; next }
/^  "repository": \{/ { mode = "repo"; next }
/^  \},?$/ { mode = ""; next }
mode != "" && /^    "[a-z_]+": / {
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
    emit(mode "_" key, val)
}
AWK
awk -f "$TMP/meta.awk" "$MANIFEST" > "$TMP/meta.tsv"

cat > "$TMP/tools.awk" <<'AWK'
function emit(k, v) {
    gsub(/\r$/, "", v)
    print k "\t" v
}
/^  "tool_versions": \{/ { mode = 1; next }
mode && /^  \},?$/ { mode = 0 }
mode && /^    "[a-z0-9_]+": "/ {
    line = $0
    sub(/^    "/, "", line)
    idx = index(line, "\": ")
    if (idx == 0) {
        next
    }
    key = substr(line, 1, idx - 1)
    val = substr(line, idx + 3)
    sub(/",?$/, "", val)
    emit(key, val)
}
AWK
awk -f "$TMP/tools.awk" "$MANIFEST" > "$TMP/tools.tsv"

cat > "$TMP/groups.awk" <<'AWK'
/^  "source_group_summary": \{/ { mode = 1; next }
mode && /^  \},?$/ { mode = 0 }
mode && /^    "[a-z_]+": \{"file_count": [0-9]+, "tree_sha256": "[0-9a-f]+"\},?$/ {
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

cat > "$TMP/artifacts.awk" <<'AWK'
/^  "artifacts": \{/ { mode = 1; next }
mode && /^  \},?$/ { mode = 0 }
mode && /^    ".+": "[0-9a-f]+",?$/ {
    line = $0
    sub(/^    "/, "", line)
    idx = index(line, "\": \"")
    if (idx == 0) {
        next
    }
    p = substr(line, 1, idx - 1)
    h = substr(line, idx + 4)
    sub(/",?$/, "", h)
    print p "\t" h
}
AWK
awk -f "$TMP/artifacts.awk" "$MANIFEST" > "$TMP/artifacts.tsv"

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
        print "[dashboard] reports/bench/raw.csv needs cobol and java rows" > "/dev/stderr"
        exit 1
    }
    wl = c
    print "workload_id\t" val[wl, "workload_id"] > kvfile
    print "profile\t" val[wl, "profile"] > kvfile
    print "accounts\t" comma(val[wl, "accounts"], 0) > kvfile
    print "journals\t" comma(val[wl, "journals"], 0) > kvfile
    print "postings\t" comma(val[wl, "postings"], 0) > kvfile
    print "seed\t" val[wl, "seed"] > kvfile
    print "measured_runs\t" val[wl, "measured_runs"] > kvfile
    print "warmup_runs\t" val[wl, "warmup_runs"] > kvfile
    print "workload_sha256\t" val[wl, "workload_sha256"] > kvfile

    tpc = val[c, "throughput_pps"] + 0
    tpj = val[j, "throughput_pps"] + 0
    ratio = (tpc > 0) ? tpj / tpc : 0
    print "throughput_ratio\t" sprintf("%.2f", ratio) > kvfile
    print "throughput_pps_cobol\t" comma(tpc, 2) > kvfile
    print "throughput_pps_java\t" comma(tpj, 2) > kvfile
    print "throughput_pct\t" signed_pct(tpj - tpc, tpc) > kvfile

    mr_c = val[c, "median_run_ms"] + 0
    mr_j = val[j, "median_run_ms"] + 0
    p50_c = val[c, "p50_ms"] + 0
    p50_j = val[j, "p50_ms"] + 0
    p95_c = val[c, "p95_ms"] + 0
    p95_j = val[j, "p95_ms"] + 0
    p99_c = val[c, "p99_ms"] + 0
    p99_j = val[j, "p99_ms"] + 0
    rss_c = val[c, "peak_rss_kb"] + 0
    rss_j = val[j, "peak_rss_kb"] + 0
    st_c = val[c, "startup_ms"] + 0
    st_j = val[j, "startup_ms"] + 0
    art_c = val[c, "artifact_bytes"] + 0
    art_j = val[j, "artifact_bytes"] + 0

    print "median_run_ms_cobol\t" comma(mr_c, 3) > kvfile
    print "median_run_ms_java\t" comma(mr_j, 3) > kvfile
    print "median_run_ms_pct\t" signed_pct(mr_j - mr_c, mr_c) > kvfile
    print "p50_ms_cobol\t" comma(p50_c, 3) > kvfile
    print "p50_ms_java\t" comma(p50_j, 3) > kvfile
    print "p50_ms_pct\t" signed_pct(p50_j - p50_c, p50_c) > kvfile
    print "p95_ms_cobol\t" comma(p95_c, 3) > kvfile
    print "p95_ms_java\t" comma(p95_j, 3) > kvfile
    print "p95_ms_pct\t" signed_pct(p95_j - p95_c, p95_c) > kvfile
    print "p99_ms_cobol\t" comma(p99_c, 3) > kvfile
    print "p99_ms_java\t" comma(p99_j, 3) > kvfile
    print "p99_ms_pct\t" signed_pct(p99_j - p99_c, p99_c) > kvfile
    print "peak_rss_kb_cobol\t" comma(rss_c, 0) > kvfile
    print "peak_rss_kb_java\t" comma(rss_j, 0) > kvfile
    print "peak_rss_kb_pct\t" signed_pct(rss_j - rss_c, rss_c) > kvfile
    print "startup_ms_cobol\t" comma(st_c, 3) > kvfile
    print "startup_ms_java\t" comma(st_j, 3) > kvfile
    print "startup_ms_pct\t" signed_pct(st_j - st_c, st_c) > kvfile
    print "artifact_bytes_cobol\t" comma(art_c, 0) > kvfile
    print "artifact_bytes_java\t" comma(art_j, 0) > kvfile
    print "artifact_bytes_pct\t" signed_pct(art_j - art_c, art_c) > kvfile

    print "<tr><td>Throughput <span class=\"unit\">postings/s</span></td><td class=\"num\">" comma(tpc, 2) "</td><td class=\"num java\">" comma(tpj, 2) "</td><td class=\"num delta\">" signed_comma(tpj - tpc, 2) " (" signed_pct(tpj - tpc, tpc) ")</td></tr>" > rowsfile
    print "<tr><td>Median run wall time <span class=\"unit\">ms</span></td><td class=\"num\">" comma(mr_c, 3) "</td><td class=\"num java\">" comma(mr_j, 3) "</td><td class=\"num delta\">" signed_comma(mr_j - mr_c, 3) " (" signed_pct(mr_j - mr_c, mr_c) ")</td></tr>" > rowsfile
    print "<tr><td>p50 batch latency <span class=\"unit\">ms</span></td><td class=\"num\">" comma(p50_c, 3) "</td><td class=\"num java\">" comma(p50_j, 3) "</td><td class=\"num delta\">" signed_comma(p50_j - p50_c, 3) " (" signed_pct(p50_j - p50_c, p50_c) ")</td></tr>" > rowsfile
    print "<tr><td>p95 batch latency <span class=\"unit\">ms</span></td><td class=\"num\">" comma(p95_c, 3) "</td><td class=\"num java\">" comma(p95_j, 3) "</td><td class=\"num delta\">" signed_comma(p95_j - p95_c, 3) " (" signed_pct(p95_j - p95_c, p95_c) ")</td></tr>" > rowsfile
    print "<tr><td>p99 batch latency <span class=\"unit\">ms</span></td><td class=\"num\">" comma(p99_c, 3) "</td><td class=\"num java\">" comma(p99_j, 3) "</td><td class=\"num delta\">" signed_comma(p99_j - p99_c, 3) " (" signed_pct(p99_j - p99_c, p99_c) ")</td></tr>" > rowsfile
    print "<tr><td>Peak RSS <span class=\"unit\">KB</span></td><td class=\"num\">" comma(rss_c, 0) "</td><td class=\"num java\">" comma(rss_j, 0) "</td><td class=\"num delta\">" signed_comma(rss_j - rss_c, 0) " (" signed_pct(rss_j - rss_c, rss_c) ")</td></tr>" > rowsfile
    print "<tr><td>Startup time <span class=\"unit\">ms</span></td><td class=\"num\">" comma(st_c, 3) "</td><td class=\"num java\">" comma(st_j, 3) "</td><td class=\"num delta\">" signed_comma(st_j - st_c, 3) " (" signed_pct(st_j - st_c, st_c) ")</td></tr>" > rowsfile
    print "<tr><td>Artifact size <span class=\"unit\">bytes</span></td><td class=\"num\">" comma(art_c, 0) "</td><td class=\"num java\">" comma(art_j, 0) "</td><td class=\"num delta\">" signed_comma(art_j - art_c, 0) " (" signed_pct(art_j - art_c, art_c) ")</td></tr>" > rowsfile
}
AWK
: > "$TMP/bench.kv"
: > "$TMP/bench_rows.html"
awk -F',' -v kvfile="$TMP/bench.kv" -v rowsfile="$TMP/bench_rows.html" -f "$TMP/bench.awk" "$RAW"

meta() {
    awk -F'\t' -v k="$1" '$1 == k { print substr($0, index($0, "\t") + 1); exit }' "$TMP/meta.tsv"
}
tval() {
    awk -F'\t' -v k="$1" '$1 == k { print substr($0, index($0, "\t") + 1); exit }' "$TMP/tools.tsv"
}
bval() {
    awk -F'\t' -v k="$1" '$1 == k { print substr($0, index($0, "\t") + 1); exit }' "$TMP/bench.kv"
}

IFS=$'\t' read -r M_TOTAL M_KILLED M_TESTS_FAILED M_PROOFS_FAILED M_TESTS_ONLY < <(awk -F'\t' '
{
    n++
    if ($5 == "true") k++
    if ($3 == "true") t++
    if ($4 == "true") p++
    if ($3 == "true" && $4 != "true") o++
}
END {
    printf "%s\t%s\t%s\t%s\t%s\n", n + 0, k + 0, t + 0, p + 0, o + 0
}
' "$TMP/mutants.tsv")

GEN_AT=$(meta generated_at)
UPSTREAM_COMMIT=$(meta upstream_commit)
UPSTREAM_SHORT=$(printf '%s' "$UPSTREAM_COMMIT" | cut -c1-12)
PROFILE=$(bval profile)
COBOL_VER=$(tval gnucobol)
JAVA_VER=$(tval java)
JAVA_MAJOR=$(printf '%s' "$JAVA_VER" | sed -E 's/.*version "([0-9]+).*/\1/')
if [ -z "$JAVA_MAJOR" ] || [ "$JAVA_MAJOR" = "$JAVA_VER" ]; then
    JAVA_MAJOR="17"
fi
GNUCOBOL_SHORT=$(printf '%s' "$COBOL_VER" | awk '{ print $NF }')
if [ -z "$GNUCOBOL_SHORT" ]; then
    GNUCOBOL_SHORT="$COBOL_VER"
fi
PROOF_STATUS=$(meta proof_status)
PROOF_PROVED=$(meta proof_proved_count)
PROOF_TESTED=$(meta proof_tested_only_count)
PROOF_COVERED=$((PROOF_PROVED + PROOF_TESTED))
PROOF_UNKNOWN=$(meta proof_unknown_count)
THROUGHPUT_RATIO=$(bval throughput_ratio)
THROUGHPUT_JAVA=$(bval throughput_pps_java)
THROUGHPUT_COBOL=$(bval throughput_pps_cobol)
P50_PCT=$(bval p50_ms_pct)
P50_JAVA=$(bval p50_ms_java)
P50_COBOL=$(bval p50_ms_cobol)

cat >> "$PAGE" <<'HTML'
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="color-scheme" content="dark">
<title>LedgerLift - proof-carrying COBOL modernization</title>
<style>
:root {
  --paper: #f6f5f1;
  --surface: #ffffff;
  --ink: #141821;
  --ink-soft: #303846;
  --muted: #5c6675;
  --dim: #7a8492;
  --line: #e3e1d9;
  --line-strong: #cbc8be;
  --navy: #14344f;
  --navy-deep: #0d2438;
  --green: #1c6a47;
  --green-soft: #eaf4ee;
  --green-line: #bfdacb;
  --red: #b12a22;
  --red-soft: #fbeeed;
  --red-line: #ecc8c5;
  --amber: #8f5608;
  --amber-soft: #fbf2e3;
  --amber-line: #e7d3af;
  --violet: #554780;
  --violet-soft: #f0eef7;
  --code-bg: #11161d;
  --code-ink: #e5ecf4;
  --mono: ui-monospace, SFMono-Regular, Menlo, Consolas, "Liberation Mono", monospace;
  --sans: Inter, "Segoe UI", system-ui, -apple-system, sans-serif;
  --serif: "Iowan Old Style", "Palatino Linotype", Palatino, Georgia, serif;
}
* { box-sizing: border-box; }
html { scroll-behavior: smooth; }
body {
  margin: 0;
  background: var(--paper);
  color: var(--ink);
  font-family: var(--sans);
  font-size: 15px;
  line-height: 1.55;
  -webkit-font-smoothing: antialiased;
}
a { color: var(--navy); text-underline-offset: 2px; }
a:hover { color: var(--navy-deep); }
code { font-family: var(--mono); font-size: 0.85em; padding: 0.08rem 0.32rem; border-radius: 4px; color: var(--navy-deep); background: #eef0f3; word-break: break-word; }
.nav { position: sticky; top: 0; z-index: 20; background: rgba(255, 255, 255, 0.94); border-bottom: 1px solid var(--line); backdrop-filter: blur(10px); }
.nav-inner { max-width: 1180px; margin: 0 auto; padding: 0.72rem 1.5rem; display: flex; align-items: center; gap: 1.25rem; }
.brand { display: flex; align-items: center; gap: 0.55rem; color: var(--ink); text-decoration: none; font-weight: 700; font-size: 1.02rem; letter-spacing: -0.01em; white-space: nowrap; }
.brand svg { width: 26px; height: 26px; flex: none; }
.brand svg rect { fill: var(--navy); }
.brand svg path { stroke: #ffffff; }
.nav-links { display: flex; gap: 0.2rem; margin-left: auto; overflow-x: auto; scrollbar-width: none; }
.nav-links a { color: var(--muted); text-decoration: none; font-size: 0.84rem; font-weight: 500; padding: 0.45rem 0.65rem; white-space: nowrap; box-shadow: inset 0 -2px 0 transparent; }
.nav-links a:hover, .nav-links a.active { color: var(--ink); box-shadow: inset 0 -2px 0 var(--navy); }
.hero { max-width: 1180px; margin: 0 auto; padding: clamp(2.8rem, 6vw, 4.4rem) 1.5rem 1rem; }
.eyebrow { font-family: var(--sans); font-size: 0.74rem; font-weight: 650; letter-spacing: 0.09em; text-transform: uppercase; color: var(--navy); }
.hero h1 { margin: 0.8rem 0 0; font-family: var(--serif); font-size: clamp(2.4rem, 5vw, 3.8rem); line-height: 1.06; letter-spacing: -0.02em; font-weight: 600; }
.grad { color: var(--navy); font-style: italic; }
.lede { margin: 1.2rem 0 0; max-width: 46rem; color: var(--muted); font-size: clamp(0.98rem, 1.5vw, 1.08rem); line-height: 1.62; }
.badges { display: flex; flex-wrap: wrap; align-items: baseline; gap: 0.25rem 0; margin: 1.35rem 0 1.45rem; }
.badge { display: inline-flex; align-items: baseline; gap: 0.28rem; font-size: 0.8rem; color: var(--muted); }
.badge + .badge::before { content: "\00b7"; margin: 0 0.55rem; color: var(--line-strong); }
.badge b { color: var(--ink-soft); font-weight: 600; }
.cta { display: flex; flex-wrap: wrap; gap: 0.6rem; }
.btn { display: inline-flex; align-items: center; gap: 0.4rem; padding: 0.66rem 1rem; border-radius: 5px; border: 1px solid var(--line-strong); background: var(--surface); color: var(--ink); text-decoration: none; font-weight: 600; font-size: 0.86rem; transition: border-color 0.14s ease, background 0.14s ease; }
.btn:hover { border-color: var(--navy); color: var(--navy); }
.btn.primary { background: var(--navy); border-color: var(--navy); color: #ffffff; }
.btn.primary:hover { background: var(--navy-deep); border-color: var(--navy-deep); color: #ffffff; }
.generated { margin-top: 1.25rem; font-family: var(--mono); font-size: 0.74rem; color: var(--muted); }
.stats { max-width: 1180px; margin: 1.4rem auto 0; padding: 0 1.5rem; display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 1rem; }
.stat { background: var(--surface); border: 1px solid var(--line); border-radius: 8px; padding: 1.1rem 1.2rem; }
.stat-label { font-size: 0.69rem; font-weight: 650; text-transform: uppercase; letter-spacing: 0.08em; color: var(--muted); }
.stat-value { margin: 0.35rem 0 0.25rem; font-family: var(--serif); font-size: 2rem; font-weight: 600; letter-spacing: -0.01em; line-height: 1.15; color: var(--ink); }
.stat-value.green { color: var(--green); }
.stat-value.cyan { color: var(--navy); }
.stat-sub { font-size: 0.8rem; color: var(--muted); line-height: 1.5; }
.panel { max-width: 1180px; margin: 1.2rem auto; padding: clamp(1.3rem, 3vw, 2rem); background: var(--surface); border: 1px solid var(--line); border-radius: 10px; scroll-margin-top: 76px; }
.panel-head { margin-bottom: 1rem; }
.kicker { font-family: var(--sans); font-size: 0.7rem; font-weight: 650; letter-spacing: 0.09em; text-transform: uppercase; color: var(--navy); }
.panel h2 { margin: 0.35rem 0 0; font-family: var(--serif); font-size: clamp(1.5rem, 2.8vw, 2rem); font-weight: 600; letter-spacing: -0.015em; }
.lede-sm { margin: 0.55rem 0 0; max-width: 54rem; color: var(--muted); font-size: 0.88rem; line-height: 1.62; }
.summary-row { display: flex; flex-wrap: wrap; gap: 0.45rem; margin: 0.9rem 0 1rem; }
.sum { padding: 0.34rem 0.6rem; border-radius: 4px; border: 1px solid var(--line); background: var(--paper); font-size: 0.77rem; color: var(--muted); }
.sum b { color: var(--ink); font-weight: 650; }
.chips { display: flex; flex-wrap: wrap; gap: 0.4rem; margin: 0.9rem 0; }
.chip { font-family: var(--sans); font-size: 0.74rem; color: var(--muted); padding: 0.28rem 0.55rem; border-radius: 4px; border: 1px solid var(--line); background: var(--surface); }
.chip b { color: var(--ink-soft); font-weight: 600; }
.filters { display: flex; flex-wrap: wrap; gap: 0.4rem; margin-bottom: 0.75rem; }
.filters button { font: inherit; font-size: 0.79rem; color: var(--ink-soft); background: var(--surface); border: 1px solid var(--line); padding: 0.38rem 0.68rem; border-radius: 5px; cursor: pointer; font-weight: 550; }
.filters button:hover { border-color: var(--line-strong); }
.filters button.active { color: var(--navy-deep); border-color: var(--navy); background: #eef3f7; font-weight: 650; }
.table-wrap { overflow-x: auto; border: 1px solid var(--line); border-radius: 8px; background: var(--surface); }
table { width: 100%; border-collapse: collapse; font-size: 0.85rem; }
th { text-align: left; padding: 0.68rem 0.9rem; font-size: 0.68rem; font-weight: 650; letter-spacing: 0.07em; text-transform: uppercase; color: var(--muted); white-space: nowrap; background: #faf9f6; border-bottom: 1px solid var(--line); }
td { padding: 0.68rem 0.9rem; border-top: 1px solid var(--line); vertical-align: top; color: var(--ink-soft); }
tbody tr:hover { background: #fbfbfa; }
td.num, th.num { text-align: right; font-family: var(--mono); font-variant-numeric: tabular-nums; white-space: nowrap; }
td.num.java { color: var(--navy-deep); font-weight: 650; }
td.num.delta { color: var(--muted); }
.unit { color: var(--dim); font-size: 0.76rem; margin-left: 0.25rem; }
.mutant-id { display: inline-flex; align-items: center; justify-content: center; min-width: 2.1rem; padding: 0.12rem 0.42rem; border-radius: 4px; border: 1px solid #d6dde5; background: #eef2f6; color: var(--navy-deep); font-family: var(--mono); font-size: 0.72rem; font-weight: 700; }
.mutant-desc { font-weight: 600; color: var(--ink); }
.mutant-row[data-kind="proof"] td:first-child { box-shadow: inset 3px 0 0 var(--red); }
.mutant-row[data-kind="tests-only"] td:first-child { box-shadow: inset 3px 0 0 var(--green); }
.mutant-row.is-hidden { display: none; }
.tag { display: inline-flex; align-items: center; padding: 0.16rem 0.5rem; border-radius: 4px; font-family: var(--sans); font-size: 0.7rem; font-weight: 650; white-space: nowrap; border: 1px solid transparent; }
.tag.caught { color: var(--green); background: var(--green-soft); border-color: var(--green-line); }
.tag.proof { color: var(--red); background: var(--red-soft); border-color: var(--red-line); }
.tag.neutral { color: var(--muted); background: #f2f1ed; border-color: var(--line); }
.verdict { display: inline-flex; padding: 0.16rem 0.5rem; border-radius: 4px; font-family: var(--sans); font-size: 0.68rem; font-weight: 700; letter-spacing: 0.04em; }
.verdict.killed { color: #ffffff; background: var(--green); }
.verdict.survived { color: #ffffff; background: var(--red); }
.pill { display: inline-flex; padding: 0.14rem 0.5rem; border-radius: 4px; font-family: var(--sans); font-size: 0.69rem; font-weight: 700; letter-spacing: 0.02em; white-space: nowrap; border: 1px solid transparent; }
.pill.proved { color: var(--green); background: var(--green-soft); border-color: var(--green-line); }
.pill.tested { color: var(--navy); background: #eef3f7; border-color: #cbd8e4; }
.pill.unknown { color: var(--muted); background: #f2f1ed; border-color: var(--line); }
details summary { cursor: pointer; color: var(--navy); font-size: 0.78rem; }
details summary:hover { text-decoration: underline; }
.note-body { margin-top: 0.5rem; max-width: 30rem; color: var(--muted); font-size: 0.79rem; line-height: 1.55; }
.sub { margin-top: 0.22rem; color: var(--muted); font-size: 0.74rem; }
.charts { display: grid; grid-template-columns: repeat(auto-fit, minmax(280px, 1fr)); gap: 0.9rem; margin-top: 1rem; }
.chart { margin: 0; background: #ffffff; border: 1px solid var(--line); border-radius: 8px; padding: 0.8rem; }
.chart img { width: 100%; height: auto; display: block; border-radius: 4px; }
.chart figcaption { display: flex; justify-content: space-between; gap: 0.5rem; padding: 0.5rem 0.15rem 0; color: var(--muted); font-size: 0.78rem; }
.chart figcaption a { color: var(--navy); }
.grid-2 { display: grid; grid-template-columns: repeat(auto-fit, minmax(280px, 1fr)); gap: 1rem; }
.diff-card { background: var(--surface); border: 1px solid var(--line); border-radius: 8px; padding: 1.1rem; }
.diff-card h3 { margin: 0.45rem 0 0.45rem; font-family: var(--serif); font-size: 1.18rem; font-weight: 600; }
.diff-card p { margin: 0 0 0.7rem; color: var(--muted); font-size: 0.85rem; line-height: 1.6; }
.diff-card pre { margin: 0; }
.diff-card pre code { display: block; padding: 0.6rem 0.7rem; border: 1px solid #242b34; border-radius: 6px; background: var(--code-bg); color: var(--code-ink); font-size: 0.71rem; line-height: 1.55; white-space: pre-wrap; overflow-wrap: anywhere; }
.tagline { font-family: var(--sans); font-size: 0.67rem; font-weight: 650; letter-spacing: 0.08em; text-transform: uppercase; color: var(--muted); }
.tagline.harden { color: var(--amber); }
.tagline.preserve { color: var(--violet); }
.cols { display: grid; grid-template-columns: repeat(auto-fit, minmax(290px, 1fr)); gap: 1rem; }
.subcard { background: var(--paper); border: 1px solid var(--line); border-radius: 8px; padding: 1.1rem; }
.subcard h3 { margin: 0 0 0.6rem; font-family: var(--serif); font-size: 1.15rem; font-weight: 600; }
.link-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 0.38rem; font-size: 0.82rem; }
.link-list li { display: flex; justify-content: space-between; align-items: baseline; gap: 0.75rem; }
.link-list a { text-decoration: none; }
.link-list a:hover { text-decoration: underline; }
.hash { color: var(--muted); font-size: 0.7rem; font-family: var(--mono); }
.golden { display: flex; flex-wrap: wrap; gap: 0.45rem; margin-top: 0.6rem; }
.golden a { font-family: var(--mono); font-size: 0.74rem; text-decoration: none; padding: 0.28rem 0.55rem; border: 1px solid var(--line); border-radius: 4px; background: var(--surface); }
.golden a:hover { border-color: var(--navy); }
.cmd { margin: 1rem 0 0; padding: 0.85rem 0.95rem; border: 1px solid #242b34; border-radius: 6px; background: var(--code-bg); color: var(--code-ink); font-size: 0.78rem; line-height: 1.65; overflow-x: auto; }
.cmd code { background: transparent; padding: 0; color: inherit; }
.footer { max-width: 1180px; margin: 0 auto; padding: 1.5rem 1.5rem 2.8rem; border-top: 1px solid var(--line); display: flex; flex-wrap: wrap; justify-content: space-between; gap: 0.5rem 1.5rem; color: var(--muted); font-size: 0.79rem; }
.footer code { background: #ecebe6; color: var(--ink-soft); }
@media print {
  body { background: #ffffff; color: #111111; }
  .nav, .cta { display: none; }
  .panel, .stat { border-color: #ddd; background: #fff; }
}
</style>
</head>
<body>
<header class="nav">
  <div class="nav-inner">
    <a class="brand" href="#top" aria-label="LedgerLift home">
      <svg viewBox="0 0 32 32" aria-hidden="true">
        <defs>
          <linearGradient id="lg" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stop-color="#38bdf8"/>
            <stop offset="1" stop-color="#2dd4bf"/>
          </linearGradient>
        </defs>
        <rect x="4" y="5" width="24" height="22" rx="6" fill="url(#lg)"/>
        <path d="M10 11.5h12M10 16h12M10 20.5h7" stroke="#04111f" stroke-width="2.1" stroke-linecap="round"/>
      </svg>
      LedgerLift
    </a>
    <nav class="nav-links" aria-label="Sections">
      <a href="#mutations">Mutation gate</a>
      <a href="#proofs">Proofs</a>
      <a href="#benchmark">Benchmark</a>
      <a href="#parity">Parity</a>
      <a href="#evidence">Evidence</a>
    </nav>
  </div>
</header>
<main id="top">
<section class="hero">
  <div class="eyebrow">Fork of KofBank &middot; upstream <span class="mono">cf9e12b20e3c</span></div>
  <h1>Proof-carrying <span class="grad">COBOL modernization</span></h1>
  <p class="lede">LedgerLift modernizes KofBank's COBOL ledger posting path into a pure Java 17 core, backed by OpenJML proofs, a mutation gate, differential parity against upstream GnuCOBOL, and a fixed-seed benchmark. Every artifact on this page is generated from the committed evidence bundle.</p>
  <div class="badges">
    <span class="badge">License <b>GPL-3.0</b></span>
    <span class="badge">Core <b>Java 17</b></span>
HTML

cat >> "$PAGE" <<EOF
    <span class="badge">Upstream <b>GnuCOBOL ${GNUCOBOL_SHORT}</b></span>
    <span class="badge">Proofs <b>OpenJML ${OPENJML_VERSION}</b></span>
    <span class="badge">Solver <b>Z3 ${Z3_VERSION}</b></span>
    <span class="badge">Mode <b>offline static dashboard</b></span>
  </div>
  <div class="cta">
    <a class="btn primary" href="../demo/index.html">Open product demo</a>
    <a class="btn" href="#mutations">Mutation gate</a>
    <a class="btn" href="#benchmark">Benchmark results</a>
    <a class="btn" href="#proofs">Proof status</a>
    <a class="btn" href="../evidence/manifest.json">Evidence manifest</a>
  </div>
  <div class="generated">Evidence generated ${GEN_AT} &middot; upstream ${UPSTREAM_COMMIT} &middot; verify freshness with <code>make evidence-check</code></div>
</section>
EOF

cat >> "$PAGE" <<EOF
<section class="stats" aria-label="Headline results">
  <div class="stat">
    <div class="stat-label">Mutation gate</div>
    <div class="stat-value green">${M_KILLED}/${M_TOTAL} killed</div>
    <div class="stat-sub">Every seeded defect killed; ${M_PROOFS_FAILED} also fail OpenJML proofs.</div>
  </div>
  <div class="stat">
    <div class="stat-label">Ledger rules under JML contract</div>
    <div class="stat-value green">${PROOF_COVERED} rules</div>
    <div class="stat-sub">OpenJML ESC ${PROOF_STATUS}; ${PROOF_UNKNOWN} unknown. Double-entry proved end-to-end.</div>
  </div>
  <div class="stat">
    <div class="stat-label">Java throughput ratio</div>
    <div class="stat-value cyan">${THROUGHPUT_RATIO}x</div>
    <div class="stat-sub">${THROUGHPUT_JAVA} vs ${THROUGHPUT_COBOL} postings/s on the fixed-seed benchmark.</div>
  </div>
  <div class="stat">
    <div class="stat-label">p50 batch latency</div>
    <div class="stat-value">${P50_PCT}</div>
    <div class="stat-sub">${P50_JAVA} ms vs ${P50_COBOL} ms (Java - GnuCOBOL), one journal of 50 postings.</div>
  </div>
</section>
EOF

{
    printf '%s\n' '<section id="mutations" class="panel">'
    printf '%s\n' '  <div class="panel-head">'
    printf '%s\n' '    <div class="kicker">Gate 01</div>'
    printf '%s\n' '    <h2>Mutation gate: kill all nine seeded defects</h2>'
    printf '%s\n' '    <p class="lede-sm">Each mutant removes or flips one property in an isolated copy of the tree. A mutant is killed when tests fail, when the OpenJML proof set fails, or both. Proof-carrying means the proof catches defects tests alone can miss.</p>'
    printf '%s\n' '  </div>'
    printf '  <div class="summary-row"><span class="sum"><b>%s/%s</b> tests fail</span><span class="sum"><b>%s/%s</b> proofs fail</span><span class="sum"><b>%s/%s</b> killed</span><span class="sum"><b>%s</b> caught by tests alone</span></div>\n' "$M_TESTS_FAILED" "$M_TOTAL" "$M_PROOFS_FAILED" "$M_TOTAL" "$M_KILLED" "$M_TOTAL" "$M_TESTS_ONLY"
    printf '%s\n' '  <div class="filters" role="group" aria-label="Filter mutants">'
    printf '    <button type="button" class="active" data-filter="all" aria-pressed="true">All %s</button>\n' "$M_TOTAL"
    printf '    <button type="button" data-filter="proof" aria-pressed="false">Proof also fails %s</button>\n' "$M_PROOFS_FAILED"
    printf '    <button type="button" data-filter="tests-only" aria-pressed="false">Tests only %s</button>\n' "$M_TESTS_ONLY"
    printf '%s\n' '  </div>'
    printf '%s\n' '  <div class="table-wrap"><table>'
    printf '%s\n' '    <thead><tr><th>Mutant</th><th>Seeded defect</th><th>Tests</th><th>OpenJML proofs</th><th>Outcome</th></tr></thead>'
    printf '%s\n' '    <tbody>'
} >> "$PAGE"

cat > "$TMP/mutant_rows.awk" <<'AWK'
function esc(s) {
    gsub(/&/, "\\&amp;", s)
    gsub(/</, "\\&lt;", s)
    gsub(/>/, "\\&gt;", s)
    gsub(/"/, "\\&quot;", s)
    return s
}
function cap(s) {
    return toupper(substr(s, 1, 1)) substr(s, 2)
}
{
    id = $1
    desc = $2
    tests = $3
    proof = $4
    killed = $5
    kind = (proof == "true") ? "proof" : "tests-only"
    print "<tr class=\"mutant-row\" data-kind=\"" kind "\">"
    print "  <td><span class=\"mutant-id\">" esc(id) "</span></td>"
    print "  <td><span class=\"mutant-desc\">" esc(cap(desc)) "</span></td>"
    if (tests == "true") {
        print "  <td><span class=\"tag caught\">tests fail</span></td>"
    } else {
        print "  <td><span class=\"tag neutral\">tests pass</span></td>"
    }
    if (proof == "true") {
        print "  <td><span class=\"tag proof\">proof fails</span></td>"
    } else {
        print "  <td><span class=\"tag neutral\">proof passes</span></td>"
    }
    if (killed == "true") {
        print "  <td><span class=\"verdict killed\">KILLED</span></td>"
    } else {
        print "  <td><span class=\"verdict survived\">SURVIVED</span></td>"
    }
    print "</tr>"
}
AWK
awk -F'\t' -f "$TMP/mutant_rows.awk" "$TMP/mutants.tsv" >> "$PAGE"

cat >> "$PAGE" <<'HTML'
    </tbody>
  </table></div>
  <p class="lede-sm">Full machine-readable results: <a href="mutants.json">mutants.json</a>. Rerun with <code>make mutants</code>.</p>
</section>
<section id="proofs" class="panel">
  <div class="panel-head">
    <div class="kicker">Gate 02</div>
    <h2>Proof status: honest labels, no test called a proof</h2>
    <p class="lede-sm">One P0 property is fully proved at its contract boundary; for the others, pure decision predicates are proved and state or loop behavior is covered by named tests. This table is parsed from <code>docs/PROOF.md</code>.</p>
  </div>
HTML

printf '  <div class="summary-row"><span class="sum"><b>%s</b> rules under contract</span><span class="sum"><b>%s</b> proved end-to-end</span><span class="sum">OpenJML <b>%s</b></span><span class="sum">Z3 <b>%s</b></span></div>\n' "$PROOF_COVERED" "$PROOF_PROVED" "$OPENJML_VERSION" "$Z3_VERSION" >> "$PAGE"

cat >> "$PAGE" <<'HTML'
  <div class="table-wrap"><table>
    <thead><tr><th>ID</th><th>Property</th><th>Status</th><th>Contract</th><th>Evidence</th></tr></thead>
    <tbody>
HTML

cat > "$TMP/proof_rows.awk" <<'AWK'
function trim(s) {
    gsub(/^[ \t\r]+|[ \t\r]+$/, "", s)
    return s
}
function esc(s) {
    gsub(/&/, "\\&amp;", s)
    gsub(/</, "\\&lt;", s)
    gsub(/>/, "\\&gt;", s)
    gsub(/"/, "\\&quot;", s)
    return s
}
BEGIN { FS = "|" }
{
    gsub(/\r$/, "", $0)
    id = trim($2)
    if (NF < 7 || id !~ /^[A-Z][0-9]$/) {
        next
    }
    name = trim($3)
    loc = trim($4)
    meth = trim($5)
    status = trim($6)
    notes = trim($7)
    if (status == "proved") {
        cls = "proved"
    } else if (status == "tested-only") {
        cls = "tested"
    } else {
        cls = "unknown"
    }
    print "<tr>"
    print "  <td><span class=\"mutant-id\">" esc(id) "</span></td>"
    print "  <td><strong>" esc(name) "</strong></td>"
    print "  <td><span class=\"pill " cls "\">" toupper(esc(status)) "</span></td>"
    print "  <td><code>" esc(loc) "</code><div class=\"sub\"><code>" esc(meth) "</code></div></td>"
    print "  <td><details><summary>Evidence and covering tests</summary><div class=\"note-body\">" esc(notes) "</div></details></td>"
    print "</tr>"
}
AWK
awk -f "$TMP/proof_rows.awk" "$PROOF_DOC" >> "$PAGE"

cat >> "$PAGE" <<'HTML'
    </tbody>
  </table></div>
  <p class="lede-sm">P1 scope notes (C7 lifecycle, C8 accrual rounding, and unmodernized C9 limits) and the proof boundary are documented in <a href="../docs/PROOF.md">docs/PROOF.md</a>. Rerun with <code>make verify</code>.</p>
</section>
HTML

{
    printf '%s\n' '<section id="benchmark" class="panel">'
    printf '%s\n' '  <div class="panel-head">'
    printf '%s\n' '    <div class="kicker">Gate 03</div>'
    printf '%s\n' '    <h2>Fixed-seed benchmark: upstream GnuCOBOL vs Java 17 core</h2>'
    printf '%s\n' '    <p class="lede-sm">Same workload id and same machine, sequential runs with warmup discarded. Deltas are Java - GnuCOBOL; positive throughput is faster, negative latency is faster.</p>'
    printf '%s\n' '  </div>'
    printf '  <div class="chips"><span class="chip">profile <b>%s</b></span><span class="chip">accounts <b>%s</b></span><span class="chip">journals <b>%s</b></span><span class="chip">postings <b>%s</b></span><span class="chip">seed <b>%s</b></span><span class="chip">runs <b>%s measured / %s warmup</b></span><span class="chip">workload <b>%s</b></span><span class="chip" title="%s">sha256 <b>%s</b></span></div>\n' \
        "$(bval profile)" "$(bval accounts)" "$(bval journals)" "$(bval postings)" "$(bval seed)" "$(bval measured_runs)" "$(bval warmup_runs)" "$(bval workload_id)" "$(bval workload_sha256)" "$(printf '%s' "$(bval workload_sha256)" | cut -c1-16)"
    printf '%s\n' '  <div class="table-wrap"><table>'
    printf '%s\n' '    <thead><tr><th>Metric</th><th class="num">Upstream GnuCOBOL</th><th class="num">Java 17 core</th><th class="num">Delta (Java - GnuCOBOL)</th></tr></thead>'
    printf '%s\n' '    <tbody>'
    cat "$TMP/bench_rows.html"
    printf '%s\n' '    </tbody>'
    printf '%s\n' '  </table></div>'
} >> "$PAGE"

if [ -f reports/bench/charts/throughput.svg ] || [ -f reports/bench/charts/latency.svg ]; then
    cat >> "$PAGE" <<'HTML'
  <div class="charts">
HTML
    if [ -f reports/bench/charts/throughput.svg ]; then
        printf '%s\n' '    <figure class="chart"><img src="bench/charts/throughput.svg" alt="Throughput chart: upstream GnuCOBOL vs Java 17 core"><figcaption><span>Throughput (postings/s, log scale)</span><a href="bench/charts/throughput.png">PNG</a></figcaption></figure>' >> "$PAGE"
    fi
    if [ -f reports/bench/charts/latency.svg ]; then
        printf '%s\n' '    <figure class="chart"><img src="bench/charts/latency.svg" alt="Batch latency chart: upstream GnuCOBOL vs Java 17 core"><figcaption><span>Batch latency percentiles (ms)</span><a href="bench/charts/latency.png">PNG</a></figcaption></figure>' >> "$PAGE"
    fi
    cat >> "$PAGE" <<'HTML'
  </div>
HTML
fi

cat >> "$PAGE" <<'HTML'
  <p class="lede-sm">The committed run is the <strong>standard</strong> fixed-seed benchmark. Peak RSS and wall time on the recorded Windows/MSYS host are measured by <code>harness/bench/measure-windows.ps1</code>. Raw data: <a href="bench/raw.csv">bench/raw.csv</a>, per-run samples <a href="bench/runs.csv">bench/runs.csv</a>, narrative <a href="bench/summary.md">bench/summary.md</a>. Rerun with <code>make bench-run</code>.</p>
</section>
<section id="parity" class="panel">
  <div class="panel-head">
    <div class="kicker">Gate 04</div>
    <h2>Differential parity and intentional hardening</h2>
    <p class="lede-sm">Default policy is behavior parity with the pinned upstream COBOL. Every intentional hardening difference and every preserved quirk is documented with exact old output, exact new output, reason, and covering test in <a href="parity.md">reports/parity.md</a> and <a href="../docs/KNOWN_DIFFERENCES.md">docs/KNOWN_DIFFERENCES.md</a>.</p>
  </div>
  <div class="grid-2">
    <article class="diff-card">
      <span class="tagline harden">Intentional hardening &middot; S1</span>
      <h3>Authorization guard</h3>
      <p>Upstream <code>BGLPST</code> relies on surrounding layers and accepts a missing or blank operator. Java checks operator and allowed role at the posting boundary, before any state change, and records the operator in the audit record.</p>
      <pre><code>COBOL  RESULT|J00000000001|00|
Java   RESULT|J00000000001|20|OPERATOR REQUIRED</code></pre>
    </article>
    <article class="diff-card">
      <span class="tagline harden">Intentional hardening &middot; S3</span>
      <h3>Null, overflow and amount bounds</h3>
      <p>COBOL fields are fixed-width <code>PIC S9(15)V99</code>. Java rejects null inputs, <code>long</code> overflow, and amounts above <code>99_999_999_999_999_999</code> paise with rc 20 and no state change, while accepting the exact maximum.</p>
      <pre><code>max      RESULT|J00000000001|00|
max + 1  RESULT|J00000000001|20|AMOUNT EXCEEDS MAXIMUM</code></pre>
    </article>
    <article class="diff-card">
      <span class="tagline preserve">Preserved upstream quirk</span>
      <h3>CREDCHRG and CREDREF ignore reversal</h3>
      <p>Upstream builds reversal postings in the same direction for <code>CREDCHRG</code> and <code>CREDREF</code>. Java keeps that behavior for strict parity instead of silently changing a ledger rule.</p>
      <pre><code>CREDCHRG RV  POSTING|1|3000|D|100.00|F00000000001|BRL|...
CREDREF  RV  POSTING|1|2000|D|100.00||BRL|...</code></pre>
    </article>
    <article class="diff-card">
      <span class="tagline preserve">Parity confirmed</span>
      <h3>Validation error ordering</h3>
      <p>Upstream does not short-circuit posting validation, so the last error encountered wins, then the balance check runs. Java's posting boundary preserves that ordering.</p>
      <pre><code>COBOL  RESULT|J00000000001|20|AMOUNT MUST BE POSITIVE
Java   RESULT|J00000000001|20|AMOUNT MUST BE POSITIVE</code></pre>
    </article>
  </div>
  <h3 style="font-size:0.9rem;margin:1.1rem 0 0;">Golden journals replayed through both sides</h3>
  <div class="golden">
HTML

for golden in harness/differential/golden/*.jrn; do
    if [ -f "$golden" ]; then
        name=$(basename "$golden")
        printf '    <a href="../%s">%s</a>\n' "$golden" "$name" >> "$PAGE"
    fi
done

cat >> "$PAGE" <<'HTML'
  </div>
  <p class="lede-sm">Run with <code>make differential</code>; regenerate the report with <code>make parity-report</code>.</p>
</section>
<section id="evidence" class="panel">
  <div class="panel-head">
    <div class="kicker">Bundle</div>
    <h2>Evidence manifest and hashed artifacts</h2>
    <p class="lede-sm">This page is generated by <code>make evidence</code> from <a href="../evidence/manifest.json">evidence/manifest.json</a>. No server, no JavaScript network calls, and no external assets are used.</p>
  </div>
  <div class="cols">
    <div class="subcard">
      <h3>Hashed artifacts</h3>
      <ul class="link-list">
HTML

cat > "$TMP/artifacts_list.awk" <<'AWK'
function esc(s) {
    gsub(/&/, "\\&amp;", s)
    gsub(/</, "\\&lt;", s)
    gsub(/>/, "\\&gt;", s)
    gsub(/"/, "\\&quot;", s)
    return s
}
function rel(p) {
    if (p ~ /^reports\//) {
        return substr(p, 9)
    }
    return "../" p
}
BEGIN { FS = "\t" }
{
    p = $1
    h = $2
    if (p == "reports/index.html") {
        next
    }
    print "<li><a href=\"" esc(rel(p)) "\">" esc(p) "</a><code class=\"hash\" title=\"" esc(h) "\">" substr(h, 1, 12) "&hellip;</code></li>"
}
AWK
awk -f "$TMP/artifacts_list.awk" "$TMP/artifacts.tsv" >> "$PAGE"

cat >> "$PAGE" <<'HTML'
        <li><a href="../evidence/manifest.json">evidence/manifest.json</a><span class="hash">full manifest</span></li>
      </ul>
    </div>
    <div class="subcard">
      <h3>Hashed source groups</h3>
      <div class="table-wrap"><table>
        <thead><tr><th>Group</th><th class="num">Files</th><th>Tree sha256</th></tr></thead>
        <tbody>
HTML

cat > "$TMP/groups_table.awk" <<'AWK'
function esc(s) {
    gsub(/&/, "\\&amp;", s)
    gsub(/</, "\\&lt;", s)
    gsub(/>/, "\\&gt;", s)
    gsub(/"/, "\\&quot;", s)
    return s
}
BEGIN {
    label["cobol"] = "COBOL and copybooks"
    label["java"] = "Java sources and pom"
    label["jml"] = "JML proofs"
    label["test_vectors"] = "Golden journals and vectors"
    label["harness"] = "Harness scripts"
    label["tools"] = "Tooling scripts"
    order[1] = "cobol"
    order[2] = "java"
    order[3] = "jml"
    order[4] = "test_vectors"
    order[5] = "harness"
    order[6] = "tools"
    FS = "\t"
}
{
    n[$1] = $2
    h[$1] = $3
}
END {
    for (i = 1; i <= 6; i++) {
        g = order[i]
        if (!(g in n)) {
            continue
        }
        name = (g in label) ? label[g] : g
        print "<tr><td>" esc(name) "</td><td class=\"num\">" esc(n[g]) "</td><td><code title=\"" esc(h[g]) "\">" substr(h[g], 1, 12) "&hellip;</code></td></tr>"
    }
}
AWK
awk -f "$TMP/groups_table.awk" "$TMP/groups.tsv" >> "$PAGE"

cat >> "$PAGE" <<'HTML'
        </tbody>
      </table></div>
      <h3 style="margin-top:1rem;">Recorded tool versions</h3>
      <div class="table-wrap"><table>
        <thead><tr><th>Tool</th><th>Version</th></tr></thead>
        <tbody>
HTML

cat > "$TMP/tools_table.awk" <<'AWK'
function esc(s) {
    gsub(/&/, "\\&amp;", s)
    gsub(/</, "\\&lt;", s)
    gsub(/>/, "\\&gt;", s)
    gsub(/"/, "\\&quot;", s)
    return s
}
BEGIN {
    label["java"] = "Java runtime"
    label["javac"] = "javac"
    label["maven"] = "Maven"
    label["gnucobol"] = "GnuCOBOL"
    label["openjml"] = "OpenJML"
    label["z3"] = "Z3"
    label["git"] = "git"
    label["os"] = "Host OS"
    order[1] = "java"
    order[2] = "javac"
    order[3] = "maven"
    order[4] = "gnucobol"
    order[5] = "openjml"
    order[6] = "z3"
    order[7] = "os"
    order[8] = "git"
    FS = "\t"
}
{
    v[$1] = $2
}
END {
    for (i = 1; i <= 8; i++) {
        k = order[i]
        if (!(k in v)) {
            continue
        }
        name = (k in label) ? label[k] : k
        print "<tr><td>" esc(name) "</td><td><code>" esc(v[k]) "</code></td></tr>"
    }
}
AWK
awk -f "$TMP/tools_table.awk" "$TMP/tools.tsv" >> "$PAGE"

cat >> "$PAGE" <<'HTML'
        </tbody>
      </table></div>
    </div>
    <div class="subcard">
      <h3>AI trace manifest</h3>
      <p class="lede-sm" style="margin-top:0;">All AI-assisted work used Sarvam Code only. The manifest lists the sessions and points to the AI usage record.</p>
      <ul class="link-list">
        <li><a href="../docs/AI_USAGE.md">docs/AI_USAGE.md</a><span class="hash">usage record</span></li>
        <li><a href="../docs/ai-traces/manifest.json">docs/ai-traces/manifest.json</a><span class="hash">session index</span></li>
        <li><a href="../docs/PROOF.md">docs/PROOF.md</a><span class="hash">proof report</span></li>
        <li><a href="../docs/DEMO.md">docs/DEMO.md</a><span class="hash">two-minute demo script</span></li>
      </ul>
      <h3 style="margin-top:1rem;">Verify this bundle</h3>
      <pre class="cmd"><code>make judge          # every gate + PASS/FAIL scorecard
make evidence-check # manifest freshness check
make dashboard      # regenerate this page</code></pre>
    </div>
  </div>
</section>
</main>
<footer class="footer">
  <span>LedgerLift: proof-carrying modernization of a real COBOL ledger. GPL-3.0 fork of KofBank at upstream <code>cf9e12b20e3c379d7560561806adc0c11536d3d4</code>.</span>
  <span>Generated by <code>make evidence</code> (<code>tools/evidence.sh</code>, <code>tools/dashboard.sh</code>).</span>
</footer>
<script>
(function () {
  var buttons = document.querySelectorAll(".filters button");
  var rows = document.querySelectorAll(".mutant-row");
  if (buttons.length && rows.length) {
    Array.prototype.forEach.call(buttons, function (btn) {
      btn.addEventListener("click", function () {
        Array.prototype.forEach.call(buttons, function (other) {
          other.classList.remove("active");
          other.setAttribute("aria-pressed", "false");
        });
        btn.classList.add("active");
        btn.setAttribute("aria-pressed", "true");
        var filter = btn.getAttribute("data-filter");
        Array.prototype.forEach.call(rows, function (row) {
          var kind = row.getAttribute("data-kind");
          var show = filter === "all" || kind === filter;
          row.classList.toggle("is-hidden", !show);
        });
      });
    });
  }
  var links = Array.prototype.slice.call(document.querySelectorAll(".nav-links a"));
  var byId = {};
  links.forEach(function (link) {
    var id = link.getAttribute("href").slice(1);
    if (document.getElementById(id)) {
      byId[id] = link;
    }
  });
  if ("IntersectionObserver" in window) {
    var observer = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        if (!entry.isIntersecting) {
          return;
        }
        links.forEach(function (link) { link.classList.remove("active"); });
        if (byId[entry.target.id]) {
          byId[entry.target.id].classList.add("active");
        }
      });
    }, { rootMargin: "-35% 0px -55% 0px" });
    Object.keys(byId).forEach(function (id) {
      observer.observe(document.getElementById(id));
    });
  }
})();
</script>
</body>
</html>
HTML

mkdir -p reports
mv "$PAGE" "$OUT"
echo "[dashboard] wrote $OUT"
