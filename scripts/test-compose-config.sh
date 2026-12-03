#!/usr/bin/env bash
# =========================================================
# docker compose 설정 검사 (컨테이너를 띄우지 않음, `docker compose config` 결과만 확인)
#   ./scripts/test-compose-config.sh
# 개발자 PC 의 .env 나 셸 환경변수에 영향받지 않도록 임시 env 파일과 빈 환경으로 실행한다.
# macOS 기본 bash 3.2 호환, jq 불필요
# =========================================================
set -uo pipefail

cd "$(dirname "$0")/.."
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

PASSED=0
FAILED=0
OUT=""
STATUS=0

pass() {
  PASSED=$((PASSED + 1))
  echo "PASS  $1"
}

fail() {
  FAILED=$((FAILED + 1))
  echo "FAIL  $1"
  echo "      $2"
}

# 빈 환경 + 지정한 env 파일로 compose 실행 → OUT, STATUS
compose_clean() {
  OUT="$(env -i PATH="$PATH" HOME="$HOME" docker compose "$@" config 2>&1)"
  STATUS=$?
}

# local_config [VAR=값...] : 로컬 compose (app 프로필) 설정
local_config() {
  printf '%s\n' "$@" > "$TMP/local.env"
  compose_clean --env-file "$TMP/local.env" --profile app
}

count() { printf '%s\n' "$OUT" | grep -c -- "$1"; }

# ---------- 로컬 compose ----------

local_config
published="$(count 'published:')"
if [[ $STATUS -ne 0 ]]; then
  fail "local ports bind to 127.0.0.1 by default" "config failed: $OUT"
elif [[ "$published" -ne 3 || "$(count 'host_ip: 127.0.0.1')" -ne 3 ]]; then
  fail "local ports bind to 127.0.0.1 by default" "published=$published, host_ip 127.0.0.1=$(count 'host_ip: 127.0.0.1')"
else
  pass "local ports bind to 127.0.0.1 by default"
fi

local_config BIND_ADDRESS=0.0.0.0
if [[ $STATUS -eq 0 && "$(count 'host_ip: 0.0.0.0')" -eq 3 ]]; then
  pass "BIND_ADDRESS opens local ports"
else
  fail "BIND_ADDRESS opens local ports" "host_ip 0.0.0.0=$(count 'host_ip: 0.0.0.0'). $(printf '%s' "$OUT" | tail -2)"
fi

local_config
if [[ "$OUT" == *'SWAGGER_ENABLED: "false"'* ]]; then
  pass "swagger is off by default under the prod profile"
else
  fail "swagger is off by default under the prod profile" "$(printf '%s\n' "$OUT" | grep SWAGGER_ENABLED)"
fi

echo
echo "passed: $PASSED, failed: $FAILED"
[[ $FAILED -eq 0 ]]
