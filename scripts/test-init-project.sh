#!/usr/bin/env bash
# =========================================================
# scripts/init-project.sh 테스트 (화면 제목 확인에 Node.js 사용, Docker 불필요)
#   ./scripts/test-init-project.sh
# 현재 작업 트리를 임시 폴더(경로에 공백 포함)에 복사해 새 git 저장소를 만들고,
# 사본 밖의 디렉터리에서 초기화 스크립트를 실행해 결과를 검사한다. 원본 저장소는 건드리지 않는다.
# macOS 기본 bash 3.2 호환 (mapfile, 연관 배열 사용 안 함)
# =========================================================
set -uo pipefail

REPO="$(cd "$(dirname "$0")/.." && pwd -P)"

# 초기화된 고객 프로젝트에서는 원본 이름이 없어 의미가 없다 (CI 가 실패하지 않도록 건너뛴다)
if [[ ! -f "$REPO/backend/src/main/java/com/project/template/ProjectTemplateApplication.java" ]]; then
  echo "건너뜀: 이미 초기화된 프로젝트입니다 (make init 테스트는 템플릿에서만 실행)"
  exit 0
fi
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

# 실패 출력의 '되돌리기:' 명령을 저장소 밖에서 실행한 뒤 커밋 상태로 돌아왔는지 (실패 이유를 출력, 성공 시 빈 문자열)
revert_problem() {
  local cmd
  cmd="$(printf '%s\n' "$OUT" | sed -n 's/^되돌리기: //p' | tail -1)"
  if [[ -z "$cmd" ]]; then
    echo "no revert command in output"
    return
  fi
  (cd "$TMP_ROOT" && eval "$cmd") >/dev/null 2>&1 || { echo "revert command failed: $cmd"; return; }
  if [[ -n "$(cd "$SANDBOX" && git status --porcelain --untracked-files=all)" ]]; then
    echo "tree not restored by: $cmd"
  fi
}

# ---------- 사전 검사 ----------

new_sandbox
expect_fail_unchanged "same package is rejected" "원본 패키지(com.project.template)와 같거나 겹칩니다" com.project template

new_sandbox
expect_fail_unchanged "reserved project name" "사용할 수 없는 단어입니다: class" com.acme class
expect_fail_unchanged "reserved group segment in dry-run" "사용할 수 없는 단어입니다: int" --dry-run com.int.customer portal
expect_fail_unchanged "literal as a package segment" "사용할 수 없는 단어입니다: null" com.acme.null portal
expect_fail_unchanged "multiline title" "한 줄로 입력하세요" com.acme portal $'ACME\n포털'

new_sandbox
expect_fail_unchanged "sub package is rejected" "원본 패키지(com.project.template)와 같거나 겹칩니다" com.project.template x

new_sandbox
expect_fail_unchanged "parent package is rejected" "원본 패키지(com.project.template)와 같거나 겹칩니다" com project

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
expect_fail_unchanged "unknown option is rejected" "usage:" com.acme portal "ACME" --bogus

new_sandbox
expect_fail_unchanged "too many arguments are rejected" "usage:" com.acme portal "ACME" extra

new_sandbox
(cd "$SANDBOX" && git config status.showUntrackedFiles no)
echo "my notes about project-template" > "$SANDBOX/docs/my-notes.md"
expect_fail_unchanged "untracked file is rejected even when hidden by git config" "커밋하지 않은 변경이 있습니다" com.acme portal

new_sandbox
if expect_success "prefix-only package is allowed" com.project templatex; then
  if [[ -f "$SANDBOX/$MAIN/com/project/templatex/TemplatexApplication.java" ]]; then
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

# ---------- dry-run ----------

new_sandbox
before="$(snapshot)"
if expect_success "dry-run lists changes without changing files" --dry-run com.acme portal; then
  missing=""
  for want in "[dry-run]" "변경할 파일" "docker-compose.yml" "backend/src/main/java/com/project/template" "아무것도 바꾸지 않았습니다"; do
    [[ "$OUT" == *"$want"* ]] || missing="$missing '$want'"
  done
  if [[ -n "$missing" ]]; then
    fail "dry-run lists changes without changing files" "missing in output:$missing. output: $OUT"
  elif [[ "$(snapshot)" != "$before" ]]; then
    fail "dry-run lists changes without changing files" "files changed during dry-run"
  else
    pass "dry-run lists changes without changing files"
  fi
fi

new_sandbox
echo "local edit" >> "$SANDBOX/README.md"
if expect_success "dry-run works on a dirty tree" --dry-run com.acme portal; then
  if [[ "$OUT" == *"커밋하지 않은 변경이 있습니다"* ]]; then
    fail "dry-run works on a dirty tree" "dry-run should not check for uncommitted changes"
  else
    pass "dry-run works on a dirty tree"
  fi
