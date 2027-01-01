#!/usr/bin/env bash
set -uo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$ROOT"

# Local tool discovery when the caller did not preconfigure PATH.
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
            JAVA_HOME="$_d"
            export JAVA_HOME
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
    if [ -d /c/msys64/ucrt64/share/gnucobol/config ]; then
        export COB_CONFIG_DIR="${COB_CONFIG_DIR:-C:/msys64/ucrt64/share/gnucobol/config}"
    fi
    if [ -d /c/msys64/ucrt64/share/gnucobol/copy ]; then
        export COB_COPY_DIR="${COB_COPY_DIR:-C:/msys64/ucrt64/share/gnucobol/copy}"
    fi
fi
export PATH

LOGDIR="build/judge"
mkdir -p "$LOGDIR"

SCORE_LINES=()
OVERALL=0
SKIP_COUNT=0

# The gates rewrite generated reports (mutation report, benchmark CSV/summary,
# parity report). Snapshot the committed reports/evidence bundle and restore it
# after the gates so the scorecard verifies the committed evidence bundle and
# leaves the working tree clean.
SNAP_DIR=$(mktemp -d)
RESTORE_NEEDED=0
HAD_REPORTS=0
HAD_EVIDENCE=0

snapshot_artifacts() {
    if [ -d reports ]; then
        cp -a reports "$SNAP_DIR/reports"
        HAD_REPORTS=1
    fi
    if [ -d evidence ]; then
        cp -a evidence "$SNAP_DIR/evidence"
        HAD_EVIDENCE=1
    fi
    RESTORE_NEEDED=1
}

restore_artifacts() {
    if [ "$RESTORE_NEEDED" -ne 1 ]; then
        return 0
    fi
    if [ "$HAD_REPORTS" -eq 1 ]; then
        rm -rf reports
        cp -a "$SNAP_DIR/reports" reports
    else
        rm -rf reports
    fi
    if [ "$HAD_EVIDENCE" -eq 1 ]; then
        rm -rf evidence
        cp -a "$SNAP_DIR/evidence" evidence
    else
        rm -rf evidence
    fi
    rm -rf "$SNAP_DIR"
    RESTORE_NEEDED=0
}

cleanup() {
    restore_artifacts
    if [ -d "$SNAP_DIR" ]; then
        rm -rf "$SNAP_DIR"
    fi
}
trap cleanup EXIT

record_result() {
    local status="$1"
    local name="$2"
    local note="${3:-}"
    if [ -n "$note" ]; then
        SCORE_LINES+=("${status}|${name}|${note}")
    else
        SCORE_LINES+=("${status}|${name}")
    fi
}

run_gate() {
    local name="$1"
    shift
    local log="$LOGDIR/${name}.log"
    echo "[judge] running ${name}: $*"
    "$@" >"$log" 2>&1
    local rc=$?
    if [ "$rc" -eq 0 ]; then
        echo "[judge] PASS ${name}"
        record_result PASS "$name"
    else
        echo "[judge] FAIL ${name} (exit ${rc})"
        tail -n 30 "$log" | sed 's/^/    /'
        record_result FAIL "$name" "exit ${rc}"
        OVERALL=1
    fi
}

if ! command -v make >/dev/null 2>&1; then
    echo "[judge] FAIL: make is not available on PATH" >&2
    exit 1
fi

snapshot_artifacts

run_gate parity-report make parity-report
run_gate java-test make java-test
run_gate differential make differential
run_gate proofs make verify
run_gate mutation-gate make mutants
run_gate benchmark-smoke make bench-smoke

if command -v cobc >/dev/null 2>&1; then
    run_gate upstream-tests make test
else
    echo "[judge] SKIP upstream-tests (cobc not available on PATH)"
    record_result SKIP upstream-tests "cobc not available on PATH"
    SKIP_COUNT=$((SKIP_COUNT + 1))
fi

# Restore the committed reports and evidence bundle, then verify staleness
# against the current source tree.
restore_artifacts
run_gate evidence-check make evidence-check

echo
echo "LedgerLift judge scorecard"
echo "=========================="
for entry in "${SCORE_LINES[@]}"; do
    status=${entry%%|*}
    rest=${entry#*|}
    name=${rest%%|*}
    if [ "$status" = SKIP ]; then
        note=${rest#*|}
        printf '%-4s  %-18s %s\n' "$status" "$name" "$note"
    else
        printf '%-4s  %-18s\n' "$status" "$name"
    fi
done
echo
echo "Evidence and reports:"
echo "  evidence manifest : evidence/manifest.json"
echo "  mutation report   : reports/mutants.json"
echo "  parity report     : reports/parity.md"
echo "  benchmark CSV     : reports/bench/raw.csv"
echo "  benchmark summary : reports/bench/summary.md"
echo "  benchmark charts  : reports/bench/charts/"
echo "  static index      : reports/index.html"
echo
if [ "$OVERALL" -eq 0 ]; then
    if [ "$SKIP_COUNT" -gt 0 ]; then
        echo "Result: PASS (${SKIP_COUNT} skipped because an optional tool is unavailable)"
    else
        echo "Result: PASS"
    fi
    exit 0
fi
echo "Result: FAIL"
exit 1
