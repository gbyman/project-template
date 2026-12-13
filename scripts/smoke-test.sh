#!/usr/bin/env bash
# =========================================================
# 실행 중인 전체 스택 확인 (make up 이후): nginx 를 거쳐 화면 · 로그인 · 로그인 사용자 조회(DB)
#   ./scripts/smoke-test.sh [base_url]      (= make smoke)
# base_url 기본값: docker compose 의 frontend 공개 포트 (.env 의 FRONTEND_PORT 반영), 못 찾으면 http://localhost:3000
# 계정: SMOKE_LOGIN_ID / SMOKE_PASSWORD (기본 local 시드 admin / Admin1234!)
# 로그인은 1회만 한다 (nginx 로그인 요청 제한: IP 당 분당 10회)
# curl 과 grep/sed 만 사용 (jq 불필요), macOS 기본 bash 3.2 호환
# =========================================================
set -uo pipefail

cd "$(dirname "$0")/.."

if [[ -n "${1:-}" ]]; then
  BASE_URL="${1%/}"
else
  PORT="$(docker compose --profile app port frontend 8080 2>/dev/null | head -1 | sed 's/.*://')"
  BASE_URL="http://localhost:${PORT:-3000}"
fi
LOGIN_ID="${SMOKE_LOGIN_ID:-admin}"
PASSWORD="${SMOKE_PASSWORD:-Admin1234!}"

BODY_FILE="$(mktemp)"
trap 'rm -f "$BODY_FILE"' EXIT
CODE=""
BODY=""

# request <method> <path> [curl 옵션...] → CODE, BODY
request() {
  local method="$1" path="$2"
  shift 2
  : > "$BODY_FILE"   # 응답이 없을 때 이전 요청의 본문이 남지 않도록
  CODE="$(curl -s --max-time 10 -o "$BODY_FILE" -w '%{http_code}' -X "$method" "$@" "$BASE_URL$path")" || CODE="000"
  BODY="$(cat "$BODY_FILE" 2>/dev/null || true)"
}

pass() { echo "PASS  $1"; }

fail() {
  echo "FAIL  $1"
  if [[ "$CODE" == 000 ]]; then
    echo "      응답 없음 (연결 실패 또는 10초 시간 초과)"
  else
    echo "      HTTP $CODE: $(printf '%s' "$BODY" | head -c 300)"
  fi
  echo "smoke test 실패 ($BASE_URL). 상태: docker compose --profile app ps / 로그: docker compose --profile app logs backend"
  exit 1
}

echo "▶ smoke test: $BASE_URL"

request GET /
if [[ "$CODE" == 200 && "$BODY" == *'<div id="root"'* ]]; then pass "화면 (GET /)"; else fail "화면 (GET /)"; fi

request GET /healthz
if [[ "$CODE" == 200 && "$BODY" == "ok" ]]; then pass "nginx 헬스체크 (GET /healthz)"; else fail "nginx 헬스체크 (GET /healthz)"; fi

# 브라우저와 같은 Origin 을 보내 nginx 뒤에서 동일 출처로 인식하는지도 확인한다.
AUTHORITY="${BASE_URL#*://}"
ORIGIN="${BASE_URL%%://*}://${AUTHORITY%%/*}"
request POST /api/auth/login -H "Origin: $ORIGIN" -H 'Content-Type: application/json' \
  --data "{\"loginId\":\"$LOGIN_ID\",\"password\":\"$PASSWORD\"}"
TOKEN="$(printf '%s' "$BODY" | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p')"
if [[ "$CODE" == 200 && -n "$TOKEN" ]]; then pass "로그인 ($LOGIN_ID)"; else fail "로그인 ($LOGIN_ID)"; fi

# 토큰 검증 + DB 사용자 조회 (샘플 도메인에 의존하지 않는다)
request GET /api/auth/me -H "Authorization: Bearer $TOKEN"
if [[ "$CODE" == 200 && "$BODY" == *"\"loginId\":\"$LOGIN_ID\""* ]]; then
  pass "로그인 사용자 (GET /api/auth/me)"
else
  fail "로그인 사용자 (GET /api/auth/me)"
fi

echo "✔ smoke test 통과"
