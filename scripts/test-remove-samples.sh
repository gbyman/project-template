#!/usr/bin/env bash
# =========================================================
# scripts/remove-samples.sh 테스트 (Docker 불필요)
#   ./scripts/test-remove-samples.sh
# 현재 작업 트리를 임시 폴더(경로에 공백 포함)에 복사해 새 git 저장소를 만들고,
# 사본 밖의 디렉터리에서 샘플 삭제 스크립트를 실행해 결과를 검사한다. 원본 저장소는 건드리지 않는다.
# 실제로 지운 뒤 빌드·테스트가 되는지는 CI job remove-samples 가 확인한다.
# macOS 기본 bash 3.2 호환 (mapfile, 연관 배열 사용 안 함)
# =========================================================
set -uo pipefail

REPO="$(cd "$(dirname "$0")/.." && pwd -P)"

# 샘플을 이미 지운 프로젝트에서는 의미가 없다 (CI 가 실패하지 않도록 건너뛴다)
if [[ ! -d "$REPO/frontend/src/features/sample" ]]; then
  echo "건너뜀: 샘플이 없는 프로젝트입니다 (make remove-samples 테스트는 샘플이 있을 때만 실행)"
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
run_remove() {
  OUT="$(cd "$TMP_ROOT" && "$SANDBOX/scripts/remove-samples.sh" "$@" 2>&1)"
  STATUS=$?
}

# .git 을 뺀 모든 파일의 내용 지문
snapshot() {
  (cd "$SANDBOX" && find . -path ./.git -prune -o -type f -print0 | sort -z | xargs -0 shasum) | shasum
}

