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

if [[ $STATUS -eq 0 && "$OUT" == *'JWT_REFRESH_REUSE_GRACE: 10s'* ]]; then
  pass "local backend receives the default refresh reuse grace"
else
  fail "local backend receives the default refresh reuse grace" "expected 10s"
fi

local_config JWT_REFRESH_REUSE_GRACE=19s
if [[ $STATUS -eq 0 && "$OUT" == *'JWT_REFRESH_REUSE_GRACE: 19s'* ]]; then
  pass "local backend receives the configured refresh reuse grace"
else
  fail "local backend receives the configured refresh reuse grace" "expected 19s"
fi

# ---------- 배포 compose (docker-compose.prod.yml) ----------

REQUIRED_VARS="DB_URL DB_USERNAME DB_PASSWORD JWT_SECRET AES_KEY JWT_COOKIE_SECURE"

# 필수 변수를 모두 채운 테스트 env (내장 DB 기준)
valid_prod_env() {
  cat <<'ENV'
DB_URL=jdbc:postgresql://postgres:5432/app
DB_USERNAME=app
DB_PASSWORD=test-password
JWT_SECRET=test-jwt-secret
AES_KEY=test-aes-key
JWT_COOKIE_SECURE=false
ENV
}

# prod_config <env 파일> [compose 옵션...]
prod_config() {
  local env_file="$1"
  shift
  compose_clean -f docker-compose.prod.yml --env-file "$env_file" "$@"
}

valid_prod_env > "$TMP/prod.env"

prod_config "$TMP/prod.env" --profile db
if [[ $STATUS -eq 0 && "$OUT" == *"name: project-template-prod"* ]]; then
  pass "prod config is valid with all required variables"
else
  fail "prod config is valid with all required variables" "exit $STATUS. $(printf '%s' "$OUT" | head -3)"
fi

if [[ $STATUS -eq 0 && "$OUT" == *'API_BASE_URL: ""'* ]]; then
  pass "prod frontend uses the same origin by default"
else
  fail "prod frontend uses the same origin by default" "expected an empty API_BASE_URL"
fi

{ valid_prod_env; echo "API_BASE_URL=https://api.example.test"; } > "$TMP/prod-api.env"
prod_config "$TMP/prod-api.env"
if [[ $STATUS -eq 0 && "$OUT" == *'API_BASE_URL: https://api.example.test'* ]]; then
  pass "prod frontend receives the configured API base URL"
else
  fail "prod frontend receives the configured API base URL" "expected https://api.example.test"
fi

for var in $REQUIRED_VARS; do
  valid_prod_env | grep -v "^$var=" > "$TMP/missing.env"
  prod_config "$TMP/missing.env" --profile db
  if [[ $STATUS -ne 0 && "$OUT" == *"$var"* ]]; then
    pass "prod config fails without $var"
  else
    fail "prod config fails without $var" "exit $STATUS. $(printf '%s' "$OUT" | head -2)"
  fi
done

# compose 는 프로필 밖 서비스(mysql)까지 보간하고 처음 만난 빈 값을 보고한다 (순서는 매번 다를 수 있다).
# 모든 필수 변수의 안내가 ".env.prod 에" 로 시작해야 어느 것이 먼저 걸려도 같은 안내가 나온다 - 아래 검사 참고
prod_config .env.prod.example --profile db
if [[ -f .env.prod.example && $STATUS -ne 0 && "$OUT" == *".env.prod 에"* ]]; then
  pass ".env.prod.example as-is is rejected"
else
  fail ".env.prod.example as-is is rejected" "exit $STATUS. $(printf '%s' "$OUT" | head -3)"
fi

# 필수 변수 안내는 모두 같은 형식 (위 검사가 어떤 변수가 먼저 걸려도 통과하도록, 그리고 사용자에게 같은 안내가 가도록)
OTHER_MESSAGES="$(grep -v '^[[:space:]]*#' docker-compose.prod.yml | grep -o ':?[^}]*}' | grep -v '^:?\.env\.prod 에 ' || true)"
if [[ -z "$OTHER_MESSAGES" ]]; then
  pass "every required prod variable points to .env.prod"
else
  fail "every required prod variable points to .env.prod" "$(printf '%s' "$OTHER_MESSAGES" | head -3)"
fi

prod_config "$TMP/prod.env" --profile db
if [[ $STATUS -eq 0 && "$(count 'published:')" -eq 1 && "$(count 'target: 8080$')" -eq 1 ]]; then
  pass "prod backend and postgres publish no ports"
