#!/usr/bin/env bash
# =========================================================
# 컨테이너 헬스체크 (Dockerfile HEALTHCHECK): 백엔드가 요청을 받을 준비가 됐는지
#   healthcheck.sh [path]     기본 /actuator/health/readiness, 포트 ${SERVER_PORT:-8080}
# JRE 이미지에는 curl/wget 이 없고 폐쇄망에서는 설치도 어려워 bash 의 /dev/tcp 로 직접 요청한다.
# 상태줄이 HTTP/1.x 200 이면 성공(0), 503·연결 거부·무응답은 실패(1).
# K8s 는 이 스크립트 대신 actuator probe 를 쓴다 (application.yml management.endpoint.health.probes)
# =========================================================
set -u

HC_PATH="${1:-/actuator/health/readiness}"
PORT="${SERVER_PORT:-8080}"

exec 3<>"/dev/tcp/127.0.0.1/$PORT" 2>/dev/null || exit 1
printf 'GET %s HTTP/1.0\r\nHost: localhost\r\nConnection: close\r\n\r\n' "$HC_PATH" >&3
IFS= read -r -t 2 STATUS_LINE <&3 || exit 1
exec 3<&-

case "$STATUS_LINE" in
  "HTTP/1.0 200 "* | "HTTP/1.1 200 "*) exit 0 ;;
  *) exit 1 ;;
esac
