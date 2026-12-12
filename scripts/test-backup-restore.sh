#!/usr/bin/env bash
# 격리된 운영 Compose에서 실제 첨부·암호화·감사 데이터 백업과 복원을 검증한다.
set -euo pipefail

cd "$(dirname "$0")/.."
umask 077
tmp="$(mktemp -d)"
project="backup-fixture-$$-$RANDOM"
env_file="$tmp/source.env"
bundle="$tmp/backup bundle"

clean_env() {
  env -i PATH="$PATH" HOME="$HOME" \
    ${DOCKER_HOST:+DOCKER_HOST="$DOCKER_HOST"} ${DOCKER_CONTEXT:+DOCKER_CONTEXT="$DOCKER_CONTEXT"} \
    ${DOCKER_CONFIG:+DOCKER_CONFIG="$DOCKER_CONFIG"} ${DOCKER_TLS_VERIFY:+DOCKER_TLS_VERIFY="$DOCKER_TLS_VERIFY"} \
    ${DOCKER_CERT_PATH:+DOCKER_CERT_PATH="$DOCKER_CERT_PATH"} "$@"
}

compose() {
  clean_env docker compose -f docker-compose.prod.yml --env-file "$env_file" "$@"
}

cleanup() {
  local status=$?
  if [[ $status -ne 0 ]]; then
    compose ps -a || true
    compose logs --no-color --tail=40 || true
  fi
  compose down -v --remove-orphans || true
  docker image rm "$project-backend:test" "$project-frontend:test" >/dev/null 2>&1 || true
  rm -rf "$tmp"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

{
  printf '%s\n' "COMPOSE_PROJECT_NAME=$project" COMPOSE_PROFILES=db \
    DB_URL=jdbc:postgresql://postgres:5432/app DB_USERNAME=app "DB_PASSWORD=$(openssl rand -hex 16)" \
    FRONTEND_BIND=127.0.0.1 FRONTEND_PORT=0 JWT_COOKIE_SECURE=false \
    "BACKEND_IMAGE=$project-backend:test" "FRONTEND_IMAGE=$project-frontend:test" \
    AES_KEY=VVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVVU=
  ./scripts/gen-secrets.sh | grep '^JWT_SECRET='
} > "$env_file"

compose up -d --build --wait --wait-timeout 300
base="http://$(compose port frontend 8080)"
password="$(openssl rand -hex 16)"
printf '%s\n' "$password" | compose run --rm -T --no-deps backend \
  create-admin --login-id=backup-admin --name='백업 검증 관리자'

token="$(curl -fsS --max-time 15 -H 'Content-Type: application/json' -H "Origin: $base" \
  --data "{\"loginId\":\"backup-admin\",\"password\":\"$password\"}" "$base/api/auth/login" \
  | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"]["accessToken"])')"
printf 'Backup restore fixture %s\n' "$project" > "$tmp/payload.txt"
attachment_id="$(curl -fsS --max-time 15 -H "Authorization: Bearer $token" \
  -F "file=@$tmp/payload.txt" "$base/api/files" \
  | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"]["id"])')"
curl -fsS --max-time 15 -H "Authorization: Bearer $token" "$base/api/files/$attachment_id" > "$tmp/download.txt"
cmp "$tmp/payload.txt" "$tmp/download.txt"

# 위 AES_KEY로 암호화한 시험용 평문 010-0000-4242. 개인정보 필드를 추가로 노출할 필요 없이 점검한다.
compose exec -T postgres psql -q -v ON_ERROR_STOP=1 -U app -d app <<'SQL'
UPDATE users SET phone = 'AAECAwQFBgcICQoLPQ+jgOxhtmfdzPPtkUH2a/TfDEGmeS/PGrHxVbc=' WHERE login_id = 'backup-admin';
SQL

if clean_env make -s prod-backup PROD_ENV="$env_file" BACKUP_DIR="$bundle" > "$tmp/running.log" 2>&1; then
  echo '실행 중인 스택의 백업을 거부해야 합니다.' >&2
  exit 1
fi
grep -q 'frontend와 backend를 중지' "$tmp/running.log"
test ! -e "$bundle"
echo 'PASS  실행 중인 앱 백업 거부'

compose stop frontend backend
clean_env make -s prod-backup PROD_ENV="$env_file" BACKUP_DIR="$bundle"
clean_env make -s prod-restore-check PROD_ENV="$env_file" BACKUP_DIR="$bundle" | tee "$tmp/restore.log"
grep -q '첨부파일 SHA-256 일치: 1개' "$tmp/restore.log"
grep -Eq '첨부파일 1, 암호화 컬럼 1, 감사 로그 [1-9][0-9]*' "$tmp/restore.log"
echo 'PASS  복원한 파일·암호화 컬럼·감사 로그 확인'

{ grep -v '^AES_KEY=' "$env_file"; printf 'AES_KEY=%s\n' "$(openssl rand -base64 32)"; } > "$tmp/wrong-key.env"
if clean_env make -s prod-restore-check PROD_ENV="$tmp/wrong-key.env" BACKUP_DIR="$bundle" > "$tmp/key.log" 2>&1; then
  echo '잘못된 AES_KEY로 복원 점검이 성공하면 안 됩니다.' >&2
  exit 1
fi
grep -q '암호화 컬럼 복호화 실패' "$tmp/key.log" || { tail -35 "$tmp/key.log"; exit 1; }
echo 'PASS  잘못된 AES_KEY 감지'

printf 'corruption' >> "$bundle/attachments.tar.gz"
if clean_env make -s prod-restore-check PROD_ENV="$env_file" BACKUP_DIR="$bundle" > "$tmp/corrupt.log" 2>&1; then
  echo '손상된 아카이브의 복원을 거부해야 합니다.' >&2
  exit 1
fi
grep -q '백업 파일 SHA-256이 일치하지 않습니다' "$tmp/corrupt.log"
echo 'PASS  손상된 아카이브를 복원 전에 거부'
