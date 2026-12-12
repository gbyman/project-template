#!/usr/bin/env bash
# =========================================================
# nginx 설정 테스트 (Docker 필요): IP 기준 요청 제한 · 실제 클라이언트 IP · 보안 헤더(CSP/HSTS) · non-root 기동
#   cd frontend && ./nginx/test-nginx.sh
# 실제 non-root nginx 이미지에 default.conf.template 을 넣고, 가짜 backend 를 붙여 HTTP 로 검증한다.
# =========================================================
set -euo pipefail

cd "$(dirname "$0")"
NGINX_IMAGE="${NGINX_IMAGE:-nginxinc/nginx-unprivileged:1.29-alpine}"
ID="nginx-test-$$"
NET="$ID-net"
FAILED=0

cleanup() {
  docker rm -f "$ID-backend" "$ID-proxy" >/dev/null 2>&1 || true
  docker network rm "$NET" >/dev/null 2>&1 || true
}
trap cleanup EXIT

docker network create "$NET" >/dev/null

# 가짜 backend: 모든 요청에 200, /api/locked 는 backend 자체 429 (로그인 잠금 A102 흉내)
docker run -d --name "$ID-backend" --network "$NET" --network-alias backend "$NGINX_IMAGE" sh -c "cat > /etc/nginx/conf.d/default.conf <<'CONF'
server {
    listen 8080;
    default_type application/json;
    location /api/forwarding { return 200 '\$http_x_forwarded_proto|\$http_x_forwarded_host|\$http_forwarded|\$http_x_forwarded_port'; }
    location /api/locked { return 429 '{\"error\":{\"code\":\"A102\"}}'; }
    location / { return 200 '{\"success\":true}'; }
}
CONF
nginx -g 'daemon off;'" >/dev/null

REAL_IP_MOUNT=()
[[ -f 25-real-ip.sh ]] && REAL_IP_MOUNT=(-v "$PWD/25-real-ip.sh:/docker-entrypoint.d/25-real-ip.sh:ro")
SEC_HEADERS_MOUNT=()
[[ -f 30-security-headers.sh ]] && SEC_HEADERS_MOUNT=(-v "$PWD/30-security-headers.sh:/docker-entrypoint.d/30-security-headers.sh:ro")

# 테스트 대상 nginx. $1 = 추가 docker run 옵션(환경변수)
start_proxy() {
  docker rm -f "$ID-proxy" >/dev/null 2>&1 || true
  # shellcheck disable=SC2068
  docker run -d --name "$ID-proxy" --network "$NET" -p 127.0.0.1::8080 \
    -e BACKEND_URL=http://backend:8080 \
    -e RATE_LIMIT_LOGIN=6r/m -e RATE_LIMIT_LOGIN_BURST=2 \
    -e RATE_LIMIT_API=1r/s -e RATE_LIMIT_API_BURST=5 \
    $@ \
    -v "$PWD/default.conf.template:/etc/nginx/templates/default.conf.template:ro" \
    ${REAL_IP_MOUNT[@]+"${REAL_IP_MOUNT[@]}"} \
    ${SEC_HEADERS_MOUNT[@]+"${SEC_HEADERS_MOUNT[@]}"} \
    "$NGINX_IMAGE" >/dev/null
  PORT=$(docker port "$ID-proxy" 8080/tcp | head -1 | sed 's/.*://')
  for _ in $(seq 1 50); do
    curl -s -o /dev/null "http://127.0.0.1:$PORT/" && return 0   # /api 는 한도를 소모하므로 정적 경로로 확인
    sleep 0.2
  done
  echo "nginx did not start:"; docker logs "$ID-proxy"; exit 1
}

# 같은 X-Forwarded-For 로 n 번. $1=path $2=n $3=ip
hit_as() {
  local codes=""
  for _ in $(seq 1 "$2"); do
    codes+="$(curl -s -o /dev/null -w '%{http_code}' -X POST -H "X-Forwarded-For: $3" "http://127.0.0.1:$PORT$1") "
  done
  echo "${codes% }"
}

# n 번 요청해 상태코드를 공백 구분으로 출력. $1=method $2=path $3=n [$4=X-Forwarded-For prefix: 요청마다 다른 IP]
hit() {
  local codes=""
  for i in $(seq 1 "$3"); do
    local xff=()
    [[ -n "${4:-}" ]] && xff=(-H "X-Forwarded-For: $4.$i")
    codes+="$(curl -s -o /dev/null -w '%{http_code}' -X "$1" ${xff[@]+"${xff[@]}"} "http://127.0.0.1:$PORT$2") "
  done
  echo "${codes% }"
}

header_val() {
  curl -sI "http://127.0.0.1:$PORT$1" | tr -d '\r' | awk -v h="$(printf '%s' "$2" | tr '[:upper:]' '[:lower:]')" '
    tolower($0) ~ ("^" h ":") { sub(/^[^:]+:[[:space:]]*/, ""); print; exit }
  '
}

check() { # name expected actual
  if [[ "$3" == "$2" ]]; then echo "  ✓ $1"; else echo "  ✗ $1"; echo "      expected: $2"; echo "      actual:   $3"; FAILED=1; fi
}

echo "▶ 요청 제한 및 보안 헤더 (프록시 미지정)"
start_proxy
check "컨테이너가 non-root UID 로 실행됨" \
  "101" "$(docker exec "$ID-proxy" id -u)"