else
  fail "prod backend and postgres publish no ports" "exit $STATUS. ports: $(printf '%s\n' "$OUT" | grep -E 'published:|target:' | tr -s ' ' | tr '\n' ' ')"
fi

if [[ $STATUS -eq 0 && "$OUT" == *"SPRING_PROFILES_ACTIVE: prod"* && "$OUT" == *'SWAGGER_ENABLED: "false"'* ]]; then
  pass "prod runs the prod profile with swagger off"
else
  fail "prod runs the prod profile with swagger off" "$(printf '%s\n' "$OUT" | grep -E 'SPRING_PROFILES_ACTIVE|SWAGGER_ENABLED')"
fi

prod_config "$TMP/prod.env"
if [[ $STATUS -eq 0 && "$(count '^  postgres:$')" -eq 0 && "$(count '^  backend:$')" -eq 1 ]]; then
  pass "prod config works without the db profile"
else
  fail "prod config works without the db profile" "exit $STATUS. $(printf '%s' "$OUT" | head -3)"
fi

# 로컬 스택이 만드는 이미지(<로컬 프로젝트 이름>-backend/-frontend)를 배포가 기본으로 가져다 쓰면 안 된다
local_config
local_status=$STATUS
local_name="$(printf '%s\n' "$OUT" | sed -n 's/^name: //p' | head -1)"
prod_config "$TMP/prod.env"
reused=""
image_count=0
for image in $(printf '%s\n' "$OUT" | sed -n 's/^ *image: //p'); do
  image_count=$((image_count + 1))
  case "${image%%:*}" in
    "$local_name-backend" | "$local_name-frontend") reused="$reused $image" ;;
  esac
done
if [[ $local_status -eq 0 && $STATUS -eq 0 && -n "$local_name" && $image_count -ge 2 && -z "$reused" ]]; then
  pass "prod images do not reuse the local stack's image names"
else
  fail "prod images do not reuse the local stack's image names" "local status=$local_status, prod status=$STATUS, local project='$local_name', images=$image_count, reused:$reused"
fi

# 내장 DB 선택은 .env.prod 의 COMPOSE_PROFILES 로 (모든 make prod-* 명령에 같은 선택이 적용되도록)
{ valid_prod_env; echo "COMPOSE_PROFILES=db"; } > "$TMP/prod-db.env"
prod_config "$TMP/prod-db.env"
if [[ $STATUS -eq 0 && "$(count '^  postgres:$')" -eq 1 ]]; then
  pass "COMPOSE_PROFILES=db in the env file enables the bundled DB"
else
  fail "COMPOSE_PROFILES=db in the env file enables the bundled DB" "exit $STATUS, postgres services: $(count '^  postgres:$')"
fi

# make prod-config 는 설정을 검사만 하고 비밀값을 화면(또는 CI 로그)에 찍지 않는다
OUT="$(env -i PATH="$PATH" HOME="$HOME" make -s prod-config PROD_ENV="$TMP/prod-db.env" 2>&1)"
STATUS=$?
if [[ $STATUS -eq 0 && "$OUT" != *"test-jwt-secret"* && "$OUT" != *"test-aes-key"* && "$OUT" != *"test-password"* ]]; then
  pass "make prod-config does not print secrets"
else
  fail "make prod-config does not print secrets" "exit $STATUS. $(printf '%s' "$OUT" | grep -E 'JWT_SECRET|AES_KEY|PASSWORD' | head -3)"
fi

check_db_config() {
  local label="$1" expected="$2" vendor="$3" profiles="$4" url="$5"
  shift 5
  {
    valid_prod_env | grep -v '^DB_URL='
    printf '%s\n' "DB_VENDOR=$vendor" "COMPOSE_PROFILES=$profiles" "DB_URL=$url"
  } > "$TMP/db-config.env"
  OUT="$(env -i PATH="$PATH" HOME="$HOME" "$@" make -s prod-config PROD_ENV="$TMP/db-config.env" 2>&1)"
  STATUS=$?
  if [[ "$OUT" == *test-password* || "$OUT" == *test-jwt-secret* || "$OUT" == *test-aes-key* || "$OUT" == *url-secret* ||
        ( -n "$url" && "$OUT" == *"$url"* ) ]]; then
    fail "$label" "prod-config printed sensitive settings"
  elif [[ "$expected" == ok && $STATUS -eq 0 && "$OUT" == *"배포 설정 OK"* ]]; then
    pass "$label"
  elif [[ "$expected" != ok && $STATUS -ne 0 && "$OUT" == *"$expected"* && "$OUT" != *"배포 설정 OK"* ]]; then
    pass "$label"
  else
    fail "$label" "exit $STATUS, unexpected validation result"
  fi
}

