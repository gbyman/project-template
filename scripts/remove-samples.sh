#!/usr/bin/env bash
# =========================================================
# 샘플 삭제 - 첫 업무 도메인을 만든 뒤 실행 (make remove-samples, 미리보기: DRY_RUN=1)
#   ./scripts/remove-samples.sh [--dry-run]
#
# 지우는 것 (공통 파일의 임의 텍스트는 바꾸지 않는다):
#   폴더  : backend <base>/sample (main·test), resources/mapper/sample, frontend/src/features/sample
#           (<base> = @SpringBootApplication 클래스가 있는 패키지 폴더, make init 후에도 찾는다)
#   표시  : '>>> sample' 이 있는 줄부터 '<<< sample' 이 있는 줄까지 (yml '#', sql '--', md '<!-- -->')
#           ts/tsx 에서 줄 끝이 '// @sample' 인 줄
#           대상은 git 이 관리하는 backend/src, frontend/src, CLAUDE.md, README.md, docs/ (docs/superpowers 제외)
#   DB    : 새 마이그레이션 V{최대+1}__drop_sample_tables.sql (DROP TABLE IF EXISTS notice;)
#           샘플 밖 코드·SQL 이 notice 테이블을 쓰면 만들지 않는다 (운영 데이터 보호)
# 결과는 git diff 로 확인하고 커밋한다. 실패하면 되돌리기 명령을 출력한다.
# macOS 기본 bash 3.2 호환 (mapfile, 연관 배열 사용 안 함), perl 사용
# =========================================================
set -uo pipefail

usage() {
  echo "사용법: $0 [--dry-run]" >&2
  exit 1
}

DRY_RUN=0
case $# in
  0) ;;
  1) [[ "$1" == "--dry-run" ]] && DRY_RUN=1 || usage ;;
  *) usage ;;
esac

command -v perl >/dev/null || { echo "perl 이 필요합니다" >&2; exit 1; }
command -v git >/dev/null || { echo "git 이 필요합니다" >&2; exit 1; }

die() {
  printf '✖ %s\n' "$@" >&2
  exit 1
}

# 실제 경로(-P): macOS 임시 폴더처럼 심볼릭 링크 경로면 git 이 돌려주는 경로와 달라진다
ROOT="$(cd "$(dirname "$0")/.." && pwd -P)"
cd "$ROOT"

MIGRATION_DIR=backend/src/main/resources/db/migration
NL=$'\n'

# ---------- 사전 검사: 파일을 하나라도 바꾸기 전에 모두 확인 ----------

TOPLEVEL="$(git rev-parse --show-toplevel 2>/dev/null || true)"
if [[ -z "$TOPLEVEL" || "$(cd "$TOPLEVEL" && pwd -P)" != "$ROOT" ]]; then
  die "git 저장소가 아닙니다 ($ROOT)." "결과를 git diff 로 확인하고 되돌릴 수 있도록 git 저장소에서 실행하세요."
fi

APP_CLASS="$(grep -rlE '^@SpringBootApplication' backend/src/main/java 2>/dev/null | head -1)"
[[ -n "$APP_CLASS" ]] || die "@SpringBootApplication 클래스를 찾지 못했습니다 (backend/src/main/java)."
BASE_REL="$(dirname "${APP_CLASS#backend/src/main/java/}")"

# 지울 폴더 (줄바꿈 구분)
SAMPLE_DIRS=""
for dir in "backend/src/main/java/$BASE_REL/sample" "backend/src/test/java/$BASE_REL/sample" \
  backend/src/main/resources/mapper/sample frontend/src/features/sample; do
  [[ -d "$dir" ]] && SAMPLE_DIRS="$SAMPLE_DIRS$dir$NL"
done
[[ -n "$SAMPLE_DIRS" ]] || die "샘플이 없습니다 (이미 지웠습니다)."

if [[ $DRY_RUN -eq 0 && -n "$(git status --porcelain --untracked-files=normal)" ]]; then
  die "커밋하지 않은 변경이 있습니다. 먼저 커밋하거나 stash 하세요 (결과를 git diff 로 확인하고 되돌리기 위해)."
fi

in_sample_dir() {
  local file="$1" dir
  while IFS= read -r dir; do
    [[ -n "$dir" && "$file" == "$dir/"* ]] && return 0
  done <<< "$SAMPLE_DIRS"
  return 1
}

# 표시를 찾을 파일 (샘플 폴더 안은 폴더째 지우므로 제외)
MARKER_FILES=""
while IFS= read -r -d '' file; do
  case "$file" in
    *.yml | *.yaml | *.sql | *.md | *.ts | *.tsx | *.properties | *.xml) ;;
    *) continue ;;
  esac
  [[ -f "$file" ]] || continue
  in_sample_dir "$file" && continue
  if grep -qE '>>> sample|<<< sample' "$file" || { [[ "$file" == *.ts || "$file" == *.tsx ]] && grep -qE '//[[:space:]]*@sample[[:space:]]*$' "$file"; }; then
    MARKER_FILES="$MARKER_FILES$file$NL"
  fi