check "/healthz 는 200 ok (컨테이너 헬스체크용, SPA 로 넘어가지 않음)" \
  "ok 200" "$(curl -s -w ' %{http_code}' "http://127.0.0.1:$PORT/healthz")"
check "SPA (/ → /index.html) 에 X-Frame-Options 가 유지됨 (location add_header 상속 누락 방지)" \
  "DENY" "$(header_val / X-Frame-Options)"
check "SPA (/ → /index.html) 에 X-Content-Type-Options 가 유지됨" \
  "nosniff" "$(header_val / X-Content-Type-Options)"
check "SPA (/ → /index.html) 에 Referrer-Policy 가 유지됨" \
  "strict-origin-when-cross-origin" "$(header_val / Referrer-Policy)"
check "SPA (/ → /index.html) 에 Permissions-Policy 가 포함됨" \
  "camera=(), microphone=(), geolocation=(), payment=()" "$(header_val / Permissions-Policy)"
check "SPA (/ → /index.html) 에 CSP(frame-ancestors 'none') 가 포함됨" \
  "yes" "$(header_val / Content-Security-Policy | grep -q "frame-ancestors 'none'" && echo yes || echo no)"
check "SPA (/ → /index.html) 에 Cache-Control: no-cache 가 유지됨" \
  "no-cache" "$(header_val / Cache-Control)"
check "기본(HSTS_MAX_AGE=0)에서는 HSTS 헤더를 보내지 않음" \
  "" "$(header_val / Strict-Transport-Security)"
check "로그인: burst(2)+1 까지 허용, 이후 429" \
  "200 200 200 429 429" "$(hit POST /api/auth/login 5)"
check "429 응답은 ApiResponse JSON (code C429)" \
  '"code":"C429"' "$(curl -s -X POST "http://127.0.0.1:$PORT/api/auth/login" | grep -o '"code":"C429"')"
check "로그인 제한은 일반 API 와 별도 (일반 API 는 아직 여유)" \
  "200" "$(hit GET /api/notices 1)"
check "일반 API: burst(5)+1 까지 허용(위에서 1회 사용), 이후 429" \
  "200 200 200 200 200 429 429" "$(hit GET /api/stats 7)"
check "정적 파일(SPA)은 제한하지 않음" \
  "200 200 200 200 200 200 200 200 200 200" "$(for _ in $(seq 1 10); do curl -s -o /dev/null -w '%{http_code} ' "http://127.0.0.1:$PORT/"; done | sed 's/ $//')"
check "프록시 미지정 시 X-Forwarded-For 위조로 우회 불가" \
  "429 429 429" "$(hit POST /api/auth/login 3 10.9.9)"

echo "▶ HSTS 및 외부 API_BASE_URL CSP 옵션"
start_proxy -e HSTS_MAX_AGE=31536000 -e API_BASE_URL=https://api.example.test/v1
check "HSTS_MAX_AGE=31536000 지정 시 Strict-Transport-Security 헤더 출력" \
  "max-age=31536000; includeSubDomains" "$(header_val / Strict-Transport-Security)"
check "API_BASE_URL 지정 시 CSP connect-src 에 해당 출처 추가" \
  "yes" "$(header_val / Content-Security-Policy | grep -q "connect-src 'self' https://api.example.test;" && echo yes || echo no)"

echo "▶ 신뢰 프록시 지정 (TRUSTED_PROXIES) → 실제 클라이언트 IP 별로 제한"
start_proxy -e TRUSTED_PROXIES=0.0.0.0/0
check "사용자(IP)가 다르면 각자 한도 (사내 프록시 뒤 다수 사용자)" \
  "200 200 200 200 200 200 200 200" "$(hit POST /api/auth/login 8 10.1.1)"
check "같은 사용자(IP)는 여전히 제한" \
  "200 200 200 429" "$(hit_as /api/auth/login 4 10.2.2.2)"
check "backend 가 보낸 429(로그인 잠금 A102)는 nginx 가 덮어쓰지 않음" \
  '"code":"A102"' "$(curl -s "http://127.0.0.1:$PORT/api/locked" -H 'X-Forwarded-For: 10.3.3.3' | grep -o '"code":"A[0-9]*"' || true)"

forwarded_authority() {
  curl -s -H 'Host: portal.example.test:8443' -H "X-Forwarded-Proto: $1" \
    -H 'X-Forwarded-For: 10.4.4.4' -H 'Forwarded: proto=http;host=unused.example.test' \
    -H 'X-Forwarded-Port: 1234' "http://127.0.0.1:$PORT/api/forwarding"
}
check "신뢰 프록시의 HTTPS 스킴과 공개 Host 포트를 전달한다" \
  'https|portal.example.test:8443||' "$(forwarded_authority https)"
check "유효하지 않은 스킴 헤더는 nginx 의 스킴을 사용한다" \
  'http|portal.example.test:8443||' "$(forwarded_authority 'https, http')"
start_proxy
check "신뢰하지 않는 직접 요청의 전달 헤더는 백엔드의 출처를 바꾸지 못한다" \
  'http|portal.example.test:8443||' "$(forwarded_authority https)"

if [[ $FAILED -ne 0 ]]; then echo "FAILED"; exit 1; fi
echo "OK"