check_db_config "default vendor accepts external PostgreSQL" ok "" "" 'jdbc:postgresql://database.example.test/app'
check_db_config "accepts external MySQL with a JDBC option" ok mysql "" 'jdbc:mysql://database.example.test/app?sslMode=VERIFY_IDENTITY'
check_db_config "accepts external Oracle service URLs" ok oracle "" 'jdbc:oracle:thin:@//database.example.test:1521/FREEPDB1'
check_db_config "accepts bundled MySQL with a custom DB_NAME and URL options" ok mysql mysql 'jdbc:mysql://mysql/customer?useCursorFetch=true' DB_NAME=customer
check_db_config "rejects an unsupported DB_VENDOR" "DB_VENDOR는" mariadb "" 'jdbc:mariadb://database.example.test/app'
check_db_config "rejects the wrong JDBC vendor without printing URL credentials" "JDBC 종류" oracle db 'jdbc:postgresql://postgres/app?password=url-secret'
check_db_config "rejects an Oracle URL combined with the bundled PostgreSQL profile" "DB_VENDOR=postgresql" oracle db 'jdbc:oracle:thin:@//database.example.test:1521/FREEPDB1'
check_db_config "rejects both bundled databases enabled" "하나만" mysql db,mysql 'jdbc:mysql://mysql:3306/app'
check_db_config "rejects the bundled URL without its profile" "COMPOSE_PROFILES=db이 필요" postgresql "" 'jdbc:postgresql://postgres:5432/app'
check_db_config "rejects an external host when the bundled PostgreSQL profile is active" "서비스·포트·DB 이름" postgresql db 'jdbc:postgresql://database.example.test/app'
check_db_config "rejects the wrong bundled PostgreSQL port" "서비스·포트·DB 이름" postgresql db 'jdbc:postgresql://postgres:5544/app'
check_db_config "rejects a DB_NAME mismatch with a shell override" "서비스·포트·DB 이름" mysql mysql 'jdbc:mysql://mysql:3306/app' DB_NAME=customer
check_db_config "validates the effective DB_VENDOR from the shell" "JDBC 종류" postgresql "" 'jdbc:postgresql://database.example.test/app' DB_VENDOR=oracle
check_db_config "propagates a Compose interpolation failure" "DB_URL" postgresql "" ""

# Render the real Compose model while intercepting commands that would start containers.
cat > "$TMP/compose-for-up" <<'SH'
#!/usr/bin/env bash
case "$1" in
  config) exec docker compose -f docker-compose.prod.yml --env-file "$TEST_PROD_ENV" "$@" ;;
  up) printf 'compose up: %s\n' "$*" ;;
  port) printf '127.0.0.1:18080\n' ;;
  *) exit 1 ;;
esac
SH
chmod +x "$TMP/compose-for-up"

OUT="$(env -i PATH="$PATH" HOME="$HOME" TEST_PROD_ENV="$TMP/prod-db.env" \
  DB_VENDOR=oracle DB_URL=jdbc:oracle:thin:@//database.example.test:1521/FREEPDB1 \
  make -s prod-up PROD_ENV="$TMP/prod-db.env" PROD_COMPOSE="\"$TMP/compose-for-up\"" 2>&1)"
STATUS=$?
if [[ $STATUS -ne 0 && "$OUT" == *"COMPOSE_PROFILES=db에는 DB_VENDOR=postgresql"* && "$OUT" != *"compose up:"* ]]; then
  pass "prod-up stops before Compose up when DB settings disagree"
else
  fail "prod-up stops before Compose up when DB settings disagree" "exit $STATUS, expected the DB profile error without a Compose up call"
fi

OUT="$(env -i PATH="$PATH" HOME="$HOME" TEST_PROD_ENV="$TMP/prod-db.env" \
  make -s prod-up PROD_ENV="$TMP/prod-db.env" PROD_COMPOSE="\"$TMP/compose-for-up\"" PROD_BUILD= 2>&1)"
STATUS=$?
if [[ $STATUS -eq 0 && "$OUT" == *"배포 설정 OK"*"compose up: up -d --wait --wait-timeout 300"* ]]; then
  pass "prod-up validates before starting with PROD_BUILD empty"
else
  fail "prod-up validates before starting with PROD_BUILD empty" "exit $STATUS, expected successful validation followed by Compose up without a build"
fi

echo
echo "passed: $PASSED, failed: $FAILED"
[[ $FAILED -eq 0 ]]
