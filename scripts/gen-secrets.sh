#!/usr/bin/env bash
# 운영용 비밀키 생성. 출력값을 K8s Secret / Azure Key Vault / .env 에 저장한다.
set -euo pipefail

gen() {
  if command -v openssl >/dev/null 2>&1; then
    openssl rand -base64 32
  else
    head -c 32 /dev/urandom | base64
  fi
}

echo "JWT_SECRET=$(gen)"
echo "AES_KEY=$(gen)"
echo
echo "# ⚠ AES_KEY 를 잃어버리면 암호화된 개인정보 컬럼을 복호화할 수 없습니다. 안전한 곳에 백업하세요."
