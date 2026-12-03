#!/usr/bin/env bash
# =========================================================
# 배포 compose (docker-compose.prod.yml) 실제 기동 테스트 (Docker 필요)
#   ./scripts/test-prod-compose.sh
# 운영자가 쓰는 make prod-up / prod-down 을 그대로 실행하고, 끝나면 컨테이너·볼륨·이미지를 지운다.
# 실제 배포와 겹치지 않도록 env 파일에 고유 프로젝트 이름(COMPOSE_PROJECT_NAME) · 이미지 태그 · 포트를 쓰고,
# 개발자 PC 의 .env/.env.prod 나 셸 환경변수는 읽지 않는다 (Docker 연결 변수만 전달).
#   1) 외부 DB 에 연결하지 못하는 경우: prod-up 이 실패하고, 안내한 로그 명령이 동작하는지
#   2) 내장 DB(COMPOSE_PROFILES=db): 기동, nginx 경유 응답, Swagger 꺼짐, 포트 비공개,
#      DEPLOY.md 의 최초 관리자 등록, 재빌드 없는 갱신(PROD_BUILD=), prod-down 이 DB 까지 내리는지
# =========================================================
set -uo pipefail

cd "$(dirname "$0")/.."
ID="fde-prod-test-$$"
PORT="${PROD_TEST_PORT:-18080}"
BASE="http://127.0.0.1:$PORT"
TMP="$(mktemp -d)"
BACKEND_IMAGE="$ID-backend:test"
FRONTEND_IMAGE="$ID-frontend:test"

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

# 빈 환경으로 실행 (Docker 연결 변수만 전달 - Colima/원격 데몬)
clean_env() {
  env -i PATH="$PATH" HOME="$HOME" \
    ${DOCKER_HOST:+DOCKER_HOST="$DOCKER_HOST"} ${DOCKER_CONTEXT:+DOCKER_CONTEXT="$DOCKER_CONTEXT"} \
    ${DOCKER_CONFIG:+DOCKER_CONFIG="$DOCKER_CONFIG"} "$@"
}

# make <target> <env 파일> [make 변수...] → OUT, STATUS
run_make() {
  local target="$1" env_file="$2"
  shift 2
  OUT="$(clean_env make -s "$target" PROD_ENV="$env_file" "$@" 2>&1)"
  STATUS=$?
}

# compose <env 파일> <명령...> : make 가 쓰는 것과 같은 compose 호출
compose() {
  local env_file="$1"
  shift
  clean_env docker compose -f docker-compose.prod.yml --env-file "$env_file" "$@"
}

containers() { docker ps -aq --filter "label=com.docker.compose.project=$1" | wc -l | tr -d ' '; }