fi

new_sandbox
before="$(snapshot)"
if expect_success "dry-run flag after the arguments is still a dry-run" com.acme portal "ACME" --dry-run; then
  if [[ "$OUT" != *"[dry-run]"* ]]; then
    fail "dry-run flag after the arguments is still a dry-run" "no [dry-run] in output: $OUT"
  elif [[ "$(snapshot)" != "$before" ]]; then
    fail "dry-run flag after the arguments is still a dry-run" "files changed"
  else
    pass "dry-run flag after the arguments is still a dry-run"
  fi
fi

# ---------- 실제 초기화 ----------

# 옛 이름(단어 경계, 바이너리 포함)이 남은 파일 - 초기화 스크립트와 이 테스트는 제외
leftovers() {
  (cd "$SANDBOX" && git grep -l --untracked -F -w \
    -e "com.project.template" -e "com/project/template" -e "ProjectTemplateApplication" -e "project-template" -e "Project Template" \
    -- . ':!scripts/init-project.sh' ':!scripts/test-init-project.sh')
}

new_sandbox
if expect_success "init renames everything" com.acme portal "ACME 포털"; then
  problems=""
  left="$(leftovers)"
  [[ -z "$left" ]] || problems="$problems; old names left in: $left"
  [[ -f "$SANDBOX/$MAIN/com/acme/portal/PortalApplication.java" ]] || problems="$problems; PortalApplication.java missing"
  [[ -d "$SANDBOX/backend/src/test/java/com/acme/portal" ]] || problems="$problems; test package missing"
  [[ ! -e "$SANDBOX/$MAIN/com/project" && ! -e "$SANDBOX/backend/src/test/java/com/project" ]] || problems="$problems; com/project still exists"
  grep -q '^group = "com.acme"' "$SANDBOX/backend/build.gradle.kts" || problems="$problems; gradle group"
  grep -q 'rootProject.name = "portal"' "$SANDBOX/backend/settings.gradle.kts" || problems="$problems; rootProject.name"
  grep -q '"name": "portal-frontend"' "$SANDBOX/frontend/package.json" || problems="$problems; package.json name"
  grep -q 'ACME 포털' "$SANDBOX/frontend/src/shared/config/env.ts" || problems="$problems; title in env.ts"
  if [[ -n "$problems" ]]; then
    fail "init renames everything" "${problems#; }"
  else
    pass "init renames everything"
  fi
fi

new_sandbox
if expect_success "prefix-only init passes the post-run check" com.project templatex; then
  if [[ "$OUT" == *"옛 이름이 남아 있습니다"* ]]; then
    fail "prefix-only init passes the post-run check" "post-run check mistook com.project.templatex for the old name"
  else
    pass "prefix-only init passes the post-run check"
  fi
fi

# 제목은 Vite 기본값과 컨테이너 런타임 설정에 전달한다. 로컬 env.js 는 Vite 설정을 가리지 않는다.
new_sandbox
title="O'Brien 포털"
title+=' "R&D" <팀> $5 \ HQ'
if (cd "$SANDBOX" && make -s init GROUP=com.acme PROJECT=portal "TITLE=$title") >"$TMP_ROOT/make.log" 2>&1 &&
   sed "s|/usr/share/nginx/html/env.js|runtime-env.js|" "$SANDBOX/frontend/nginx/40-generate-env-js.sh" > "$TMP_ROOT/runtime.sh" &&
   (cd "$TMP_ROOT" && APP_TITLE= sh runtime.sh) &&
   node - "$title" "$SANDBOX/frontend" "$TMP_ROOT/runtime-env.js" <<'JS'
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { runInThisContext } = require('node:vm')
const [title, frontend, runtime] = process.argv.slice(2)
global.window = {}
runInThisContext(readFileSync(frontend + '/public/env.js', 'utf8'))
assert.deepEqual(window.__ENV__, {})
const config = readFileSync(frontend + '/src/shared/config/env.ts', 'utf8')
const fallback = config.match(/appTitle: .* \|\| ('(?:\\.|[^'\\])*'),/)[1]
assert.equal(runInThisContext(fallback), title)
runInThisContext(readFileSync(runtime, 'utf8'))
assert.equal(window.__ENV__.APP_TITLE, title)
JS
then
  pass "make init preserves a quoted title in Vite and container settings"
else
  fail "make init preserves a quoted title in Vite and container settings" "$(tail -5 "$TMP_ROOT/make.log")"
fi

new_sandbox
printf 'APP_TITLE=Project Template\n' > "$SANDBOX/.env"
if expect_success "ignored files are not touched" com.acme portal; then
  if [[ "$(cat "$SANDBOX/.env")" == "APP_TITLE=Project Template" ]]; then
    pass "ignored files are not touched"
  else
    fail "ignored files are not touched" ".env was rewritten: $(cat "$SANDBOX/.env")"
  fi
