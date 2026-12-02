#!/bin/sh
# =========================================================
# 컨테이너 시작 스크립트
#  local 프로필에서만: 빈 JWT_SECRET / AES_KEY 는 "미설정"으로 → application-local.yml 샘플 키 사용.
#  (docker compose 의 ${VAR:-} 나 .env 의 "VAR=" 는 빈 문자열을 넘기는데,
#   Spring 은 빈 문자열도 '설정됨'으로 봐서 샘플 키 기본값을 쓰지 않는다)
#  그 외 프로필(prod, 실수로 비어 있는 프로필 포함)은 건드리지 않는다
#   → 키가 없으면 그대로 시작 실패(fail-fast). 빈 프로필은 default(local) 로 떨어지므로 특히 중요.
#  테스트: DockerEntrypointTest
# =========================================================
set -f   # JAVA_OPTS 의 * ? 가 파일명으로 확장되지 않도록

if [ "${SPRING_PROFILES_ACTIVE:-}" = "local" ]; then
    [ -n "${JWT_SECRET:-}" ] || unset JWT_SECRET
    [ -n "${AES_KEY:-}" ] || unset AES_KEY
fi

# JAVA_OPTS 는 공백으로 나뉘어 여러 옵션으로 전달되어야 하므로 따옴표 없이 사용
exec java $JAVA_OPTS -jar app.jar "$@"