done < <(git ls-files -z -- backend/src frontend/src CLAUDE.md README.md docs ':!docs/superpowers')

# perl: 표시 블록 검사(check) / 블록 수(count) / 블록을 뺀 내용 출력(strip) / 파일에서 블록 삭제(apply)
MARKER_PERL='
  my $mode = shift @ARGV;
  for my $file (@ARGV) {
    open(my $in, "<", $file) or die "$file: $!\n";
    my @lines = <$in>;
    close($in);
    my ($open, $blocks, @kept, @errors) = (0, 0);
    my $line_comment = $file =~ /\.tsx?$/;
    for my $i (0 .. $#lines) {
      my $line = $lines[$i];
      my $no = $i + 1;
      if ($line =~ />>> sample/) {
        push @errors, "$file:$no: 앞 블록이 닫히지 않았는데 >>> sample 이 다시 나옵니다" if $open;
        $open = $no;
        $blocks++;
        next;
      }
      if ($line =~ /<<< sample/) {
        push @errors, "$file:$no: >>> sample 없이 <<< sample 이 나옵니다" unless $open;
        $open = 0;
        next;
      }
      next if $open;
      if ($line_comment && $line =~ m{//\s*\@sample\s*$}) {
        $blocks++;
        next;
      }
      push @kept, $line;
    }
    push @errors, "$file:$open: >>> sample 블록이 닫히지 않았습니다 (<<< sample 없음)" if $open;
    if ($mode eq "check") {
      print "$_\n" for @errors;
    } elsif ($mode eq "count") {
      print "$blocks\n";
    } elsif ($mode eq "strip") {
      print @kept;
    } elsif ($mode eq "apply") {
      open(my $out, ">", $file) or die "$file: $!\n";
      print $out @kept;
      close($out);
    }
  }
'
marker_perl() {
  perl -e "$MARKER_PERL" "$@"
}

MARKER_ERRORS=""
while IFS= read -r file; do
  [[ -n "$file" ]] || continue
  MARKER_ERRORS="$MARKER_ERRORS$(marker_perl check "$file")"
  [[ -n "$MARKER_ERRORS" && "$MARKER_ERRORS" != *"$NL" ]] && MARKER_ERRORS="$MARKER_ERRORS$NL"
done <<< "$MARKER_FILES"
if [[ -n "$MARKER_ERRORS" ]]; then
  printf '✖ 샘플 표시의 짝이 맞지 않습니다. 아무 파일도 바꾸지 않았습니다:\n%s' "$MARKER_ERRORS" >&2
  exit 1
fi

# 샘플 밖 코드가 notice 테이블을 쓰는지 (표시 블록을 뺀 내용 기준, 초기 스키마 V1 제외)
NOTICE_USERS=""
while IFS= read -r -d '' file; do
  in_sample_dir "$file" && continue
  case "$file" in
    "$MIGRATION_DIR"/V1__*|*/db/mysql/migration/V1__*|*/db/oracle/migration/V1__*) continue ;;
    # 대소문자 무시 단어 'notice' (엔티티 매핑, 네이티브 SQL 문자열, 주석까지). 잘못 걸리면 DROP 을 건너뛸 뿐이다
    *.java | *.sql | *.xml) ;;
    *) continue ;;
  esac
  [[ -f "$file" ]] || continue
  # grep -q 는 첫 일치에서 읽기를 멈춰 perl 이 SIGPIPE 로 끝나고, pipefail 이면 일치를 '없음' 으로 본다
  if marker_perl strip "$file" | grep -iw notice >/dev/null; then
    NOTICE_USERS="$NOTICE_USERS  $file$NL"
  fi
done < <(git ls-files -z -- backend/src/main)

