#!/usr/bin/env bash
# LedgerLift benchmark harness: upstream GnuCOBOL posting core vs Java 17 core.
#
# Usage: bash harness/bench/run.sh [standard|full]
#
# Both implementations consume the same deterministic fixed-seed workload file
# and time one posting-core call per journal. Results are written to
# reports/bench/raw.csv, reports/bench/summary.md and reports/bench/charts/.
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
cd "$ROOT"

PROFILE=${1:-standard}
case "$PROFILE" in
    standard|smoke)
        PROFILE=standard
        ACCOUNTS=1000
        JOURNALS=100
        POSTINGS=5000
        SEED=20260101
        WARMUP=1
        MEASURED=3
        STARTUP_RUNS=5
        ;;
    full)
        ACCOUNTS=100000
        JOURNALS=20000
        POSTINGS=1000000
        SEED=20260101
        WARMUP=5
        MEASURED=10
        STARTUP_RUNS=5
        ;;
    *)
        echo "usage: harness/bench/run.sh [standard|full]" >&2
        exit 2
        ;;
esac

export LC_ALL=C

# --- tool discovery ---------------------------------------------------------
if ! command -v cobc >/dev/null 2>&1 && [ -x /c/msys64/ucrt64/bin/cobc.exe ]; then
    export PATH="/usr/bin:/bin:/c/msys64/ucrt64/bin:$PATH"
fi
if [ -z "${COB_CONFIG_DIR:-}" ] && [ -f /c/msys64/ucrt64/share/gnucobol/config/default.conf ]; then
    export COB_CONFIG_DIR="C:/msys64/ucrt64/share/gnucobol/config"
