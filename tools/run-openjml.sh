#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$ROOT"

# shellcheck source=tools/versions.env
source "$ROOT/tools/versions.env"

WORK_DIR=${OPENJML_WORK_DIR:-"$ROOT/build/openjml"}
ZIP="$WORK_DIR/openjml-${OPENJML_VERSION}.zip"
INSTALL="$WORK_DIR/openjml"

DEFAULT_FILES=(
    "proofs/Trivial.java"
    "proofs/ProofSuite.java"
    "java/src/main/java/io/ledgerlift/core/PostingRules.java"
    "java/src/main/java/io/ledgerlift/core/InterestCalculator.java"
)

if [ "$#" -gt 0 ]; then
    FILES=("$@")
else
    FILES=("${DEFAULT_FILES[@]}")
fi

OPENJML_BIN="${OPENJML_BIN:-}"
if [ -z "$OPENJML_BIN" ] && { [ -x "$INSTALL/openjml" ] || [ -x "$INSTALL/openjml/openjml" ]; }; then
    OPENJML_BIN="$INSTALL/openjml"
    if [ ! -x "$OPENJML_BIN" ] && [ -x "$INSTALL/openjml/openjml" ]; then
        OPENJML_BIN="$INSTALL/openjml/openjml"
    fi
fi
if [ -z "$OPENJML_BIN" ] && [ -f "$ROOT/../tools/openjml-win/openjml.bat" ]; then
    OPENJML_BIN="$ROOT/../tools/openjml-win/openjml.bat"
fi
if [ -z "$OPENJML_BIN" ]; then
    mkdir -p "$WORK_DIR"
    if [ ! -x "$INSTALL/openjml" ] && [ ! -x "$INSTALL/openjml/openjml" ]; then
        if [ ! -f "$ZIP" ]; then
            echo "[openjml] downloading OpenJML ${OPENJML_VERSION}"
            curl -L --fail --retry 3 -o "$ZIP" "$OPENJML_URL"
        fi
        echo "[openjml] extracting"
        rm -rf "$INSTALL"
        mkdir -p "$INSTALL"
        unzip -q "$ZIP" -d "$INSTALL"
    fi
    OPENJML_BIN="$INSTALL/openjml"
    if [ ! -x "$OPENJML_BIN" ] && [ -x "$INSTALL/openjml/openjml" ]; then
        OPENJML_BIN="$INSTALL/openjml/openjml"
    fi
fi
if [ ! -x "$OPENJML_BIN" ] && [ ! -f "$OPENJML_BIN" ]; then
    echo "[openjml] openjml launcher not found: $OPENJML_BIN" >&2
    exit 2
fi

if [ -d "$INSTALL/Solvers-linux" ]; then
    if ! find "$INSTALL/Solvers-linux" -name "z3-${Z3_VERSION}*" -type f | grep -q .; then
        echo "[openjml] expected Z3 ${Z3_VERSION} not found under $INSTALL/Solvers-linux" >&2
        exit 2
    fi
fi

LOG="${OPENJML_LOG:-$WORK_DIR/openjml-esc.log}"
mkdir -p "$(dirname "$LOG")" "$WORK_DIR"
set +e
{
    echo "[openjml] proof set: ${FILES[*]}"
    "$OPENJML_BIN" -esc -progress --show-summary --prover "z3-${Z3_VERSION}" "${FILES[@]}"
} 2>&1 | sed -e 's/^\([[:space:]]*\)Error:/\1Errors:/' | tee "$LOG"
rc=${PIPESTATUS[0]}
set -e

if [ "$rc" -ne 0 ]; then
    echo "[openjml] ESC failed with exit code $rc" | tee -a "$LOG" >&2
    exit "$rc"
fi
if grep -Eiq 'unproven|cannot establish|verification failures|fatal|exception' "$LOG"; then
    echo "[openjml] ESC reported unproven obligations or errors" | tee -a "$LOG" >&2
    exit 1
fi
for metric in Invalid Infeasible Timeout Errors Skipped; do
    if grep -Eq "^[[:space:]]*${metric}:[[:space:]]+[1-9]" "$LOG"; then
        echo "[openjml] ESC reported ${metric} > 0" | tee -a "$LOG" >&2
        exit 1
    fi
done
if ! grep -Eq '^[[:space:]]*Valid:[[:space:]]+[1-9]' "$LOG"; then
    echo "[openjml] ESC produced no proved obligations" | tee -a "$LOG" >&2
    exit 1
fi
printf '%s\n' "[openjml] ESC passed (${#FILES[@]} files)" | tee -a "$LOG"
