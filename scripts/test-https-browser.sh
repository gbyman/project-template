#!/usr/bin/env bash
# 운영 Compose + 임시 TLS 프록시에서 Chromium 로그인 흐름 검증
# 준비: cd frontend && npm ci && npx playwright install chromium
set -euo pipefail

cd "$(dirname "$0")/.."
umask 077
test_dir="$(mktemp -d)"
test_dir="$(cd "$test_dir" && pwd -P)"
project="https-browser-$$-$RANDOM"
env_file="$test_dir/test.env"

compose() {
  env -i PATH="$PATH" HOME="$HOME" \
    ${DOCKER_HOST:+DOCKER_HOST="$DOCKER_HOST"} ${DOCKER_CONTEXT:+DOCKER_CONTEXT="$DOCKER_CONTEXT"} \
    ${DOCKER_CONFIG:+DOCKER_CONFIG="$DOCKER_CONFIG"} ${DOCKER_TLS_VERIFY:+DOCKER_TLS_VERIFY="$DOCKER_TLS_VERIFY"} \
    ${DOCKER_CERT_PATH:+DOCKER_CERT_PATH="$DOCKER_CERT_PATH"} \
    docker compose -p "$project" -f docker-compose.prod.yml -f scripts/https-browser/compose.yml \
      --env-file "$env_file" "$@"
}

cleanup() {
  local status=$?
  if [[ -f "$env_file" ]]; then
    if [[ $status -ne 0 ]]; then
      compose ps -a || true
      compose logs --no-color --tail=80 || true
    fi
    compose down -v --remove-orphans || true
    docker image rm "$project-backend:test" "$project-frontend:test" >/dev/null 2>&1 || true
  fi
  rm -rf "$test_dir"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

mkdir "$test_dir/tls"
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj '/CN=127.0.0.1' \
  -keyout "$test_dir/tls/localhost.key" -out "$test_dir/tls/localhost.crt" >/dev/null 2>&1
{
  printf '%s\n' \
    "HTTPS_TEST_DIR=$test_dir/tls" \
    COMPOSE_PROFILES=db DB_URL=jdbc:postgresql://postgres:5432/app DB_USERNAME=app \
    "DB_PASSWORD=$(openssl rand -hex 16)" \
    JWT_COOKIE_SECURE=true FRONTEND_BIND=127.0.0.1 FRONTEND_PORT=0 \
    "BACKEND_IMAGE=$project-backend:test" "FRONTEND_IMAGE=$project-frontend:test"
  ./scripts/gen-secrets.sh | grep -E '^(JWT_SECRET|AES_KEY)='
} > "$env_file"

echo '▶ 임시 TLS 프록시 기동'
compose up -d --no-deps tls-proxy
proxy_ip="$(docker inspect --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$(compose ps -q tls-proxy)")"
test -n "$proxy_ip"
printf 'TRUSTED_PROXIES=%s\n' "$proxy_ip" >> "$env_file"

echo '▶ 운영 Compose 빌드 및 기동'
compose up -d --build --wait --wait-timeout 300
https_address="$(compose port tls-proxy 443)"
test_url="https://$https_address"
curl --fail --silent --show-error --insecure --retry 5 --max-time 10 "$test_url/healthz" >/dev/null

echo '▶ 테스트 관리자 생성'
password="$(openssl rand -hex 16)"
printf '%s\n' "$password" | compose run --rm -T --no-deps backend \
  create-admin --login-id=https-smoke-admin --name='HTTPS 검증 관리자'

echo "▶ Chromium으로 HTTPS 로그인과 세션 복원 검증 ($test_url)"
HTTPS_TEST_URL="$test_url" HTTPS_TEST_PASSWORD="$password" npm --prefix frontend run test:e2e
