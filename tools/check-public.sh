#!/bin/bash
# Pre-publication leak checker for Lams Lab Launcher (source tree and/or APK).
# Usage:
#   tools/check-public.sh                    check repo root
#   tools/check-public.sh <dir>              check a directory
#   tools/check-public.sh <file.apk>         check an APK (entries + classes*.dex strings)
#   tools/check-public.sh <dir> <file.apk>   check both
#   tools/check-public.sh --self-test        run built-in decoy self-test
#
# Environment:
#   PRIVATE_PATTERNS=/path/to/patterns.txt   external file (one ERE per line, '#' comments)
#                                            for personal names / private terms (NEVER store in repo).
set -u
export LC_ALL=C
SCRIPT_PATH="$(cd "$(dirname "$0")" && pwd)/$(basename "$0")"
REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"

# ---- rules ------------------------------------------------------------------
# Allowed explicitly: "Lams Lab", "com.lamslab.launcher"
BANNED_RE='lamslab\.com|/api/(public|platform)|/Users/'
SECRET_RE='AIza[0-9A-Za-z_-]{30,}|sk-[A-Za-z0-9_-]{20,}|-----BEGIN [A-Z ]*PRIVATE KEY|gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{30,}|AKIA[0-9A-Z]{16}|xox[baprs]-[A-Za-z0-9-]{10,}'
EMAIL_RE='[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)*\.[A-Za-z]{2,}'
EMAIL_ALLOW='^([A-Za-z0-9._-]+@example\.(com|org)|noreply@(github|anthropic)\.com|obdb@clutch\.engineering)$'
MAC_RE='([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}'
MAC_ALLOW='^(00:00:00:00:00:00|AA:BB:CC:DD:EE:FF|aa:bb:cc:dd:ee:ff|00:11:22:33:44:55|01:23:45:67:89:[Aa][Bb]|FF:FF:FF:FF:FF:FF|ff:ff:ff:ff:ff:ff)$'

