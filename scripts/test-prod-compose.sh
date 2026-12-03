#!/usr/bin/env bash
# =========================================================
# 배포 compose (docker-compose.prod.yml) 실제 기동 테스트 (Docker 필요)
#   ./scripts/test-prod-compose.sh
# 내장 DB(--profile db) + 새로 만든 키로 띄워서 운영 정책을 확인하고, 끝나면 컨테이너·볼륨·이미지를 지운다.
# 실제 배포와 겹치지 않도록 고유 프로젝트 이름 · 이미지 태그 · 포트(127.0.0.1:${PROD_TEST_PORT:-18080})를 쓰고,
# 개발자 PC 의 .env/.env.prod 나 셸 환경변수는 읽지 않는다.
# prod 에는 시드 계정이 없으므로 로그인 성공 대신 "잘못된 로그인이 백엔드까지 가서 401" 로 연결을 확인한다.
# =========================================================
set -uo pipefail

cd "$(dirname "$0")/.."
PROJECT="fde-prod-test-$$"
PORT="${PROD_TEST_PORT:-18080}"
BASE="http://127.0.0.1:$PORT"
TMP="$(mktemp -d)"
ENV_FILE="$TMP/prod.env"
BACKEND_IMAGE="fde-prod-test-backend:$$"
FRONTEND_IMAGE="fde-prod-test-frontend:$$"

PASSED=0
FAILED=0

compose() {
  env -i PATH="$PATH" HOME="$HOME" \
    docker compose -p "$PROJECT" -f docker-compose.prod.yml --env-file "$ENV_FILE" --profile db "$@"
}

cleanup() {
  compose down -v --remove-orphans >/dev/null 2>&1
  docker rmi "$BACKEND_IMAGE" "$FRONTEND_IMAGE" >/dev/null 2>&1
  rm -rf "$TMP"
}
trap cleanup EXIT

pass() {
  PASSED=$((PASSED + 1))
  echo "PASS  $1"
}

fail() {
  FAILED=$((FAILED + 1))
  echo "FAIL  $1"
  echo "      $2"
}

# 테스트용 env: 필수값은 새로 생성, 쿠키 Secure 는 HTTP 로 확인하므로 false
SECRETS="$(./scripts/gen-secrets.sh)"
{
  echo "DB_URL=jdbc:postgresql://postgres:5432/app"
  echo "DB_USERNAME=app"
  echo "DB_PASSWORD=test-$$-$RANDOM"
  printf '%s\n' "$SECRETS" | grep -E '^(JWT_SECRET|AES_KEY)='
  echo "JWT_COOKIE_SECURE=false"
  echo "FRONTEND_BIND=127.0.0.1"
  echo "FRONTEND_PORT=$PORT"
  echo "BACKEND_IMAGE=$BACKEND_IMAGE"
  echo "FRONTEND_IMAGE=$FRONTEND_IMAGE"
} > "$ENV_FILE"

echo "▶ 배포 compose 기동 ($PROJECT, $BASE)"
if compose up -d --build --wait --wait-timeout 300 > "$TMP/up.log" 2>&1; then
  pass "prod stack becomes healthy"
else
  fail "prod stack becomes healthy" "$(tail -5 "$TMP/up.log")"
  compose ps -a
  compose logs --no-color --tail=100 backend
  echo
  echo "passed: $PASSED, failed: $FAILED"
  exit 1
fi

code="$(curl -s --max-time 10 -o "$TMP/page" -w '%{http_code}' "$BASE/")"
health="$(curl -s --max-time 10 -o /dev/null -w '%{http_code}' "$BASE/healthz")"
if [[ "$code" == 200 && "$(cat "$TMP/page")" == *'<div id="root"'* && "$health" == 200 ]]; then
  pass "page and healthz through nginx"
else
  fail "page and healthz through nginx" "GET / → $code, GET /healthz → $health"
fi

code="$(curl -s --max-time 10 -o "$TMP/login" -w '%{http_code}' -X POST "$BASE/api/auth/login" \
  -H 'Content-Type: application/json' --data '{"loginId":"nobody","password":"wrong-password"}')"
if [[ "$code" == 401 && "$(cat "$TMP/login")" == *'"code":"A003"'* ]]; then
  pass "wrong login reaches the backend"
else
  fail "wrong login reaches the backend" "HTTP $code: $(head -c 300 "$TMP/login")"
fi

if compose exec -T backend healthcheck.sh /v3/api-docs >/dev/null 2>&1; then
  fail "swagger is disabled" "/v3/api-docs answered 200 inside the backend container"
else
  pass "swagger is disabled"
fi

backend_port="$(compose port backend 8080 2>/dev/null)"
db_port="$(compose port postgres 5432 2>/dev/null)"
# 공개되지 않은 포트는 빈 값 또는 ":0" 으로 나온다 (compose 버전에 따라 다름)
if [[ ! "$backend_port" =~ :[1-9] && ! "$db_port" =~ :[1-9] ]]; then
  pass "backend and db ports are not published"
else
  fail "backend and db ports are not published" "backend: '$backend_port', postgres: '$db_port'"
fi

if [[ $FAILED -ne 0 ]]; then
  compose logs --no-color --tail=100 backend
fi

echo
echo "passed: $PASSED, failed: $FAILED"
[[ $FAILED -eq 0 ]]