fi
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi
if ! command -v javac >/dev/null 2>&1; then
    for d in "$ROOT"/../tools/jdk17/* "$ROOT"/../tools/jdk/*; do
        if [ -x "$d/bin/javac" ]; then
            export PATH="$d/bin:$PATH"
            break
        fi
    done
fi
for tool in awk sort grep sed cc cobc javac java stat find xargs; do
    if ! command -v "$tool" >/dev/null 2>&1; then
        echo "[bench] required tool not found: $tool" >&2
        exit 2
    fi
done

PLATFORM_WINDOWS=0
case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*)
        MOD_EXT=dll
        EXE_EXT=.exe
        PLATFORM_WINDOWS=1
        ;;
    *)
        MOD_EXT=so
        EXE_EXT=
        ;;
esac

if command -v cygpath >/dev/null 2>&1; then
    ROOT_NATIVE=$(cygpath -m "$ROOT")
else
    ROOT_NATIVE="$ROOT"
fi

BUILD_DIR="$ROOT/build/bench"
BUILD_REL="build/bench"
WORKLOAD_DIR="$BUILD_DIR/workloads"
TIMING_DIR="$BUILD_DIR/timings"
LOG_DIR="$BUILD_DIR/logs"
COB_DIR_REL="$BUILD_REL/cobol"
COB_LIB_REL="$COB_DIR_REL/lib"
COB_DIR="$ROOT/$COB_DIR_REL"
COB_LIB="$ROOT/$COB_LIB_REL"
JAVA_BUILD_REL="$BUILD_REL/java"
JAVA_BUILD="$ROOT/$JAVA_BUILD_REL"
BENCH_HOME="$BUILD_DIR/home"
REPORTS_DIR="$ROOT/reports/bench"
REPORTS_REL="reports/bench"
CHARTS_REL="$REPORTS_REL/charts"
CHARTS_DIR="$ROOT/$CHARTS_REL"
RUNS_TMP="$BUILD_DIR/runs.csv.tmp"
RAW_TMP="$BUILD_DIR/raw.csv.tmp"

mkdir -p "$WORKLOAD_DIR" "$TIMING_DIR" "$LOG_DIR" "$COB_LIB" "$JAVA_BUILD" \
    "$BENCH_HOME/etc" "$BENCH_HOME/var/data" "$BENCH_HOME/var/journal" \
    "$BENCH_HOME/var/audit" "$BENCH_HOME/var/run" "$REPORTS_DIR" "$CHARTS_DIR"

sha256_of() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | awk '{print $1}'
    elif command -v shasum >/dev/null 2>&1; then
        shasum -a 256 "$1" | awk '{print $1}'
    else
        echo "unavailable"
    fi
}

sum_file_sizes() {
    local total=0
    local f size
    for f in "$@"; do
        if [ -f "$f" ]; then
            size=$(stat -c '%s' "$f")
            total=$((total + size))
        fi
    done
    echo "$total"
}

# --- deterministic fixed-seed workload (same file for both sides) -----------
WORKLOAD_ID="${PROFILE}-a${ACCOUNTS}-j${JOURNALS}-p${POSTINGS}-s${SEED}"
WORKLOAD_REL="$BUILD_REL/workloads/${WORKLOAD_ID}.jrn"
WORKLOAD="$ROOT/$WORKLOAD_REL"
echo "[bench] profile=$PROFILE workload=$WORKLOAD_ID"
awk -v accounts="$ACCOUNTS" -v journals="$JOURNALS" -v postings="$POSTINGS" -v seed="$SEED" \
    -f harness/bench/gen_workload.awk > "$WORKLOAD.tmp"
mv "$WORKLOAD.tmp" "$WORKLOAD"
EXPECTED_LINES=$((JOURNALS * 51))
ACTUAL_LINES=$(wc -l < "$WORKLOAD" | tr -d ' ')
if [ "$ACTUAL_LINES" -ne "$EXPECTED_LINES" ]; then
    echo "[bench] workload line count mismatch: expected $EXPECTED_LINES, got $ACTUAL_LINES" >&2
    exit 1
fi
WORKLOAD_SHA=$(sha256_of "$WORKLOAD")

MINIMAL_REL="$BUILD_REL/workloads/minimal.jrn"
cat > "$ROOT/$MINIMAL_REL" <<'EOF'
JRN|J00000000001|T00000000001|DEPOSIT|20261002|TXN|OP01|CORR1|REQ1
PST|1000|D|100.00||BRL|MINIMAL|20261002
PST|2000|C|100.00|A0000000001|BRL|MINIMAL|20261002
EOF

# --- build Java 17 core + benchmark drivers ---------------------------------
JAVA_STAMP="$JAVA_BUILD/.built"
NEED_JAVA=0
if [ ! -f "$JAVA_STAMP" ]; then
    NEED_JAVA=1
elif [ -n "$(find java/src/main/java harness/bench/BenchJava.java harness/bench/ChartGen.java -newer "$JAVA_STAMP" -print -quit 2>/dev/null)" ]; then
    NEED_JAVA=1
fi
if [ "$NEED_JAVA" -eq 1 ]; then
    echo "[bench] compiling Java 17 core and benchmark drivers"
    rm -rf "$JAVA_BUILD"
    mkdir -p "$JAVA_BUILD"
    # shellcheck disable=SC2046
    javac -encoding UTF-8 -d "$JAVA_BUILD_REL" \
        $(find java/src/main/java -name '*.java' | sort) \
        harness/bench/BenchJava.java harness/bench/ChartGen.java
    touch "$JAVA_STAMP"
fi
JAVA_ARTIFACT_BYTES=$( {
    find "$JAVA_BUILD/io/ledgerlift/core" -type f -name '*.class' -print0 | xargs -0 stat -c '%s'
    stat -c '%s' "$JAVA_BUILD/BenchJava.class"
} | awk '{s += $1} END {printf "%.0f", s + 0}' )

# --- build COBOL posting path with -O2 into a bench-local module directory --
rebuild_module() {
    local name=$1 src=$2 out_rel="$COB_LIB_REL/$1.$MOD_EXT" out="$COB_LIB/$1.$MOD_EXT"
    if [ ! -f "$out" ] || [ "$src" -nt "$out" ] \
        || [ copybooks/BKJRNP.cpy -nt "$out" ] || [ copybooks/BKPSTT.cpy -nt "$out" ]; then
        cobc -O2 -free -I copybooks -m -o "$out_rel" "$src"
    fi
}

echo "[bench] building COBOL benchmark artifacts ($MOD_EXT)"
rebuild_module BGLPST cobol/ledger/BGLPST.cbl
rebuild_module BJRN cobol/foundation/BJRN.cbl
rebuild_module BHSH cobol/foundation/BHSH.cbl
rebuild_module BWR cobol/foundation/BWR.cbl
rebuild_module BLIFE cobol/operations/BLIFE.cbl
rebuild_module BGLCLI cobol/ledger/BGLCLI.cbl
rebuild_module BGLCHT cobol/ledger/BGLCHT.cbl
rebuild_module BAUD cobol/foundation/BAUD.cbl
rebuild_module BCFG cobol/foundation/BCFG.cbl

KLIB="$COB_LIB/KFLOCK.$MOD_EXT"
KLIB_REL="$COB_LIB_REL/KFLOCK.$MOD_EXT"
if [ ! -f "$KLIB" ] || [ cobol/foundation/KFLOCK.c -nt "$KLIB" ]; then
    if [ "$MOD_EXT" = "dll" ]; then
        cc -O2 -shared -o "$KLIB_REL" cobol/foundation/KFLOCK.c
    else
        cc -O2 -fPIC -shared -o "$KLIB_REL" cobol/foundation/KFLOCK.c
    fi
fi

BANK="$COB_DIR/bank$EXE_EXT"
BANK_REL="$COB_DIR_REL/bank$EXE_EXT"
if [ ! -f "$BANK" ] || [ cobol/core/BANKCLI.cbl -nt "$BANK" ]; then
    cobc -O2 -free -I copybooks -x -o "$BANK_REL" cobol/core/BANKCLI.cbl
fi

DRIVER="$COB_DIR/cobol_bench_driver$EXE_EXT"
DRIVER_REL="$COB_DIR_REL/cobol_bench_driver$EXE_EXT"
if [ ! -f "$DRIVER" ] || [ harness/bench/cobol_bench_driver.cbl -nt "$DRIVER" ] \
    || [ harness/bench/bench_clock.c -nt "$DRIVER" ] \
    || [ copybooks/BKJRNP.cpy -nt "$DRIVER" ] || [ copybooks/BKPSTT.cpy -nt "$DRIVER" ]; then
    cobc -O2 -free -I copybooks -x -o "$DRIVER_REL" \
        harness/bench/cobol_bench_driver.cbl harness/bench/bench_clock.c
fi

COBOL_ARTIFACT_BYTES=$(sum_file_sizes "$DRIVER" \
    "$COB_LIB/BGLPST.$MOD_EXT" "$COB_LIB/BJRN.$MOD_EXT" \
    "$COB_LIB/BHSH.$MOD_EXT" "$COB_LIB/BWR.$MOD_EXT" "$COB_LIB/KFLOCK.$MOD_EXT")

export BANK_HOME="$ROOT_NATIVE/$BUILD_REL/home"
export COB_LIBRARY_PATH="$ROOT_NATIVE/$COB_LIB_REL"
JAVA_OPTS=(-Xms256m -Xmx2g)

prepare_bench_home() {
    mkdir -p "$BENCH_HOME/etc" "$BENCH_HOME/var/data" "$BENCH_HOME/var/journal" \
        "$BENCH_HOME/var/audit" "$BENCH_HOME/var/run"
    cp -f etc/* "$BENCH_HOME/etc/"
}

reset_cobol_state() {
    rm -rf "$BENCH_HOME/var"
    mkdir -p "$BENCH_HOME/var/data" "$BENCH_HOME/var/journal" \
        "$BENCH_HOME/var/audit" "$BENCH_HOME/var/run"
    local init_log="$LOG_DIR/ledger-init.log"
    printf 'ledger.init\n' | "$BANK" > "$init_log" 2>&1
    if ! grep -q '^rc=00' "$init_log"; then
        echo "[bench] COBOL ledger.init failed (BANK_HOME=$BANK_HOME)" >&2
        cat "$init_log" >&2 || true
        return 1
    fi
}

prepare_bench_home

# --- measurement helpers ----------------------------------------------------
NOW_US_VALUE=0
now_us_set() {
    if [ -n "${EPOCHREALTIME:-}" ]; then
        local t=${EPOCHREALTIME}
        local s=${t%%.*}
        local f=${t#*.}
        while [ ${#f} -lt 6 ]; do
            f="${f}0"
        done
        f=${f:0:6}
        NOW_US_VALUE=$((10#$s * 1000000 + 10#$f))
    else
        NOW_US_VALUE=$(($(date +%s%N) / 1000))
    fi
}

RUN_RC=0
RUN_WALL_US=0
run_with_measurement() {
    local rss_file=$1 stdout_file=$2 stderr_file=$3
    shift 3
    local rc=0
    RUN_WALL_US=0
    set +e
    if [ "$PLATFORM_WINDOWS" -eq 1 ] && command -v powershell.exe >/dev/null 2>&1 \
        && [ -f harness/bench/measure-windows.ps1 ]; then
        local cmd_file="$rss_file.cmd" wall_file="$rss_file.wall"
        : > "$cmd_file"
        local arg
        for arg in "$@"; do
            printf '%s\n' "$arg" >> "$cmd_file"
        done
        local native_cmd native_out native_err native_rss native_wall native_script
        native_cmd=$(cygpath -w "$cmd_file" 2>/dev/null || printf '%s' "$cmd_file")
        native_out=$(cygpath -w "$stdout_file" 2>/dev/null || printf '%s' "$stdout_file")
        native_err=$(cygpath -w "$stderr_file" 2>/dev/null || printf '%s' "$stderr_file")
        native_rss=$(cygpath -w "$rss_file" 2>/dev/null || printf '%s' "$rss_file")
        native_wall=$(cygpath -w "$wall_file" 2>/dev/null || printf '%s' "$wall_file")
        native_script=$(cygpath -w "$ROOT/harness/bench/measure-windows.ps1" 2>/dev/null || printf '%s' "$ROOT/harness/bench/measure-windows.ps1")
        BENCH_CMD_FILE="$native_cmd" powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass \
            -File "$native_script" \
            -OutFile "$native_out" -ErrFile "$native_err" \
            -RssFile "$native_rss" -WallFile "$native_wall"
        rc=$?
        local measured_wall
        measured_wall=$(tr -d '\r\n' < "$wall_file" 2>/dev/null || printf '0')
        if [ -n "$measured_wall" ] && [ "$measured_wall" -gt 0 ] 2>/dev/null; then
            RUN_WALL_US=$measured_wall
        fi
    elif [ -x /usr/bin/time ]; then
        /usr/bin/time -v -o "$rss_file" "$@" > "$stdout_file" 2> "$stderr_file"
        rc=$?
    else
        "$@" > "$stdout_file" 2> "$stderr_file" &
        local pid=$!
        local maxrss=0 r
        while kill -0 "$pid" 2>/dev/null; do
            if [ -r "/proc/$pid/status" ]; then
                r=$(awk '/^VmHWM:/ {print $2}' "/proc/$pid/status" 2>/dev/null || true)
                if [ -n "${r:-}" ] && [ "${r:-0}" -gt "$maxrss" ] 2>/dev/null; then
                    maxrss=$r
                fi
            fi
            sleep 0.02
        done
        wait "$pid"
        rc=$?
        printf '\tMaximum resident set size (kbytes): %s\n' "$maxrss" > "$rss_file"
    fi
    set -e
    RUN_RC=$rc
}

parse_rss_kb() {
    awk -F': ' '/Maximum resident set size/ {
        v = $2
        gsub(/[^0-9]/, "", v)
        if (v != "") { print v; exit }
    }' "$1"
}

parse_driver_counts() {
    awk -F'|' '
        /^BENCH\|journals=/ {
            for (i = 2; i <= NF; i++) {
                split($i, kv, "=")
                if (kv[1] == "journals") journals = kv[2] + 0
                if (kv[1] == "accepted") accepted = kv[2] + 0
                if (kv[1] == "rejected") rejected = kv[2] + 0
                if (kv[1] == "postings") postings = kv[2] + 0
            }
            print journals " " accepted " " rejected " " postings
            found = 1
            exit
        }
        END { if (!found) print "0 0 0 0" }
    ' "$1"
}

extract_ns() {
    awk -F'|' '/^LAT\|/ {
        ns = $3
        gsub(/[^0-9]/, "", ns)
        if (ns != "") print ns
    }' "$@"
}

count_timing_lines() {
    awk -F'|' '/^LAT\|/ { c++ } END { print c + 0 }' "$@"
}

median_from_stdin() {
    awk '{ a[NR] = $1 + 0 }
        END {
            if (NR == 0) { print 0; exit }
            if (NR % 2 == 1) {
                print a[(NR + 1) / 2]
            } else {
                printf "%.1f\n", (a[NR / 2] + a[NR / 2 + 1]) / 2.0
            }
        }'
}

compute_percentiles() {
    local sorted=$1
    local n
    n=$(wc -l < "$sorted" | tr -d ' ')
    awk -v n="$n" '
        { a[NR] = $1 + 0 }
        END {
            if (n < 1) { print "0.000 0.000 0.000"; exit }
            i50 = int((50 * n + 99) / 100); if (i50 < 1) i50 = 1; if (i50 > n) i50 = n
            i95 = int((95 * n + 99) / 100); if (i95 < 1) i95 = 1; if (i95 > n) i95 = n
            i99 = int((99 * n + 99) / 100); if (i99 < 1) i99 = 1; if (i99 > n) i99 = n
            printf "%.3f %.3f %.3f\n", a[i50] / 1000000.0, a[i95] / 1000000.0, a[i99] / 1000000.0
        }
    ' "$sorted"
}

LAST_WALL_US=0
LAST_RSS_KB=0
LAST_LAT_FILE=""

execute_run() {
    local impl=$1 phase=$2 idx=$3 workload_rel=$4 kind=$5
    local lat_rel="$BUILD_REL/timings/${impl}-${phase}-${idx}.lat"
    local lat_file="$ROOT/$lat_rel"
    local stdout_file="$LOG_DIR/${impl}-${phase}-${idx}.out"
    local stderr_file="$LOG_DIR/${impl}-${phase}-${idx}.err"
    local rss_file="$LOG_DIR/${impl}-${phase}-${idx}.time"
    rm -f "$lat_file"
    local t0 t1 rc journals accepted rejected postings expected_journals expected_postings

    now_us_set
    t0=$NOW_US_VALUE
    if [ "$impl" = "cobol" ]; then
        reset_cobol_state
        run_with_measurement "$rss_file" "$stdout_file" "$stderr_file" \
            "$DRIVER_REL" "$workload_rel" "$lat_rel"
    else
        run_with_measurement "$rss_file" "$stdout_file" "$stderr_file" \
            java "${JAVA_OPTS[@]}" -cp "$JAVA_BUILD_REL" BenchJava \
            "$workload_rel" "$lat_rel" etc/chart.cfg
    fi
    rc=$RUN_RC
    local wall_us
    if [ "$RUN_WALL_US" -gt 0 ]; then
        wall_us=$RUN_WALL_US
    else
        now_us_set
        wall_us=$((NOW_US_VALUE - t0))
    fi
    if [ "$rc" -ne 0 ]; then
        echo "[bench] $impl $phase run $idx failed (rc=$rc)" >&2
        sed 's/^/  /' "$stderr_file" >&2 || true
        sed 's/^/  /' "$stdout_file" >&2 || true
        exit 1
    fi

    read -r journals accepted rejected postings <<< "$(parse_driver_counts "$stdout_file")"
    expected_journals=$JOURNALS
    expected_postings=$POSTINGS
    if [ "$kind" = "startup" ]; then
        expected_journals=1
        expected_postings=2
    fi
    if [ "$journals" -ne "$expected_journals" ] || [ "$accepted" -ne "$expected_journals" ] \
        || [ "$rejected" -ne 0 ] || [ "$postings" -ne "$expected_postings" ]; then
        echo "[bench] $impl $phase run $idx unexpected counts: journals=$journals accepted=$accepted rejected=$rejected postings=$postings" >&2
        cat "$stdout_file" >&2 || true
        exit 1
    fi
    local lat_count
    lat_count=$(count_timing_lines "$lat_file")
    if [ "$lat_count" -ne "$expected_journals" ]; then
        echo "[bench] $impl $phase run $idx timing samples $lat_count != $expected_journals" >&2
        exit 1
    fi

    local rss_kb wall_ms throughput_pps
    rss_kb=$(parse_rss_kb "$rss_file")
    if [ -z "$rss_kb" ]; then
        rss_kb=0
    fi
    wall_ms=$(awk -v us="$wall_us" 'BEGIN { printf "%.3f", us / 1000.0 }')
    throughput_pps=$(awk -v us="$wall_us" -v p="$expected_postings" \
        'BEGIN { if (us <= 0) print "0.00"; else printf "%.2f", p * 1000000.0 / us }')
    LAST_WALL_US=$wall_us
    LAST_RSS_KB=$rss_kb
    LAST_LAT_FILE=$lat_file

    if [ "$phase" != "startup" ]; then
        printf '%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s\n' \
            "$WORKLOAD_ID" "$PROFILE" "$impl" "$phase" "$idx" \
            "$wall_ms" "$throughput_pps" "$rss_kb" "$lat_count" \
            "$accepted" "$rejected" >> "$RUNS_TMP"
    fi
}

RAW_HEADER="workload_id,profile,implementation,accounts,journals,postings,seed,measured_runs,warmup_runs,median_run_ms,throughput_pps,p50_ms,p95_ms,p99_ms,peak_rss_kb,startup_ms,artifact_bytes,workload_sha256"
RUNS_HEADER="workload_id,profile,implementation,phase,run,wall_ms,throughput_pps,peak_rss_kb,samples,accepted,rejected"
printf '%s\n' "$RAW_HEADER" > "$RAW_TMP"
printf '%s\n' "$RUNS_HEADER" > "$RUNS_TMP"

run_impl() {
    local impl=$1
    local -a startup_us=()
    local -a measured_wall_us=()
    local -a measured_rss=()
    local -a measured_lat_files=()
    local i last_ns_file median_wall_us median_startup_us
    local median_ms throughput_pps p50 p95 p99 peak_rss startup_ms artifact_bytes sorted_ns

    for ((i = 1; i <= WARMUP; i++)); do
        execute_run "$impl" warmup "$i" "$WORKLOAD_REL" full
    done
    for ((i = 1; i <= MEASURED; i++)); do
        execute_run "$impl" measured "$i" "$WORKLOAD_REL" full
        measured_wall_us+=("$LAST_WALL_US")
        measured_rss+=("$LAST_RSS_KB")
        measured_lat_files+=("$LAST_LAT_FILE")
    done
    for ((i = 1; i <= STARTUP_RUNS; i++)); do
        execute_run "$impl" startup "$i" "$MINIMAL_REL" startup
        startup_us+=("$LAST_WALL_US")
    done

    median_wall_us=$(printf '%s\n' "${measured_wall_us[@]}" | sort -n | median_from_stdin)
    median_startup_us=$(printf '%s\n' "${startup_us[@]}" | sort -n | median_from_stdin)
    peak_rss=$(printf '%s\n' "${measured_rss[@]}" | sort -n | tail -n 1)
    median_ms=$(awk -v us="$median_wall_us" 'BEGIN { printf "%.3f", us / 1000.0 }')
    throughput_pps=$(awk -v us="$median_wall_us" -v p="$POSTINGS" \
        'BEGIN { if (us <= 0) print "0.00"; else printf "%.2f", p * 1000000.0 / us }')
    startup_ms=$(awk -v us="$median_startup_us" 'BEGIN { printf "%.3f", us / 1000.0 }')

    sorted_ns="$BUILD_DIR/${impl}-latencies-ns.sorted"
    extract_ns "${measured_lat_files[@]}" | sort -n > "$sorted_ns"
    read -r p50 p95 p99 <<< "$(compute_percentiles "$sorted_ns")"

    if [ "$impl" = "cobol" ]; then
        artifact_bytes=$COBOL_ARTIFACT_BYTES
    else
        artifact_bytes=$JAVA_ARTIFACT_BYTES
    fi

    printf '%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s\n' \
        "$WORKLOAD_ID" "$PROFILE" "$impl" "$ACCOUNTS" "$JOURNALS" "$POSTINGS" \
        "$SEED" "$MEASURED" "$WARMUP" "$median_ms" "$throughput_pps" \
        "$p50" "$p95" "$p99" "$peak_rss" "$startup_ms" "$artifact_bytes" \
        "$WORKLOAD_SHA" >> "$RAW_TMP"
    echo "[bench] $impl: throughput=${throughput_pps} postings/s p50=${p50}ms p95=${p95}ms p99=${p99}ms rss=${peak_rss}KB startup=${startup_ms}ms artifact=${artifact_bytes}B"
}

echo "[bench] running COBOL measurements (warmup=$WARMUP measured=$MEASURED startup=$STARTUP_RUNS)"
run_impl cobol
echo "[bench] running Java measurements (warmup=$WARMUP measured=$MEASURED startup=$STARTUP_RUNS)"
run_impl java

mv "$RAW_TMP" "$REPORTS_DIR/raw.csv"
mv "$RUNS_TMP" "$REPORTS_DIR/runs.csv"

COBC_VERSION=$(cobc --version | head -n 1 | tr -d '\r')
JAVA_VERSION=$(java -version 2>&1 | head -n 1 | tr -d '\r')
HOST_OS=$(uname -srm | tr -d '\r')
CPU_COUNT=$(getconf _NPROCESSORS_ONLN 2>/dev/null || nproc 2>/dev/null || echo unknown)
GENERATED_AT=$(date -u +%Y-%m-%dT%H:%M:%SZ)
JVM_FLAGS="${JAVA_OPTS[*]}"
COBOL_FLAGS="-O2 (cobc -O2 -free)"

awk -v cobc_version="$COBC_VERSION" -v java_version="$JAVA_VERSION" \
    -v host_os="$HOST_OS" -v host_cpu="$CPU_COUNT" -v jvm_flags="$JVM_FLAGS" \
    -v cobol_flags="$COBOL_FLAGS" -v generated_at="$GENERATED_AT" \
    -f harness/bench/summarize.awk "$REPORTS_DIR/raw.csv" > "$REPORTS_DIR/summary.md.tmp"
mv "$REPORTS_DIR/summary.md.tmp" "$REPORTS_DIR/summary.md"

java -Djava.awt.headless=true -cp "$JAVA_BUILD_REL" ChartGen "$REPORTS_REL/raw.csv" "$CHARTS_REL"

for f in "$CHARTS_DIR/throughput.svg" "$CHARTS_DIR/latency.svg"; do
    if [ ! -s "$f" ]; then
        echo "[bench] missing chart $f" >&2
        exit 1
    fi
done

echo "[bench] wrote $REPORTS_REL/raw.csv, $REPORTS_REL/runs.csv, $REPORTS_REL/summary.md and $CHARTS_REL/"
cat "$REPORTS_DIR/raw.csv"