cleanup() {
  for env_file in "$TMP"/*.env; do
    [[ -f "$env_file" ]] && compose "$env_file" down -v --remove-orphans >/dev/null 2>&1
  done
  docker rmi "$BACKEND_IMAGE" "$FRONTEND_IMAGE" >/dev/null 2>&1
  rm -rf "$TMP"
}
trap cleanup EXIT

SECRETS="$(./scripts/gen-secrets.sh)"
# write_env <파일> <프로젝트 이름> <DB_URL> <COMPOSE_PROFILES>
write_env() {
  {
    echo "COMPOSE_PROJECT_NAME=$2"
    echo "COMPOSE_PROFILES=$4"
    echo "DB_URL=$3"
    echo "DB_USERNAME=app"
    echo "DB_PASSWORD=test-$$-$RANDOM"
    printf '%s\n' "$SECRETS" | grep -E '^(JWT_SECRET|AES_KEY)='
    echo "JWT_COOKIE_SECURE=false"
    echo "FRONTEND_BIND=127.0.0.1"
    echo "FRONTEND_PORT=$PORT"
    echo "BACKEND_IMAGE=$BACKEND_IMAGE"
    echo "FRONTEND_IMAGE=$FRONTEND_IMAGE"
  } > "$1"
}

# ---------- 1) 외부 DB 연결 실패 ----------
EXT_ENV="$TMP/external.env"
write_env "$EXT_ENV" "$ID-ext" "jdbc:postgresql://no-such-db-host:5432/app" ""
echo "▶ 외부 DB 연결 실패 ($ID-ext)"
run_make prod-up "$EXT_ENV"
hint="$(printf '%s\n' "$OUT" | sed -n 's/^로그 확인: //p' | tail -1)"
if [[ $STATUS -eq 0 ]]; then
  fail "prod-up fails when the DB is unreachable" "prod-up succeeded"
elif [[ -z "$hint" ]]; then
  fail "prod-up fails when the DB is unreachable" "no '로그 확인:' hint. $(printf '%s' "$OUT" | tail -3)"
else
  pass "prod-up fails when the DB is unreachable"
  logs="$(clean_env bash -c "$hint" 2>&1)"
  if [[ $? -eq 0 && "$logs" == *"backend"* ]]; then
    pass "the printed log command works"
  else
    fail "the printed log command works" "command: $hint. output: $(printf '%s' "$logs" | head -3)"
  fi
fi
compose "$EXT_ENV" down -v --remove-orphans >/dev/null 2>&1

# ---------- 2) 내장 DB ----------
ENV_FILE="$TMP/prod.env"
write_env "$ENV_FILE" "$ID" "jdbc:postgresql://postgres:5432/app" "db"
echo "▶ 내장 DB ($ID, $BASE)"
run_make prod-up "$ENV_FILE"
if [[ $STATUS -eq 0 ]]; then
  pass "prod stack becomes healthy"
else
  fail "prod stack becomes healthy" "$(printf '%s' "$OUT" | tail -5)"
  compose "$ENV_FILE" logs --no-color --tail=100 backend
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

# 대조군: 같은 방식으로 준비 상태는 200 이어야 swagger 검사가 의미 있다
if ! compose "$ENV_FILE" exec -T backend healthcheck.sh >/dev/null 2>&1; then
  fail "swagger is disabled" "control check failed: readiness via exec did not return 200"
elif compose "$ENV_FILE" exec -T backend healthcheck.sh /v3/api-docs >/dev/null 2>&1; then
  fail "swagger is disabled" "/v3/api-docs answered 200 inside the backend container"
else
  pass "swagger is disabled"
fi

backend_port="$(compose "$ENV_FILE" port backend 8080 2>/dev/null)"
db_port="$(compose "$ENV_FILE" port postgres 5432 2>/dev/null)"
db_running="$(compose "$ENV_FILE" ps -q postgres 2>/dev/null)"
# 공개되지 않은 포트는 빈 값 또는 ":0" 으로 나온다 (compose 버전에 따라 다름)
if [[ -z "$db_running" ]]; then
  fail "backend and db ports are not published" "control check failed: postgres is not running"
elif [[ ! "$backend_port" =~ :[1-9] && ! "$db_port" =~ :[1-9] ]]; then
  pass "backend and db ports are not published"
else
  fail "backend and db ports are not published" "backend: '$backend_port', postgres: '$db_port'"
fi

# DEPLOY.md '최초 관리자 계정' 과 같은 명령 (해시는 변수로 넘겨 셸이 '$2b$..' 를 풀지 않게)
HASH='$2b$10$WXPBoKIGAxke5tPiMhIJGu1lSceXk5AlGakjidQFOmysS.Hno1AhS'   # Admin1234! (local 시드와 같은 해시)
compose "$ENV_FILE" exec -T postgres \
  psql -U app -d app -c "INSERT INTO users (login_id, password, name, role) VALUES ('admin', '{bcrypt}$HASH', '관리자', 'ADMIN');" \
  > "$TMP/psql" 2>&1
code="$(curl -s --max-time 10 -o "$TMP/admin" -w '%{http_code}' -X POST "$BASE/api/auth/login" \
  -H 'Content-Type: application/json' --data '{"loginId":"admin","password":"Admin1234!"}')"
if [[ "$code" == 200 ]]; then
  pass "first admin from DEPLOY.md can log in"
else
  fail "first admin from DEPLOY.md can log in" "psql: $(head -c 200 "$TMP/psql"). login HTTP $code: $(head -c 200 "$TMP/admin")"
fi

# 사내 registry 이미지로 갱신하는 경로: 재빌드하지 않는다
run_make prod-up "$ENV_FILE" PROD_BUILD=
if [[ $STATUS -eq 0 && "$OUT" != *"Building"* && "$OUT" != *"Built"* ]]; then
  pass "prod-up with PROD_BUILD= does not rebuild"
else
  fail "prod-up with PROD_BUILD= does not rebuild" "exit $STATUS. $(printf '%s\n' "$OUT" | grep -E 'Build' | head -3)"
fi

run_make prod-down "$ENV_FILE"
left="$(containers "$ID")"
if [[ $STATUS -eq 0 && "$left" == 0 ]]; then
  pass "prod-down stops every service including the bundled DB"
else
  fail "prod-down stops every service including the bundled DB" "exit $STATUS, containers left: $left. $(printf '%s' "$OUT" | tail -2)"
fi

echo
echo "passed: $PASSED, failed: $FAILED"
[[ $FAILED -eq 0 ]]