# ---- self-test mode ---------------------------------------------------------
run_self_test() {
  _ST_TMP=$(mktemp -d)
  trap 'rm -rf "${_ST_TMP:-}"' EXIT
  local tmp="$_ST_TMP" pat="$_ST_TMP/private.txt" pass=0 fail=0
  printf '# decoy private pattern\nDecoySecretPerson99\n' > "$pat"

  expect_ok() {
    local name=$1; shift
    if PRIVATE_PATTERNS="$pat" "$SCRIPT_PATH" "$@" >/dev/null 2>&1; then
      pass=$((pass + 1))
    else
      echo "SELFTEST FAIL (expected OK): $name"
      fail=$((fail + 1))
    fi
  }
  expect_fail() {
    local name=$1; shift
    if PRIVATE_PATTERNS="$pat" "$SCRIPT_PATH" "$@" >/dev/null 2>&1; then
      echo "SELFTEST FAIL (expected FAIL): $name"
      fail=$((fail + 1))
    else
      pass=$((pass + 1))
    fi
  }

  # 1. Clean tree with allowed strings
  mkdir -p "$tmp/clean/src"
  cat > "$tmp/clean/src/App.java" <<'EOF'
package com.lamslab.launcher;
// Lams Lab Launcher public sample, user@example.com, AA:BB:CC:DD:EE:FF
EOF
  expect_ok "clean-tree" "$tmp/clean"

  # 2. Text leak decoys
  make_case() {
    local id=$1 text=$2
    mkdir -p "$tmp/c_$id"
    printf '%s\n' "$text" > "$tmp/c_$id/sample.txt"
    expect_fail "$id" "$tmp/c_$id"
  }
  make_case "lamslab"   "https://lamslab.com/health"
  make_case "apipub"    "POST /api/public/launcher/pair"
  make_case "apiplat"   "GET /api/platform/status"
  make_case "aiza"      "key=AIzaSyDummyKey12345678901234567890123"
  make_case "sk"        "token=sk-1234567890abcdefghijklmno"
  make_case "privkey"   "-----BEGIN RSA PRIVATE KEY-----"
  make_case "email"     "contact realuser@mycorp.vn"
  make_case "mac"       "bt=12:34:56:78:9A:BC"
  make_case "users"     "path=/Users/dev/secret"
  make_case "private"   "hello DecoySecretPerson99"

  # 3. Forbidden file decoys
  for pair in "keystore:debug.keystore" "env:.env" "venv:.venv/pyvenv.cfg" "apk:LamsLauncher.apk"; do
    local id=${pair%%:*} rel=${pair#*:}
    mkdir -p "$tmp/f_$id/$(dirname "$rel")"
    printf 'x\n' > "$tmp/f_$id/$rel"
    expect_fail "file-$id" "$tmp/f_$id"
  done

  # 4. APK decoys (clean vs dirty)
  if command -v zip >/dev/null 2>&1 && command -v unzip >/dev/null 2>&1; then
    mkdir -p "$tmp/apk_ok_src" "$tmp/apk_bad_src"
    printf 'com.lamslab.launcher Lams Lab\n' > "$tmp/apk_ok_src/classes.dex"
    (cd "$tmp/apk_ok_src" && zip -q "$tmp/clean.apk" classes.dex)
    expect_ok "apk-clean" "$tmp/clean.apk"

    printf 'com.lamslab.launcher https://lamslab.com\n' > "$tmp/apk_bad_src/classes.dex"
    (cd "$tmp/apk_bad_src" && zip -q "$tmp/dirty.apk" classes.dex)
    expect_fail "apk-dirty" "$tmp/dirty.apk"
  fi

  echo "check-public --self-test: $pass passed, $fail failed"
  [ "$fail" -eq 0 ]
}

if [ "${1:-}" = "--self-test" ]; then
  run_self_test
  exit $?
fi

# ---- load private patterns --------------------------------------------------
WARN_MSG=""
PRIVATE_RE=""
if [ -n "${PRIVATE_PATTERNS:-}" ] && [ -f "$PRIVATE_PATTERNS" ]; then
  PRIVATE_RE=$(grep -vE '^[[:space:]]*(#|$)' "$PRIVATE_PATTERNS" | paste -sd'|' -)
  [ -z "$PRIVATE_RE" ] && WARN_MSG="WARN: PRIVATE_PATTERNS file is empty — personal names NOT checked"
else
  WARN_MSG="WARN: PRIVATE_PATTERNS not set or file missing — personal names NOT checked"
fi

FLOG=$(mktemp)
trap 'rm -f "${FLOG:-}"' EXIT
bad() { printf 'FAIL [%s] %s\n' "$1" "$2" >> "$FLOG"; }

scan_files() {
  # Batch-scan a list of text files (fast: 1 grep invocation per rule)
  [ $# -gt 0 ] || return 0
  local line m
  while IFS= read -r line; do bad banned "$line"; done < <(grep -nHiE -- "$BANNED_RE" "$@" 2>/dev/null | cut -c1-120)
  if [ -n "$PRIVATE_RE" ]; then
    while IFS= read -r line; do bad private "$line"; done < <(grep -nHiE -- "$PRIVATE_RE" "$@" 2>/dev/null | cut -c1-120)
  fi
  while IFS= read -r line; do bad secret "$line"; done < <(grep -nHE -- "$SECRET_RE" "$@" 2>/dev/null | cut -c1-120)
  while IFS= read -r line; do
    m=${line#*:}
    echo "$m" | grep -qE "$EMAIL_ALLOW" || bad email "$line"
  done < <(grep -HoE -- "$EMAIL_RE" "$@" 2>/dev/null | sort -u)
  while IFS= read -r line; do
    m=${line#*:}
    echo "$m" | grep -qE "$MAC_ALLOW" || bad mac "$line"
  done < <(grep -HoE -- "$MAC_RE" "$@" 2>/dev/null | sort -u)
}

scan_stream() {
  local src=$1 tmpf line
  tmpf=$(mktemp)
  cat > "$tmpf"
  while IFS= read -r line; do bad banned "$src:$line"; done < <(grep -niE -- "$BANNED_RE" "$tmpf" 2>/dev/null | cut -c1-120)
  if [ -n "$PRIVATE_RE" ]; then
    while IFS= read -r line; do bad private "$src:$line"; done < <(grep -niE -- "$PRIVATE_RE" "$tmpf" 2>/dev/null | cut -c1-120)
  fi
  while IFS= read -r line; do bad secret "$src:$line"; done < <(grep -nE -- "$SECRET_RE" "$tmpf" 2>/dev/null | cut -c1-120)
  while IFS= read -r line; do
    echo "$line" | grep -qE "$EMAIL_ALLOW" || bad email "$src: $line"
  done < <(grep -oE "$EMAIL_RE" "$tmpf" 2>/dev/null | sort -u)
  while IFS= read -r line; do
    echo "$line" | grep -qE "$MAC_ALLOW" || bad mac "$src: $line"
  done < <(grep -oE "$MAC_RE" "$tmpf" 2>/dev/null | sort -u)
  rm -f "$tmpf"
}

check_dir() {
  local dir=$1
  (
    cd "$dir" || exit 2
    local f rel
    local TEXT=()
    while IFS= read -r f; do
      rel=${f#./}
      case "$rel" in .git/*|build/*|.gradle/*|test/out/*) continue;; esac
      # Forbidden files (checked even if listed in .gitignore)
      case "$rel" in
        *.keystore|*.jks|*.p12|*.pfx|*.pem|*.key|*.apk|.env|.env.*|*/.env|*/.env.*|*.env|.venv/*|*/.venv/*)
          bad forbidden-file "$rel"; continue;;
      esac
      [ "$rel" = "tools/check-public.sh" ] && continue
      echo "$rel" | grep -qiE "$BANNED_RE" && bad filename "$rel"
      [ -n "$PRIVATE_RE" ] && echo "$rel" | grep -qiE "$PRIVATE_RE" && bad filename "$rel"
      case "$rel" in *.jpg|*.jpeg|*.png|*.ttf|*.otf|*.zip|*.ico|*.webp|*.gif|*.mp3|*.mp4|*.wav|*.ogg|*.so|*.dex) continue;; esac
      grep -qI . "$rel" 2>/dev/null && TEXT+=("$rel")
    done < <(find . -type f 2>/dev/null | sort)
    if [ ${#TEXT[@]} -gt 0 ]; then
      scan_files "${TEXT[@]}"
    fi
  )
}

check_apk() {
  local apk=$1 entry
  if [ ! -f "$apk" ]; then bad apk "file not found: $apk"; return; fi
  if ! command -v unzip >/dev/null 2>&1; then bad apk "unzip not available"; return; fi
  while IFS= read -r entry; do
    case "$entry" in
      *.keystore|*.jks|*.p12|*.pfx|*.pem|*.key|.env|*/.env|*.env) bad apk-file "$apk:$entry";;
    esac
    echo "$entry" | grep -qiE "$BANNED_RE" && bad apk-name "$apk:$entry"
    [ -n "$PRIVATE_RE" ] && echo "$entry" | grep -qiE "$PRIVATE_RE" && bad apk-name "$apk:$entry"
    case "$entry" in
      classes*.dex)
        unzip -p "$apk" "$entry" 2>/dev/null | strings -n 4 | scan_stream "$apk:$entry"
        ;;
      assets/*.json|assets/*.txt|assets/*.xml|assets/*.csv)
        unzip -p "$apk" "$entry" 2>/dev/null | scan_stream "$apk:$entry"
        ;;
    esac
  done < <(unzip -Z1 "$apk" 2>/dev/null)
}

# ---- dispatch arguments -----------------------------------------------------
TARGETS=("$@")
[ ${#TARGETS[@]} -eq 0 ] && TARGETS=("$REPO_ROOT")

for t in "${TARGETS[@]}"; do
  if [ -d "$t" ]; then
    check_dir "$t"
  elif [ -f "$t" ] && [[ "$t" == *.apk ]]; then
    check_apk "$t"
  else
    bad arg "unsupported target: $t"
  fi
done

# ---- concise output (strictly <= 15 lines) ----------------------------------
[ -n "$WARN_MSG" ] && echo "$WARN_MSG"
FAIL=$(wc -l < "$FLOG" | tr -d ' ')
if [ "$FAIL" -gt 0 ]; then
  head -n 10 "$FLOG"
  [ "$FAIL" -gt 10 ] && echo "... and $((FAIL - 10)) more issue(s)"
  echo "check-public: FAIL ($FAIL issue(s))"
  exit 1
fi
echo "check-public: OK"
exit 0
