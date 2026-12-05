#!/usr/bin/env bash
# =========================================================
# 비밀번호 한 줄을 읽어 stdout 으로 출력 (make prod-create-admin / prod-reset-admin-password 용)
#   - 터미널이면: 화면에 보이지 않게 두 번 입력받아 일치 확인 (안내는 stderr)
#   - 터미널이 아니면: 표준입력 첫 줄 (자동화·테스트용)
# 비밀번호는 호출한 셸의 변수로만 받아 컨테이너 표준입력으로 넘긴다 (인자·환경변수·파일에 남기지 않음)
# =========================================================
set -u

if [ -t 0 ]; then
  IFS= read -rs -p '비밀번호: ' pw
  echo >&2
  IFS= read -rs -p '비밀번호 확인: ' confirm
  echo >&2
  if [ "$pw" != "$confirm" ]; then
    echo '✖ 비밀번호가 일치하지 않습니다.' >&2
    exit 1
  fi
else
  IFS= read -r pw || [ -n "${pw:-}" ] || pw=""
fi

if [ -z "${pw:-}" ]; then
  echo '✖ 비밀번호가 비어 있습니다.' >&2
  exit 1
fi
printf '%s\n' "$pw"
