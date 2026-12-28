#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
cd "$ROOT"

HARNESS_DIR="harness/differential"
GOLDEN_DIR="$HARNESS_DIR/golden"
WORK_DIR="build/differential"
DRIVER="$WORK_DIR/upstream_driver"
JAVA_CMD=${JAVA_CMD:-"java -cp java/target/classes io.ledgerlift.cli.PostingCli"}
UPSTREAM_ONLY=0
FILES=()

usage() {
    cat <<'EOF'
Usage: harness/differential/run.sh [--upstream-only] [golden-file...]

Runs golden journals through upstream COBOL (BGLPST) and the Java posting CLI,
then compares canonical outputs.

Options:
  --upstream-only   Run only the upstream COBOL side and print canonical output.
  -h, --help        Show this help.

Environment:
  JAVA_CMD          Java CLI command (default: java -cp java/target/classes io.ledgerlift.cli.PostingCli)
EOF
}

while [ $# -gt 0 ]; do
    case "$1" in
        --upstream-only) UPSTREAM_ONLY=1 ;;
        -h|--help) usage; exit 0 ;;
        -*) echo "unknown option: $1" >&2; usage >&2; exit 2 ;;
        *) FILES+=("$1") ;;
    esac
    shift
done

if [ ${#FILES[@]} -eq 0 ]; then
    for f in "$GOLDEN_DIR"/*.jrn; do
        if [ -e "$f" ]; then
            FILES+=("$f")
        fi
    done
fi

if [ ${#FILES[@]} -eq 0 ]; then
    echo "no golden journals found under $GOLDEN_DIR" >&2
    exit 2
fi

for tool in cobc make sed tr; do
    if ! command -v "$tool" >/dev/null 2>&1; then
        echo "[differential] required tool not found: $tool" >&2
        exit 2
    fi
done

if [ "$UPSTREAM_ONLY" -eq 0 ] && ! command -v diff >/dev/null 2>&1; then
    echo "[differential] required tool not found: diff" >&2
    exit 2
fi

if [ ! -x build/bank ] || [ ! -f build/BGLPST.so ]; then
    echo "[differential] building upstream COBOL (make build)"
    make build
fi

mkdir -p "$WORK_DIR"

if [ ! -x "$DRIVER" ] || [ "$HARNESS_DIR/upstream_driver.cbl" -nt "$DRIVER" ]; then
    echo "[differential] compiling upstream driver"
    cobc -free -I copybooks -x -o "$DRIVER" "$HARNESS_DIR/upstream_driver.cbl"
fi

reset_var() {
    rm -rf var/data var/journal var/audit var/run var/bkp
    rm -rf var/data.precall.*
    mkdir -p var/data var/journal var/audit var/run
}

run_upstream() {
    local golden="$1" out="$2"
    reset_var
    if ! printf 'ledger.init\n' | BANK_HOME="$ROOT" COB_LIBRARY_PATH="$ROOT/build" build/bank >/dev/null; then
        echo "[differential] build/bank ledger.init failed" >&2
        return 1
    fi
    if ! BANK_HOME="$ROOT" COB_LIBRARY_PATH="$ROOT/build" "$DRIVER" "$golden" \
        | tr -d '\r' | sed 's/[[:space:]]*$//' > "$out"; then
        echo "[differential] upstream driver failed for $golden" >&2
        return 1
    fi
}

run_java() {
    local golden="$1" out="$2" err="$3"
    local -a cmd
    read -r -a cmd <<< "$JAVA_CMD"
    if [ ${#cmd[@]} -eq 0 ]; then
        return 1
    fi
    if ! "${cmd[@]}" "$golden" > "$out" 2> "$err"; then
        return 1
    fi
    tr -d '\r' < "$out" | sed 's/[[:space:]]*$//' > "$out.tmp"
    mv "$out.tmp" "$out"
}

PASS=0
FAIL=0

for golden in "${FILES[@]}"; do
    name=$(basename "$golden")
    upstream_out="$WORK_DIR/${name}.upstream"
    if ! run_upstream "$golden" "$upstream_out"; then
        exit 2
    fi
    if [ "$UPSTREAM_ONLY" -eq 1 ]; then
        echo "=== $name (upstream) ==="
        cat "$upstream_out"
        continue
    fi
    java_out="$WORK_DIR/${name}.java"
    java_err="$WORK_DIR/${name}.java.err"
    if ! run_java "$golden" "$java_out" "$java_err"; then
        echo "FAIL $name (java command failed)" >&2
        echo "[differential] command: $JAVA_CMD $golden" >&2
        if [ -s "$java_err" ]; then
            sed 's/^/  /' "$java_err" >&2
        fi
        echo "[differential] Java CLI is not available yet or failed to start." >&2
        echo "[differential] Build the Java core and CLI, or set JAVA_CMD. Use --upstream-only to check the COBOL side." >&2
        exit 2
    fi
    if diff -u "$upstream_out" "$java_out" > "$WORK_DIR/${name}.diff"; then
        PASS=$((PASS + 1))
        echo "ok   $name"
    else
        FAIL=$((FAIL + 1))
        echo "FAIL $name"
        cat "$WORK_DIR/${name}.diff"
    fi
done

if [ "$UPSTREAM_ONLY" -eq 1 ]; then
    exit 0
fi

echo "----------------------------------------"
echo "differential finished: $PASS passed, $FAIL failed."
if [ "$FAIL" -gt 0 ]; then
    exit 1
fi