expect_fail_unchanged() {
  local name="$1" message="$2"
  shift 2
  local before
  before="$(snapshot)"
  run_remove "$@"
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

# 패키지 폴더 (@SpringBootApplication 이 있는 곳, make init 후에도 찾는다)
base_dir() {
  (cd "$SANDBOX" && dirname "$(grep -rlE '^@SpringBootApplication' backend/src/main/java | head -1)")
}

# 남은 샘플 폴더 (없으면 빈 문자열)
sample_dirs_left() {
  (cd "$SANDBOX" && find backend/src frontend/src -type d -name sample | sort)
}

# 표시 대상 파일에 남은 표시 (없으면 빈 문자열, git grep 오류 시 에러 문자열 반환)
markers_left() {
  local out rc
  out="$(cd "$SANDBOX" && git grep -nE '>>> sample|<<< sample|// @sample[[:space:]]*$' -- \
    backend/src frontend/src CLAUDE.md README.md docs ':!docs/superpowers' ':!*.java' 2>&1)"
  rc=$?
  if [[ $rc -gt 1 ]]; then
    printf 'git-grep-error(%d): %s\n' "$rc" "$out"
  elif [[ $rc -eq 0 ]]; then
    printf '%s\n' "$out"
  fi
}

# 지금 있는 마이그레이션의 최대 V 번호 + 1 (새 V 파일이 추가돼도 테스트를 고치지 않게)
next_drop_file() {
  local max
  max="$(ls "$SANDBOX/$MIGRATION" | sed -n 's/^V\([0-9][0-9]*\)[._].*/\1/p' | sort -n | tail -1)"
  echo "V$((10#$max + 1))__drop_sample_tables.sql"
}

drop_files() {
  (cd "$SANDBOX" && ls backend/src/main/resources/db/migration | grep '__drop_sample_tables\.sql$')
}

# 실패 출력의 '되돌리기:' 명령을 저장소 밖에서 실행한 뒤 커밋 상태로 돌아왔는지 (문제를 출력, 없으면 빈 문자열)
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

ROUTER=frontend/src/app/router.tsx
LAYOUT=frontend/src/layouts/AppLayout.tsx
APP_YML=backend/src/main/resources/application.yml
MIGRATION=backend/src/main/resources/db/migration

# ---------- 사전 검사 ----------

new_sandbox
expect_fail_unchanged "rejects unknown option" "사용법" --bogus

new_sandbox
rm -rf "$SANDBOX/.git"
expect_fail_unchanged "refuses outside a git repository" "git 저장소가 아닙니다"

new_sandbox
echo "local edit" >> "$SANDBOX/README.md"
expect_fail_unchanged "refuses with uncommitted changes and changes nothing" "커밋하지 않은 변경"

new_sandbox
printf '  # >>> sample\n  dangling: true\n' >> "$SANDBOX/$APP_YML"
commit_sandbox "unbalanced marker"
expect_fail_unchanged "refuses unbalanced markers without changing files" "application.yml:"

new_sandbox
echo "local edit" >> "$SANDBOX/README.md"   # 미리보기는 작업 중인 트리에서도 허용
next_drop="$(next_drop_file)"
before="$(snapshot)"
run_remove --dry-run
if [[ $STATUS -ne 0 ]]; then
  fail "dry-run lists folders, blocks and the next V file without changes" "exit $STATUS. output: $OUT"
elif [[ "$OUT" != *"frontend/src/features/sample"* || "$OUT" != *"$APP_YML"* || "$OUT" != *"$next_drop"* ]]; then
  fail "dry-run lists folders, blocks and the next V file without changes" "missing items in output: $OUT"
elif [[ "$(snapshot)" != "$before" ]]; then
  fail "dry-run lists folders, blocks and the next V file without changes" "files changed"
else
  pass "dry-run lists folders, blocks and the next V file without changes"
fi

# ---------- 삭제 ----------

new_sandbox
next_drop="$(next_drop_file)"
run_remove
left_dirs="$(sample_dirs_left)"
left_markers="$(markers_left)"
drop="$(drop_files)"
if [[ $STATUS -ne 0 || "$OUT" != *"완료"* ]]; then
  fail "removes sample folders, markers and adds drop migration" "exit $STATUS. output: $OUT"
elif [[ -n "$left_dirs" || -n "$left_markers" ]]; then
  fail "removes sample folders, markers and adds drop migration" "left: $left_dirs $left_markers"
elif [[ "$drop" != "$next_drop" || "$(tr -d '\n' < "$SANDBOX/$MIGRATION/$drop")" != *"DROP TABLE IF EXISTS notice;"* ]]; then
  fail "removes sample folders, markers and adds drop migration" "drop migration: '$drop'"
elif [[ ! -f "$SANDBOX/backend/src/main/resources/db/seed/R__seed_local_data.sql" || ! -f "$SANDBOX/$ROUTER" || ! -f "$SANDBOX/$LAYOUT" ]]; then
  fail "removes sample folders, markers and adds drop migration" "seed/router/layout file was unexpectedly deleted"
elif grep -q "notice" "$SANDBOX/backend/src/main/resources/db/seed/R__seed_local_data.sql" \
  || grep -q "sample" "$SANDBOX/$ROUTER" "$SANDBOX/$LAYOUT"; then
  fail "removes sample folders, markers and adds drop migration" "seed/router/layout still mention samples"
elif ! grep -q "@AuditLog" "$SANDBOX/CLAUDE.md" \
  || ! grep -q "@AuditLog" "$SANDBOX/docs/CONVENTIONS.md" \
  || ! grep -q "감사 로그" "$SANDBOX/README.md"; then
  fail "removes sample folders, markers and adds drop migration" "common rules removed (CLAUDE.md/CONVENTIONS.md/README @AuditLog · 감사 로그)"
else
  pass "removes sample folders, markers and adds drop migration"
fi

commit_sandbox "samples removed"
expect_fail_unchanged "refuses when samples are already removed" "샘플이 없습니다"

# 사용자가 공통 파일을 고친 뒤에도: 사용자 줄은 남고 샘플 줄만 사라진다
new_sandbox
perl -pi -e 's#^(\s*)\{ index: true, element: page\(<HomePage />\) \},\n#$&$1\{ path: \x27board\x27, element: page(<HomePage />) \},\n#' "$SANDBOX/$ROUTER"
perl -pi -e 's#^(\s*)\{ to: \x27/\x27, label: \x27홈\x27, icon: House, end: true \},\n#$&$1\{ to: \x27/board\x27, label: \x27게시판\x27, icon: House \},\n#' "$SANDBOX/$LAYOUT"
printf '\nboard:\n  page-size: 30\n' >> "$SANDBOX/$APP_YML"
echo 'export const SAMPLE_RATE = 1 // sample data' >> "$SANDBOX/frontend/src/shared/lib/utils.ts"
echo 'export const SAMPLE_SIZE = 10 // sample' >> "$SANDBOX/frontend/src/shared/lib/utils.ts"
# 사용자 마이그레이션은 지금 최대 번호 다음으로 (새 V 파일이 추가돼도 테스트를 고치지 않게)
user_migration="$(next_drop_file | sed 's/__drop_sample_tables/__board/')"
echo 'CREATE TABLE board (id BIGINT PRIMARY KEY);' > "$SANDBOX/$MIGRATION/$user_migration"
expected_drop="$(next_drop_file)"
commit_sandbox "user changes"
run_remove
problems=""
grep -q "path: 'board'" "$SANDBOX/$ROUTER" || problems="$problems router-user-line"
grep -q "label: '게시판'" "$SANDBOX/$LAYOUT" || problems="$problems layout-user-line"
grep -q "page-size: 30" "$SANDBOX/$APP_YML" || problems="$problems yml-user-key"
grep -q "SAMPLE_RATE = 1 // sample data" "$SANDBOX/frontend/src/shared/lib/utils.ts" || problems="$problems user-comment"
grep -q "SAMPLE_SIZE = 10 // sample" "$SANDBOX/frontend/src/shared/lib/utils.ts" || problems="$problems user-plain-sample-comment"
[[ "$(drop_files)" == "$expected_drop" ]] || problems="$problems drop-file='$(drop_files)' expected='$expected_drop'"
(cd "$SANDBOX" && git diff --quiet -- docs/superpowers) || problems="$problems docs/superpowers-changed"
[[ -z "$(sample_dirs_left)$(markers_left)" ]] || problems="$problems samples-left"
if [[ $STATUS -ne 0 ]]; then
  fail "keeps user lines and docs/superpowers untouched" "exit $STATUS. output: $OUT"
elif [[ -n "$problems" ]]; then
  fail "keeps user lines and docs/superpowers untouched" "$problems"
else
  pass "keeps user lines and docs/superpowers untouched"
fi

# 사용자 도메인이 notice 테이블을 쓰면 DROP 하지 않는다
new_sandbox
BASE="$(base_dir)"
mkdir -p "$SANDBOX/$BASE/board"
printf 'package board;\n\n@Entity\n@Table(name = "notice")\npublic class Board {\n}\n' > "$SANDBOX/$BASE/board/Board.java"
commit_sandbox "user entity on notice table"
run_remove
if [[ $STATUS -ne 0 ]]; then
  fail "skips drop migration when user code maps the notice table" "exit $STATUS. output: $OUT"
elif [[ -n "$(drop_files)" ]]; then
  fail "skips drop migration when user code maps the notice table" "drop migration created: $(drop_files)"
elif [[ "$OUT" != *"Board.java"* ]]; then
  fail "skips drop migration when user code maps the notice table" "reason (file) not printed: $OUT"
elif [[ -n "$(sample_dirs_left)" ]]; then
  fail "skips drop migration when user code maps the notice table" "sample folders left: $(sample_dirs_left)"
else
  pass "skips drop migration when user code maps the notice table"
fi

# 큰 사용자 SQL 파일이 notice 를 쓰면 (첫 줄에서 일치 → 읽기를 일찍 멈춰도) DROP 하지 않는다
new_sandbox
{
  echo 'ALTER TABLE notice ADD COLUMN board_id BIGINT;'
  i=0
  while [[ $i -lt 3000 ]]; do
    echo "INSERT INTO board (id) VALUES ($i); -- padding padding padding padding padding"
    i=$((i + 1))
  done
} > "$SANDBOX/$MIGRATION/V4__board_data.sql"
commit_sandbox "large user migration on notice"
run_remove
if [[ $STATUS -ne 0 || -n "$(drop_files)" || "$OUT" != *"V4__board_data.sql"* ]]; then
  fail "skips drop migration when a large user SQL file uses notice" "exit $STATUS, drop: '$(drop_files)'. output: $(printf '%s' "$OUT" | tail -5)"
else
  pass "skips drop migration when a large user SQL file uses notice"
fi

# 대문자 테이블 이름도 같은 테이블 (PostgreSQL 은 따옴표 없는 이름을 소문자로)
new_sandbox
BASE="$(base_dir)"
mkdir -p "$SANDBOX/$BASE/board"
printf 'package board;\n\n@Entity\n@Table(schema = "app", name = "NOTICE")\npublic class Board {\n}\n' > "$SANDBOX/$BASE/board/Board.java"
commit_sandbox "user entity on NOTICE table"
run_remove
if [[ $STATUS -ne 0 || -n "$(drop_files)" ]]; then
  fail "skips drop migration for an uppercase NOTICE table mapping" "exit $STATUS, drop: '$(drop_files)'"
else
  pass "skips drop migration for an uppercase NOTICE table mapping"
fi

# 점·밑줄 버전, 0 으로 시작하는 버전 뒤에 번호를 매긴다 (가장 큰 주 버전 + 1)
new_sandbox
echo 'SELECT 1;' > "$SANDBOX/$MIGRATION/V08__padded.sql"
echo 'SELECT 1;' > "$SANDBOX/$MIGRATION/V2026_12_03__dated.sql"
echo 'SELECT 1;' > "$SANDBOX/$MIGRATION/V2026.1__dotted.sql"
commit_sandbox "user migrations with dotted and padded versions"
run_remove
if [[ $STATUS -ne 0 || "$(drop_files)" != "V2027__drop_sample_tables.sql" ]]; then
  fail "numbers the drop migration after dotted and padded versions" "exit $STATUS, drop: '$(drop_files)'. output: $(printf '%s' "$OUT" | tail -3)"
else
  pass "numbers the drop migration after dotted and padded versions"
fi

# 첫 도메인이 아직 샘플을 import 하면 완료라고 하지 않는다
new_sandbox
mkdir -p "$SANDBOX/frontend/src/features/board"
echo "import type { Notice } from '@/features/sample/notice/types'" > "$SANDBOX/frontend/src/features/board/x.ts"
commit_sandbox "user code importing a sample"
run_remove
problem="$(revert_problem)"
if [[ $STATUS -eq 0 || "$OUT" == *"완료"* ]]; then
  fail "fails with revert hint when user code still imports a sample" "exit $STATUS. output: $OUT"
elif [[ "$OUT" != *"features/board/x.ts"* ]]; then
  fail "fails with revert hint when user code still imports a sample" "leftover reference not printed: $OUT"
elif [[ -n "$problem" ]]; then
  fail "fails with revert hint when user code still imports a sample" "$problem"
else
  pass "fails with revert hint when user code still imports a sample"
fi

# make init 후에도 동작 (패키지 이름에 의존하지 않음)
new_sandbox
INIT_OUT="$(cd "$TMP_ROOT" && "$SANDBOX/scripts/init-project.sh" com.acme portal "ACME" 2>&1)"
if [[ $? -ne 0 ]]; then
  fail "works after make init" "init failed: $INIT_OUT"
else
  commit_sandbox "init"
  run_remove
  if [[ $STATUS -ne 0 ]]; then
    fail "works after make init" "exit $STATUS. output: $OUT"
  elif [[ -e "$SANDBOX/backend/src/main/java/com/acme/portal/sample" || -e "$SANDBOX/backend/src/test/java/com/acme/portal/sample" ]]; then
    fail "works after make init" "sample packages left under com/acme/portal"
  elif [[ -n "$(sample_dirs_left)$(markers_left)" ]]; then
    fail "works after make init" "left: $(sample_dirs_left) $(markers_left)"
  else
    pass "works after make init"
  fi
fi

echo
echo "passed: $PASSED, failed: $FAILED"
[[ $FAILED -eq 0 ]]
