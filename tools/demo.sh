#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
DOC="$ROOT/docs/DEMO.md"

if [ ! -f "$DOC" ]; then
    echo "[demo] missing $DOC" >&2
    exit 1
fi

if ! grep -q '0:00' "$DOC" || ! grep -q '2:00' "$DOC"; then
    echo "[demo] $DOC does not cover the 0:00 to 2:00 demo window" >&2
    exit 1
fi

cat "$DOC"
