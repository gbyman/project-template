#!/usr/bin/env bash
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

mode="${1-compose}"
case "$mode" in
  compose|local) ;;
  *) printf '사용법: make doctor [MODE=compose|local]\n' >&2; exit 2 ;;
esac

failed=0
compose_ready=0
daemon_ready=0

pass() { printf 'PASS  %s\n' "$1"; }
fail() {
  printf 'FAIL  %s\n      %s\n' "$1" "$2" >&2
  failed=1
}

# Compose 버전에는 v 접두사나 배포판 접미사가 붙을 수 있다.
version_at_least() {
  local version="${1#v}" major="$2" minor="$3" patch="$4"
  [[ "$version" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)([-+].*)?$ ]] || return 1
  local actual_major="${BASH_REMATCH[1]}" actual_minor="${BASH_REMATCH[2]}" actual_patch="${BASH_REMATCH[3]}"
  (( 10#$actual_major > major ||
     (10#$actual_major == major && 10#$actual_minor > minor) ||
     (10#$actual_major == major && 10#$actual_minor == minor && 10#$actual_patch >= patch) ))
}

check_docker() {
  local version
  if ! command -v docker >/dev/null 2>&1; then
    fail 'Docker CLI 및 Docker Compose v2.20 이상 필요' 'Docker Desktop 또는 Docker Engine과 Compose 플러그인을 설치하세요.'
    return
  fi
  if version="$(docker compose version --short 2>/dev/null)"; then
    if version_at_least "$version" 2 20 0; then
      pass "Docker Compose ($version, v2.20 이상)"
      compose_ready=1
    else
      fail "Docker Compose ($version, v2.20 이상 필요)" 'Docker Desktop 또는 Compose 플러그인을 업데이트하세요.'
    fi
  else
    fail 'Docker Compose v2.20 이상 필요' 'Compose 플러그인을 설치하고 docker compose version을 확인하세요.'
  fi
  if version="$(docker version --format '{{.Server.Version}}' 2>/dev/null)" && [[ -n "$version" ]]; then
    pass "Docker 데몬 연결 ($version)"
    daemon_ready=1
  else
    fail 'Docker 데몬 연결 실패' 'Docker를 시작하고 docker context show 및 docker info로 연결과 권한을 확인하세요.'
  fi
}

check_java() {
  local java=java java_info java_home jdk version
  local launcher_version='version[[:blank:]]+"([0-9]+)'
  local compiler_version='^javac[[:blank:]]+25([.+-]|$)'
  local gradle_home="${GRADLE_USER_HOME:-${HOME:-}/.gradle}"
  if [[ -n "${JAVA_HOME:-}" ]]; then
    java="$JAVA_HOME/bin/java"
  fi
  if ! java_info="$("$java" -XshowSettings:properties -version 2>&1)" ||
     ! [[ "$java_info" =~ $launcher_version ]]; then
    fail 'Gradle 실행용 Java 17 이상 필요' 'JDK 25를 설치하고 JAVA_HOME 또는 PATH를 확인하세요.'
    return
  fi
  if (( BASH_REMATCH[1] < 17 )); then
    fail "Gradle 실행용 Java (${BASH_REMATCH[1]}, 17 이상 필요)" 'JDK 25를 설치하고 JAVA_HOME 또는 PATH를 확인하세요.'
    return
  fi
  pass "Gradle 실행용 Java (${BASH_REMATCH[1]})"
  java_home="$(sed -n 's/^[[:blank:]]*java\.home = //p' <<< "$java_info")"
  for jdk in "$java_home" "$gradle_home"/jdks/* "$gradle_home"/jdks/*/*/Contents/Home \
    /usr/lib/jvm/* /Library/Java/JavaVirtualMachines/*/Contents/Home \
    "${HOME:-}"/Library/Java/JavaVirtualMachines/*/Contents/Home; do
    if [[ -n "$jdk" && -x "$jdk/bin/java" && -x "$jdk/bin/javac" ]] &&
       version="$("$jdk/bin/javac" -version 2>&1)" && [[ "$version" =~ $compiler_version ]]; then
      pass "백엔드 JDK ($version)"
      return
    fi
  done
  fail '백엔드 JDK 25 필요' 'JDK 25를 설치하고 JAVA_HOME을 지정하세요. 인터넷이 연결된 환경에서는 make be로 Gradle이 내려받을 수 있습니다.'
}

check_node() {
  local version
  if ! version="$(node --version 2>/dev/null)"; then
    fail 'Node.js 22.12.0 이상 필요' 'Node.js와 npm을 설치하고 PATH를 확인하세요.'
    return 1
  fi
  if ! version_at_least "$version" 22 12 0; then
    fail "Node.js ($version, 22.12.0 이상 필요)" 'Node.js 22.12.0 이상으로 업데이트하세요.'
    return 1
  fi
  pass "Node.js ($version, 22.12.0 이상)"
  if version="$(npm --version 2>/dev/null)"; then
    pass "npm ($version)"
  else
    fail 'npm 실행 실패' 'Node.js와 함께 제공되는 npm을 설치하고 PATH를 확인하세요.'
  fi
}

check_ports() {
  local db_config='' running_port='' db_service db_port
  if (( compose_ready )); then
    if ! db_config="$(docker compose config --format json 2>/dev/null)"; then
      db_config=''
      fail 'DB 포트 설정 확인 실패' 'docker compose config --quiet로 Compose 설정과 .env를 확인하세요.'
    elif (( daemon_ready )); then
      read -r db_service db_port <<< "$(node -pe "const db = JSON.parse(require('fs').readFileSync(0)).services; db.oracle ? 'oracle 1521' : db.mysql ? 'mysql 3306' : 'postgres 5432'" <<< "$db_config")"
      running_port="$(docker compose port "$db_service" "$db_port" 2>/dev/null)" || running_port=''
    fi
  fi
  if ! node scripts/doctor-ports.cjs "${SERVER_PORT-8080}" "${SERVER_ADDRESS:-}" "$running_port" <<< "$db_config"; then
    failed=1
  fi
}

printf '개발 환경 사전 점검 (%s)\n' "$mode"
check_docker
if [[ "$mode" == local ]]; then
  check_java
  if check_node; then
    check_ports
  fi
fi

if (( failed )); then
  printf '사전 점검 실패. 위 항목을 확인하세요.\n' >&2
  exit 1
fi
printf '사전 점검 통과\n'
