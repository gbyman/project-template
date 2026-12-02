#!/bin/sh
# =========================================================
# 컨테이너 시작 스크립트
#  빈 값 환경변수는 "미설정"으로 취급한다 → Spring 의 ${VAR:기본값} 이 적용되도록.
#  docker compose 의 ${VAR:-} 나 .env 의 "VAR=" 는 빈 문자열을 넘기는데,
#  Spring 은 빈 문자열도 '설정됨'으로 봐서 local 샘플 키 같은 기본값을 쓰지 않는다.
#  (prod 는 application.yml 기본값이 비어 있어 키 누락 시 그대로 시작 실패 = fail-fast 유지)
# =========================================================
for name in $(env | sed -n 's/^\([A-Za-z_][A-Za-z0-9_]*\)=$/\1/p'); do
    unset "$name"
done

# JAVA_OPTS 는 공백으로 나뉘어 여러 옵션으로 전달되어야 하므로 따옴표 없이 사용
exec java $JAVA_OPTS -jar app.jar "$@"
