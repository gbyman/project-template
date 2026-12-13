#!/usr/bin/env bash
# =========================================================
# 배포 compose (docker-compose.prod.yml) 실제 기동 테스트 (Docker 필요)
#   ./scripts/test-prod-compose.sh
# 운영자가 쓰는 make prod-up / prod-down 을 그대로 실행하고, 끝나면 컨테이너·볼륨·이미지를 지운다.
# 실제 배포와 겹치지 않도록 env 파일에 고유 프로젝트 이름(COMPOSE_PROJECT_NAME) · 이미지 태그 · 포트를 쓰고,
# 개발자 PC 의 .env/.env.prod 나 셸 환경변수는 읽지 않는다 (Docker 연결 변수만 전달).
#   1) 외부 DB 에 연결하지 못하는 경우: prod-up 이 실패하고, 안내한 로그 명령이 동작하는지
#   2) 내장 DB(COMPOSE_PROFILES=db): 기동, nginx 경유 응답, Swagger 꺼짐, 포트 비공개,
#      make prod-create-admin / prod-reset-admin-password, 재빌드 없는 갱신(PROD_BUILD=), prod-down 이 DB 까지 내리는지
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

# ---------- 0) 비밀번호 입력 (Docker 불필요) ----------
# 터미널이 아니면 표준입력 첫 줄을 그대로 넘긴다 (자동화·테스트용). 터미널 입력(두 번 확인)은 수동 확인
pw="$(printf 'Secret12345\nnext\n' | ./scripts/read-password.sh 2>/dev/null)"
if [[ $? -eq 0 && "$pw" == "Secret12345" ]]; then
  pass "read-password takes the first stdin line"
else
  fail "read-password takes the first stdin line" "got: '$pw'"
fi
empty_out="$(printf '' | ./scripts/read-password.sh 2>&1)"
if [[ $? -ne 0 && "$empty_out" == *"비밀번호가 비어 있습니다"* ]]; then
  pass "read-password refuses empty stdin"
else
  fail "read-password refuses empty stdin" "got: '$empty_out'"
fi

# make 가 LOGIN_ID/NAME 을 셸 코드로 풀지 않는다 (따옴표·백틱이 든 이름도 그대로, 비밀번호는 인자에 없음)
# ($ 는 make 문법이라 make 가 먼저 푼다 - 값에 $ 를 쓰려면 $$)
FAKE_COMPOSE="$TMP/fake-compose"
printf '#!/usr/bin/env bash\ncat >/dev/null\nprintf "arg:%%s\\n" "$@"\n' > "$FAKE_COMPOSE"
chmod +x "$FAKE_COMPOSE"
touch "$TMP/fake.env"
odd_name='운영 "본사" `echo X` 관리자'
run_make prod-create-admin "$TMP/fake.env" PROD_COMPOSE="$FAKE_COMPOSE" LOGIN_ID=admin "NAME=$odd_name" <<<'Fake1234!x'
if [[ $STATUS -eq 0 && "$OUT" == *"arg:--name=$odd_name"* && "$OUT" == *"arg:--login-id=admin"* && "$OUT" != *"Fake1234!x"* ]]; then
  pass "make passes NAME with quotes and backticks intact"
else
  fail "make passes NAME with quotes and backticks intact" "exit $STATUS. $(printf '%s' "$OUT" | grep -E 'arg:|✖' | head -5)"
fi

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
health="$(curl -s --max-time 10 -o "$TMP/healthz" -w '%{http_code}' "$BASE/healthz")"
if [[ "$code" == 200 && "$(cat "$TMP/page")" == *'<div id="root"'* && "$health" == 200 && "$(cat "$TMP/healthz")" == "ok" ]]; then
  pass "page and healthz through nginx"
else
  fail "page and healthz through nginx" "GET / → $code, GET /healthz → $health ($(cat "$TMP/healthz" 2>/dev/null | head -c 80))"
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

# DEPLOY.md '최초 관리자 계정': make prod-create-admin (비밀번호는 표준입력, 이름에 공백)
login_code() {
  curl -s --max-time 10 -o "$TMP/admin" -w '%{http_code}' -X POST "$BASE/api/auth/login" \
    -H 'Content-Type: application/json' --data "{\"loginId\":\"$1\",\"password\":\"$2\"}"
}
run_make prod-create-admin "$ENV_FILE" LOGIN_ID=admin "NAME=운영 관리자" <<<'Admin1234!'
if [[ $STATUS -eq 0 && "$OUT" == *"✔ 관리자 생성 완료: admin"* && "$OUT" != *"Admin1234!"* ]]; then
  pass "prod-create-admin creates the first admin"
else
  fail "prod-create-admin creates the first admin" "exit $STATUS. $(printf '%s' "$OUT" | tail -5)"
fi
code="$(login_code admin 'Admin1234!')"
if [[ "$code" == 200 && "$(cat "$TMP/admin")" == *'"passwordChangeRequired":false'* ]]; then
  pass "first admin can log in"
else
  fail "first admin can log in" "login HTTP $code: $(head -c 200 "$TMP/admin")"
fi
name="$(compose "$ENV_FILE" exec -T postgres psql -U app -d app -tA -c "SELECT name FROM users WHERE login_id = 'admin'" 2>&1)"
if [[ "$name" == "운영 관리자" ]]; then
  pass "admin name with space is stored intact"
else
  fail "admin name with space is stored intact" "got: '$name'"
fi

run_make prod-create-admin "$ENV_FILE" LOGIN_ID=admin2 NAME=x <<<'Admin1234!'
if [[ $STATUS -ne 0 && "$OUT" == *"이미 사용 가능한 관리자가 있습니다"* ]]; then
  pass "second prod-create-admin is refused"
else
  fail "second prod-create-admin is refused" "exit $STATUS. $(printf '%s' "$OUT" | tail -3)"
fi

run_make prod-reset-admin-password "$ENV_FILE" LOGIN_ID=admin <<<'Reset5678!'
new_code="$(login_code admin 'Reset5678!')"
old_code="$(login_code admin 'Admin1234!')"
if [[ $STATUS -eq 0 && "$new_code" == 200 && "$old_code" == 401 && "$OUT" != *"Reset5678!"* ]]; then
  pass "prod-reset-admin-password sets a new password"
else
  fail "prod-reset-admin-password sets a new password" "exit $STATUS, new $new_code, old $old_code. $(printf '%s' "$OUT" | tail -3)"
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
