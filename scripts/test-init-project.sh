#!/usr/bin/env bash
# =========================================================
# scripts/init-project.sh 테스트 (Docker 불필요)
#   ./scripts/test-init-project.sh
# 현재 작업 트리를 임시 폴더(경로에 공백 포함)에 복사해 새 git 저장소를 만들고,
# 사본 밖의 디렉터리에서 초기화 스크립트를 실행해 결과를 검사한다. 원본 저장소는 건드리지 않는다.
# macOS 기본 bash 3.2 호환 (mapfile, 연관 배열 사용 안 함)
# =========================================================
set -uo pipefail

REPO="$(cd "$(dirname "$0")/.." && pwd -P)"
TMP_ROOT="$(mktemp -d)"
trap 'rm -rf "$TMP_ROOT"' EXIT

FAILED=0
PASSED=0
SANDBOX_COUNT=0
SANDBOX=""
OUT=""
STATUS=0

pass() {
  PASSED=$((PASSED + 1))
  echo "PASS  $1"
}

fail() {
  FAILED=$((FAILED + 1))
  echo "FAIL  $1"
  echo "      $2"
}

git_test() {
  git -c user.name=test -c user.email=test@example.com "$@"
}

# 현재 작업 트리(추적 파일 + 무시되지 않은 새 파일)를 공백 포함 경로에 복사하고 커밋한 새 저장소
new_sandbox() {
  SANDBOX_COUNT=$((SANDBOX_COUNT + 1))
  SANDBOX="$TMP_ROOT/repo copy $SANDBOX_COUNT"
  mkdir -p "$SANDBOX"
  (
    cd "$REPO" &&
      git ls-files -z -co --exclude-standard |
      while IFS= read -r -d '' f; do
        [[ -e "$f" ]] && printf '%s\0' "$f"
      done |
      tar --null -T - -cf -
  ) | tar -xf - -C "$SANDBOX"
  (cd "$SANDBOX" && git init -q && git add -A && git_test commit -q -m "template")
}

commit_sandbox() {
  (cd "$SANDBOX" && git add -A && git_test commit -q -m "$1")
}

# 사본 밖에서 실행 (저장소 루트가 아닌 cwd 에서도 동작해야 한다)
run_init() {
  OUT="$(cd "$TMP_ROOT" && "$SANDBOX/scripts/init-project.sh" "$@" 2>&1)"
  STATUS=$?
}

# .git 을 뺀 모든 파일의 내용 지문 (git 이 없는 사본, 무시 파일 변경까지 잡는다)
snapshot() {
  (cd "$SANDBOX" && find . -path ./.git -prune -o -type f -print0 | sort -z | xargs -0 shasum) | shasum
}

expect_fail_unchanged() {
  local name="$1" message="$2"
  shift 2
  local before
  before="$(snapshot)"
  run_init "$@"
  if [[ $STATUS -eq 0 ]]; then
    fail "$name" "expected a non-zero exit, got 0. output: $OUT"
  elif [[ "$OUT" != *"$message"* ]]; then
    fail "$name" "expected message '$message'. output: $OUT"
  elif [[ "$(snapshot)" != "$before" ]]; then
    fail "$name" "files changed although the run failed"
  else
    pass "$name"
  fi
}

expect_success() {
  local name="$1"
  shift
  run_init "$@"
  if [[ $STATUS -ne 0 ]]; then
    fail "$name" "expected exit 0, got $STATUS. output: $OUT"
    return 1
  fi
  return 0
}

MAIN=backend/src/main/java

# ---------- 사전 검사 ----------

new_sandbox
expect_fail_unchanged "same package is rejected" "원본 패키지(com.fde.template)와 같거나 겹칩니다" com.fde template

new_sandbox
expect_fail_unchanged "sub package is rejected" "원본 패키지(com.fde.template)와 같거나 겹칩니다" com.fde.template x

new_sandbox
expect_fail_unchanged "parent package is rejected" "원본 패키지(com.fde.template)와 같거나 겹칩니다" com fde

new_sandbox
mkdir -p "$SANDBOX/$MAIN/com/acme/portal"
echo "class Keep {}" > "$SANDBOX/$MAIN/com/acme/portal/Keep.java"
commit_sandbox "existing target"
expect_fail_unchanged "existing target dir is rejected" "새 패키지 디렉터리가 이미 있습니다" com.acme portal

new_sandbox
echo "local edit" >> "$SANDBOX/README.md"
expect_fail_unchanged "dirty tree is rejected" "커밋하지 않은 변경이 있습니다" com.acme portal

new_sandbox
rm -rf "$SANDBOX/.git"
expect_fail_unchanged "non-git copy is rejected" "git 저장소가 아닙니다" com.acme portal

new_sandbox
if expect_success "prefix-only package is allowed" com.fde templatex; then
  if [[ -f "$SANDBOX/$MAIN/com/fde/templatex/TemplatexApplication.java" ]]; then
    pass "prefix-only package is allowed"
  else
    fail "prefix-only package is allowed" "TemplatexApplication.java not found"
  fi
fi

new_sandbox
if expect_success "init then rerun is rejected (first run)" com.acme portal "ACME 포털"; then
  commit_sandbox "initialized"
  expect_fail_unchanged "init then rerun is rejected" "이미 초기화된 프로젝트입니다" com.other app
fi

echo
echo "passed: $PASSED, failed: $FAILED"
[[ $FAILED -eq 0 ]]
