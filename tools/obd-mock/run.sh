#!/usr/bin/env bash
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
VENV="$DIR/.venv"
REQ="$DIR/requirements.txt"
STAMP="$VENV/.installed"

ensure_venv() {
  if [ ! -d "$VENV" ]; then
    python3 -m venv "$VENV"
  fi
  if [ ! -f "$STAMP" ] || [ "$REQ" -nt "$STAMP" ]; then
    "$VENV/bin/pip" install --quiet --upgrade pip
    "$VENV/bin/pip" install --quiet -r "$REQ"
    touch "$STAMP"
  fi
}

cmd="${1:-help}"
shift || true

case "$cmd" in
  test)
    ensure_venv
    exec "$VENV/bin/pytest" -v "$DIR/test_mock.py" "$@"
    ;;
  serve)
    ensure_venv
    exec "$VENV/bin/python" "$DIR/elm_emu.py" "$@"
    ;;
  setup)
    ensure_venv
    echo "venv ready: $VENV"
    ;;
  *)
    echo "Usage: $0 {setup|test|serve} [args...]" >&2
    exit 2
    ;;
esac
