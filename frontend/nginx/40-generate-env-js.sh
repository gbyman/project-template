#!/bin/sh
# nginx 기동 전에 실행되어 런타임 환경변수로 /env.js 를 생성한다.
# 따옴표·역슬래시·개행·꺾쇠(< >)를 이스케이프해 JS 구문 오류와 </script> 주입을 방지한다.
set -eu

escape() {
  printf '%s' "$1" | sed \
    -e 's/\\/\\\\/g' \
    -e "s/'/\\\\'/g" \
    -e 's/</\\u003c/g' \
    -e 's/>/\\u003e/g' | \
  awk 'BEGIN{ORS=""}{gsub(/\r/, "\\r"); if(NR>1) printf "\\n"; printf "%s",$0}'
}

# Compose와 단독 컨테이너가 같은 기본 제목을 사용한다.
default_title='Project Template'
title=${APP_TITLE:-$default_title}

cat > /usr/share/nginx/html/env.js <<EOF
window.__ENV__ = {
  APP_TITLE: '$(escape "$title")',
  API_BASE_URL: '$(escape "${API_BASE_URL:-}")',
}
EOF

echo "[env.js] generated (APP_TITLE=$title)"
