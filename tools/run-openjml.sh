#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$ROOT"

# shellcheck source=tools/versions.env
source "$ROOT/tools/versions.env"

WORK_DIR=${OPENJML_WORK_DIR:-"$ROOT/build/openjml"}
ZIP="$WORK_DIR/openjml-${OPENJML_VERSION}.zip"
INSTALL="$WORK_DIR/openjml"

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
if [ ! -x "$OPENJML_BIN" ]; then
    echo "[openjml] openjml launcher not found under $INSTALL" >&2
    exit 2
fi

if [ -d "$INSTALL/Solvers-linux" ]; then
    if ! find "$INSTALL/Solvers-linux" -name "z3-${Z3_VERSION}*" -type f | grep -q .; then
        echo "[openjml] expected Z3 ${Z3_VERSION} not found under $INSTALL/Solvers-linux" >&2
        exit 2
    fi
fi

LOG="$WORK_DIR/openjml-esc.log"
set +e
"$OPENJML_BIN" -esc "$@" 2>&1 | tee "$LOG"
rc=${PIPESTATUS[0]}
set -e

if [ "$rc" -ne 0 ]; then
    echo "[openjml] ESC failed with exit code $rc" >&2
    exit "$rc"
fi
if grep -Eiq 'unproven|error:|fatal|exception' "$LOG"; then
    echo "[openjml] ESC reported unproven obligations or errors" >&2
    exit 1
fi
echo "[openjml] ESC passed"