MAX_V=0
for f in "$MIGRATION_DIR"/V*__*.sql backend/src/main/resources/db/mysql/migration/V*__*.sql backend/src/main/resources/db/oracle/migration/V*__*.sql; do
  [[ -e "$f" ]] || continue
  # 주 버전: V4__, V010__, V2026_12_03__, V2026.1__ → 4, 10, 2026, 2026 (10진수로 비교)
  n="$(basename "$f" | sed -n 's/^V\([0-9][0-9]*\)\([._][0-9][0-9]*\)*__.*/\1/p')"
  [[ -n "$n" ]] && n=$((10#$n)) && [[ $n -gt $MAX_V ]] && MAX_V=$n
done
DROP_FILE="$MIGRATION_DIR/V$((MAX_V + 1))__drop_sample_tables.sql"

print_plan() {
  echo "지울 폴더:"
  printf '%s' "$SAMPLE_DIRS" | sed 's/^/  /'
  echo "샘플 표시를 지울 파일 (표시 블록 수):"
  local file
  while IFS= read -r file; do
    [[ -n "$file" ]] && echo "  $file ($(marker_perl count "$file"))"
  done <<< "$MARKER_FILES"
  if [[ -z "$NOTICE_USERS" ]]; then
    echo "새 마이그레이션: $DROP_FILE (DROP TABLE IF EXISTS notice;)"
  else
    echo "notice 테이블 DROP 마이그레이션은 만들지 않습니다 - 샘플 밖에서 notice 테이블을 사용합니다:"
    printf '%s' "$NOTICE_USERS"
  fi
}

if [[ $DRY_RUN -eq 1 ]]; then
  echo "[DRY-RUN] 아무 파일도 바꾸지 않습니다"
  print_plan
  exit 0
fi

# ---------- 삭제 ----------

REPORTED=0
on_exit() {
  local status=$?
  if [[ $status -ne 0 ]]; then
    {
      [[ $REPORTED -eq 1 ]] || echo "✖ 샘플 삭제가 중간에 실패했습니다. 일부 파일만 바뀌었을 수 있습니다."
      printf '되돌리기: git -C %q checkout -- . && git -C %q clean -fd\n' "$ROOT" "$ROOT"
    } >&2
  fi
}
trap on_exit EXIT
set -e

print_plan
while IFS= read -r dir; do
  [[ -n "$dir" ]] && rm -rf "$dir"
done <<< "$SAMPLE_DIRS"
while IFS= read -r file; do
  [[ -n "$file" ]] && marker_perl apply "$file"
done <<< "$MARKER_FILES"
if [[ -z "$NOTICE_USERS" ]]; then
  printf '%s\n' "-- 샘플(공지) 테이블 삭제 - make remove-samples 가 만든 파일" "DROP TABLE IF EXISTS notice;" > "$DROP_FILE"
  cp "$DROP_FILE" "backend/src/main/resources/db/mysql/migration/$(basename "$DROP_FILE")"
  cp "$DROP_FILE" "backend/src/main/resources/db/oracle/migration/$(basename "$DROP_FILE")"
fi
set +e

# ---------- 실행 후 검사: 샘플 참조가 남았으면 실패 ----------

LEFT="$(
  grep -rnE '\.sample\.|features/sample|mapper/sample' backend/src frontend/src 2>/dev/null
  grep -rnE '>>> sample|<<< sample' --include='*.yml' --include='*.yaml' --include='*.sql' --include='*.ts' \
    --include='*.tsx' --include='*.properties' --include='*.xml' backend/src frontend/src 2>/dev/null
  grep -rnE '//[[:space:]]*@sample[[:space:]]*$' --include='*.ts' --include='*.tsx' frontend/src 2>/dev/null
  find CLAUDE.md README.md docs -name '*.md' -not -path 'docs/superpowers/*' -print0 2>/dev/null |
    xargs -0 grep -nE 'sample/notice|sample/assistant|features/sample|remove-samples|>>> sample|<<< sample' 2>/dev/null
)"
if [[ -n "$LEFT" ]]; then
  {
    echo "✖ 샘플을 지웠지만 아직 샘플을 가리키는 곳이 있습니다 (빌드가 깨질 수 있음):"
    printf '%s\n' "$LEFT" | sed 's/^/  /'
    echo "  위 코드를 샘플에 의존하지 않게 고친 뒤 다시 실행하세요."
  } >&2
  REPORTED=1
  exit 1
fi

echo
echo "✔ 샘플 삭제 완료. 다음 단계:"
echo "  1) git status / git diff 로 변경 확인"
echo "  2) cd backend && ./gradlew build"
echo "  3) cd frontend && npm run typecheck && npm run lint && npm test && npm run build"
if [[ -z "$NOTICE_USERS" ]]; then
  echo "  4) $DROP_FILE 은 다음 기동 때 적용되어 notice 테이블을 지운다 (로컬·운영 DB 모두)"
else
  echo "  4) notice 테이블은 남겨 두었다 (위 파일이 사용). 필요 없으면 새 V 파일로 직접 지운다"
fi
echo "  5) 확인 후 커밋"