fi

new_sandbox
printf 'x\0project-template' > "$SANDBOX/docs/blob.bin"
commit_sandbox "binary with old name"
run_init com.acme portal
missing=""
for want in "옛 이름이 남아 있습니다" "docs/blob.bin" "되돌리기: git -C"; do
  [[ "$OUT" == *"$want"* ]] || missing="$missing '$want'"
done
if [[ $STATUS -eq 0 ]]; then
  fail "leftover old name fails the run" "expected a non-zero exit, got 0"
elif [[ -n "$missing" ]]; then
  fail "leftover old name fails the run" "missing in output:$missing. output: $OUT"
else
  pass "leftover old name fails the run"
  problem="$(revert_problem)"
  if [[ -n "$problem" ]]; then
    fail "revert command works from outside the repo" "$problem"
  else
    pass "revert command works from outside the repo"
  fi
fi

new_sandbox
printf 'notes for project-template\n' > "$SANDBOX/-notes.md"
commit_sandbox "file name starting with a dash"
if expect_success "file name starting with a dash is replaced" com.acme portal; then
  if [[ "$(cat "$SANDBOX/-notes.md")" == "notes for portal" ]]; then
    pass "file name starting with a dash is replaced"
  else
    fail "file name starting with a dash is replaced" "content: $(cat "$SANDBOX/-notes.md")"
  fi
fi

# 권한으로 중간 실패를 만든다 (root 는 권한 검사를 건너뛰므로 제외)
if [[ "$(id -u)" -ne 0 ]]; then
  new_sandbox
  chmod a-w "$SANDBOX/$MAIN/com/project/template/common"   # 샘플을 지운 뒤에도 있는 공통 폴더
  run_init com.acme portal
  chmod -R u+w "$SANDBOX/backend"
  if [[ $STATUS -eq 0 ]]; then
    fail "failure midway prints the revert command" "expected a non-zero exit, got 0"
  elif [[ "$OUT" != *"✖"* || "$OUT" != *"되돌리기: git -C"* ]]; then
    fail "failure midway prints the revert command" "output: $OUT"
  else
    problem="$(revert_problem)"
    if [[ -n "$problem" ]]; then
      fail "failure midway prints the revert command" "$problem"
    else
      pass "failure midway prints the revert command"
    fi
  fi
else
  echo "SKIP  failure midway prints the revert command (running as root)"
fi

# 초기화된 프로젝트에서는 이 테스트가 의미 없다 (CI 가 고객 프로젝트에서 실패하지 않도록 건너뛴다)
new_sandbox
if expect_success "test suite skips in an initialized project (init)" com.acme portal; then
  commit_sandbox "initialized"
  OUT="$("$SANDBOX/scripts/test-init-project.sh" 2>&1)"
  STATUS=$?
  if [[ $STATUS -ne 0 || "$OUT" != *"건너뜀"* ]]; then
    fail "test suite skips in an initialized project" "exit $STATUS. output: $(printf '%s' "$OUT" | tail -3)"
  else
    pass "test suite skips in an initialized project"
  fi
fi

# CI stack-smoke 의 'make init' 단계: 템플릿이면 초기화, 초기화된 프로젝트(그 단계도 init 을 거친 뒤)면 건너뛴다
ci_init_step() {
  awk '/name: make init \(템플릿일 때만/ {f = 1; next}
       f && /run: \|/ {r = 1; next}
       r && /^      - / {exit}
       r {sub(/^          /, ""); print}' "$SANDBOX/.github/workflows/ci.yml"
}

new_sandbox
OUT="$(cd "$SANDBOX" && bash -c "$(ci_init_step)" 2>&1)"
STATUS=$?
if [[ $STATUS -ne 0 || ! -f "$SANDBOX/$MAIN/com/acme/portal/PortalApplication.java" ]]; then
  fail "CI init step initializes the template" "exit $STATUS. output: $(printf '%s' "$OUT" | tail -3)"
else
  pass "CI init step initializes the template"
  commit_sandbox "initialized by CI step"
  OUT="$(cd "$SANDBOX" && bash -c "$(ci_init_step)" 2>&1)"
  STATUS=$?
  if [[ $STATUS -ne 0 || "$OUT" != *"건너뜀"* ]]; then
    fail "CI init step skips an initialized project" "exit $STATUS. step: $(ci_init_step | head -1). output: $(printf '%s' "$OUT" | tail -3)"
  else
    pass "CI init step skips an initialized project"
  fi
fi

echo
echo "passed: $PASSED, failed: $FAILED"
[[ $FAILED -eq 0 ]]
