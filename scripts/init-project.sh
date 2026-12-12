#!/usr/bin/env bash
# =========================================================
# 템플릿 → 고객사 프로젝트 초기화
#
#   ./scripts/init-project.sh [--dry-run] <group> <project> [title]
#   예) ./scripts/init-project.sh --dry-run com.acme portal "ACME 고객 포털"   # 바뀔 내용만 보기
#       ./scripts/init-project.sh com.acme portal "ACME 고객 포털"
#
# 변경 내용
#   - Java 패키지  com.project.template → <group>.<project>   (디렉터리 이동 포함)
#   - 메인 클래스  ProjectTemplateApplication → <Project>Application
#   - Gradle group / rootProject.name, spring.application.name, JWT issuer
#   - 프론트 package.json name, 화면 타이틀
#   - docker compose project name
# 안전장치 (파일을 바꾸기 전에 확인, 실패 시 아무것도 바꾸지 않음)
#   - git 저장소 + 커밋하지 않은 변경 없음 (결과를 git diff 로 확인하고 되돌릴 수 있게)
#   - 한 번만 실행 (이미 초기화됐으면 거부), 원본과 같거나 겹치는 패키지 거부
#   - 바꾸는 파일은 git 이 관리하는 파일만 (.env·빌드 결과·로그·node_modules 는 건드리지 않음)
#   - 실행 후 옛 이름이 남아 있으면 실패로 종료
# 테스트: scripts/test-init-project.sh
# macOS / Linux 모두 동작 (sed -i 차이를 피하려고 perl 사용, macOS 기본 bash 3.2 호환)
# =========================================================
set -euo pipefail

usage() {
  echo "usage: $0 [--dry-run] <group: com.acme> <project: portal> [title]" >&2
  exit 1
}

# --dry-run 은 위치와 상관없이 인식한다 (뒤에 붙였다고 실제 초기화가 돌면 안 된다). 그 밖의 옵션·남는 인자는 거부
DRY_RUN=0
GROUP=""
PROJECT=""
TITLE=""
ARG_COUNT=0
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1; continue ;;
    -*) echo "알 수 없는 옵션: $arg" >&2; usage ;;
  esac
  ARG_COUNT=$((ARG_COUNT + 1))
  case $ARG_COUNT in
    1) GROUP="$arg" ;;
    2) PROJECT="$arg" ;;
    3) TITLE="$arg" ;;
    *) echo "인자가 너무 많습니다: $arg" >&2; usage ;;
  esac
done

if [[ -z "$GROUP" || -z "$PROJECT" ]]; then
  usage
fi
if [[ ! "$GROUP" =~ ^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)*$ ]]; then
  echo "group 은 소문자 Java 패키지 형식이어야 합니다 (예: com.acme)" >&2
  exit 1
fi
if [[ ! "$PROJECT" =~ ^[a-z][a-z0-9]*$ ]]; then
  echo "project 는 소문자/숫자만 사용합니다 (예: portal)" >&2
  exit 1
fi
command -v perl >/dev/null || { echo "perl 이 필요합니다" >&2; exit 1; }
command -v git >/dev/null || { echo "git 이 필요합니다" >&2; exit 1; }

# 실패: 이유를 출력하고 아무것도 바꾸지 않은 채 종료 (인자마다 한 줄)
die() {
  printf '✖ %s\n' "$@" >&2
  exit 1
}

# 실제 경로(-P): macOS 임시 폴더처럼 심볼릭 링크 경로면 git 이 돌려주는 경로와 달라진다
ROOT="$(cd "$(dirname "$0")/.." && pwd -P)"
cd "$ROOT"

OLD_PKG="com.project.template"
NEW_PKG="${GROUP}.${PROJECT}"
OLD_DIR="com/project/template"
NEW_DIR="${NEW_PKG//.//}"
PASCAL="$(echo "${PROJECT:0:1}" | tr '[:lower:]' '[:upper:]')${PROJECT:1}"
TITLE="${TITLE:-$PASCAL}"
JAVA_BASES="backend/src/main/java backend/src/test/java"

# ---------- 사전 검사: 파일을 하나라도 바꾸기 전에 모두 확인 ----------

# Java 예약어와 boolean/null 리터럴은 패키지의 어느 구간에도 쓸 수 없다.
IFS=. read -r -a package_parts <<< "$NEW_PKG"
for part in "${package_parts[@]}"; do
  case "$part" in
    abstract|assert|boolean|break|byte|case|catch|char|class|const|continue|default|do|double|else|enum|extends|\
    final|finally|float|for|goto|if|implements|import|instanceof|int|interface|long|native|new|package|private|\
    protected|public|return|short|static|strictfp|super|switch|synchronized|this|throw|throws|transient|try|\
    void|volatile|while|true|false|null)
      die "Java 패키지 이름으로 사용할 수 없는 단어입니다: $part" ;;
  esac
done
if [[ "$TITLE" == *$'\n'* || "$TITLE" == *$'\r'* ]]; then
  die "화면 제목은 한 줄로 입력하세요."
fi

# 결과를 git diff 로 확인하고 되돌릴 수 있어야 한다
TOPLEVEL="$(git rev-parse --show-toplevel 2>/dev/null || true)"
if [[ -z "$TOPLEVEL" || "$(cd "$TOPLEVEL" && pwd -P)" != "$ROOT" ]]; then
  die "git 저장소가 아닙니다 ($ROOT)." \
      "템플릿을 git clone 으로 받거나, git init 후 전체를 커밋하고 실행하세요."
fi

# 재실행 방지: 초기화하면 원본 메인 클래스가 사라진다
if [[ ! -f "backend/src/main/java/$OLD_DIR/ProjectTemplateApplication.java" ]]; then
  die "이미 초기화된 프로젝트입니다 (backend/src/main/java/$OLD_DIR/ProjectTemplateApplication.java 없음)." \
      "다시 초기화하려면 템플릿을 새로 받으세요."
fi

# 같거나 하위/상위 패키지면 이동 중 원본을 지우면서 소스가 사라진다 (점 경계로 비교: com.project.templatex 는 허용)
if [[ "$NEW_PKG" == "$OLD_PKG" || "$NEW_PKG" == "$OLD_PKG".* || "$OLD_PKG" == "$NEW_PKG".* ]]; then
  die "새 패키지($NEW_PKG)가 원본 패키지($OLD_PKG)와 같거나 겹칩니다. 다른 group/project 를 입력하세요."
fi

for base in $JAVA_BASES; do
  if [[ -e "$base/$NEW_DIR" ]]; then
    die "새 패키지 디렉터리가 이미 있습니다: $base/$NEW_DIR"
  fi
done

# 미리보기는 아무것도 바꾸지 않으므로 작업 중인 트리에서도 허용
# --untracked-files=normal: status.showUntrackedFiles=no 설정이어도 새 파일을 잡는다 (되돌리기의 git clean 이 지우지 않도록)
if [[ $DRY_RUN -eq 0 && -n "$(git status --porcelain --untracked-files=normal)" ]]; then
  die "커밋하지 않은 변경이 있습니다. 결과를 git diff 로 확인하고 되돌릴 수 있도록 먼저 커밋하거나 정리하세요." \
      "$(git status --short --untracked-files=normal | head -10)"
fi

# 옛 이름 (치환 대상이자 실행 후 검사 대상)
OLD_NAMES=(-e "$OLD_PKG" -e "$OLD_DIR" -e "ProjectTemplateApplication" -e "project-template" -e "Project Template")
# 옛 이름을 의도적으로 담고 있는 파일
SKIP_FILES=(':!scripts/init-project.sh' ':!scripts/test-init-project.sh')

# 옛 이름이 들어 있는 텍스트 파일 (NUL 구분). git 이 관리하는 파일 + 디렉터리 이동으로 생긴 아직 추적 전 파일
files_with_old_names() {
  git grep -z -l -I --untracked -F "${OLD_NAMES[@]}" -- . "${SKIP_FILES[@]}" || true
}

[[ $DRY_RUN -eq 1 ]] && echo "[dry-run] 바뀔 내용만 보여줍니다. 파일은 바꾸지 않습니다."
echo "▶ package : $OLD_PKG → $NEW_PKG"
echo "▶ app     : ProjectTemplateApplication → ${PASCAL}Application"
echo "▶ title   : $TITLE"

if [[ $DRY_RUN -eq 1 ]]; then
  echo "이동할 디렉터리:"
  for base in $JAVA_BASES; do
    if [[ -d "$base/$OLD_DIR" ]]; then
      echo "  $base/$OLD_DIR → $base/$NEW_DIR"
    fi
  done
  echo "이름이 바뀔 파일:"
  echo "  backend/src/main/java/$OLD_DIR/ProjectTemplateApplication.java → backend/src/main/java/$NEW_DIR/${PASCAL}Application.java"
  echo "Gradle group: com.project → $GROUP (backend/build.gradle.kts)"
  CHANGED=""
  COUNT=0
  while IFS= read -r -d '' f; do
    CHANGED="$CHANGED  $f"$'\n'
    COUNT=$((COUNT + 1))
  done < <(files_with_old_names)
  echo "변경할 파일 (${COUNT}개):"
  printf '%s' "$CHANGED"
  echo "아무것도 바꾸지 않았습니다. 실제로 초기화하려면 --dry-run 없이 다시 실행하세요."
  exit 0
fi

# 여기부터 파일을 바꾼다. 어디서 실패하든(디스크, 권한, 남은 옛 이름) 되돌리는 명령을 출력한다.
# 저장소 경로를 넣어 어느 디렉터리에서 실행해도 이 저장소만 되돌린다
REPORTED=0
on_exit() {
  local status=$?
  if [[ $status -ne 0 ]]; then
    {
      [[ $REPORTED -eq 1 ]] || echo "✖ 초기화가 중간에 실패했습니다. 일부 파일만 바뀌었을 수 있습니다."
      printf '되돌리기: git -C %q checkout -- . && git -C %q clean -fd\n' "$ROOT" "$ROOT"
    } >&2
  fi
}
trap on_exit EXIT

# 1) Java 소스 디렉터리 이동 (main / test)
for base in $JAVA_BASES; do
  if [[ -d "$base/$OLD_DIR" ]]; then
    mkdir -p "$base/$NEW_DIR"
    # 하위 내용을 새 위치로 이동
    (cd "$base/$OLD_DIR" && tar cf - .) | (cd "$base/$NEW_DIR" && tar xf -)
    rm -rf "${base:?}/$OLD_DIR"
    # 비어버린 상위 디렉터리 정리 (com/project)
    find "$base" -type d -empty -delete
  fi
done

# 2) 텍스트 치환 - git 이 관리하는 파일만 (macOS 기본 bash 3.2 호환을 위해 mapfile 대신 while-read)
files_with_old_names |
while IFS= read -r -d '' f; do
  OLD_PKG="$OLD_PKG" NEW_PKG="$NEW_PKG" OLD_DIR="$OLD_DIR" NEW_DIR="$NEW_DIR" PASCAL="$PASCAL" PROJECT="$PROJECT" TITLE="$TITLE" GROUP="$GROUP" \
  perl -pi -e '
    s/\Q$ENV{OLD_PKG}\E/$ENV{NEW_PKG}/g;
    s/\Q$ENV{OLD_DIR}\E/$ENV{NEW_DIR}/g;
    s/ProjectTemplateApplication/$ENV{PASCAL}Application/g;
    s/project-template/$ENV{PROJECT}/g;
    if (index($_, "Project Template") >= 0) {
      my $title = $ENV{TITLE};
      if ($ARGV =~ /\.(?:js|ts)$/) {
        $title =~ s/([\\\x27])/\\$1/g;   # 작은따옴표 문자열
      } elsif ($ARGV =~ /\.java$/) {
        $title =~ s/([\\"])/\\$1/g;
      } elsif ($ARGV =~ /\.html$/) {
        $title =~ s/&/&amp;/g;
        $title =~ s/</&lt;/g;
        $title =~ s/>/&gt;/g;
      } elsif ($ARGV eq "frontend/nginx/40-generate-env-js.sh") {
        $title =~ s/\x27/\x27\\\x27\x27/g;   # 셸 작은따옴표를 닫고 리터럴 따옴표를 넣은 뒤 다시 연다
      }
      s/Project Template/$title/g;
    }
  ' -- "$f"
done

# 3) 메인 클래스 파일명 변경
MAIN_OLD="backend/src/main/java/$NEW_DIR/ProjectTemplateApplication.java"
[[ -f "$MAIN_OLD" ]] && mv "$MAIN_OLD" "backend/src/main/java/$NEW_DIR/${PASCAL}Application.java"

# 4) Gradle group (com.project → <group>)
GROUP="$GROUP" perl -pi -e 's/^group = "com\.project"/group = "$ENV{GROUP}"/' backend/build.gradle.kts

# 5) MyBatis XML 의 resultMap type / namespace 는 2) 에서 함께 치환됨

# 6) 실행 후 검사: 옛 이름이 남았으면 성공으로 끝내지 않는다
#    -w 단어 경계: com.project.templatex 로 초기화한 결과를 옛 이름으로 오인하지 않도록. -I 없이: 바이너리도 검사
LEFT="$(git grep -l --untracked -F -w "${OLD_NAMES[@]}" -- . "${SKIP_FILES[@]}" || true)"
MAIN_NEW="backend/src/main/java/$NEW_DIR/${PASCAL}Application.java"
if [[ -n "$LEFT" || ! -f "$MAIN_NEW" ]]; then
  {
    echo "✖ 초기화가 끝나지 않았습니다."
    if [[ -n "$LEFT" ]]; then
      echo "옛 이름이 남아 있습니다 (직접 수정 필요):"
      printf '%s\n' "$LEFT" | sed 's/^/  /'
    fi
    if [[ ! -f "$MAIN_NEW" ]]; then
      echo "메인 클래스가 없습니다: $MAIN_NEW"
    fi
  } >&2
  REPORTED=1
  exit 1
fi

echo "✔ 완료. 다음 단계:"
echo "  1) git diff 로 변경 확인"
echo "  2) cd backend && ./gradlew build -PexcludeIntegration"
echo "  3) 첫 도메인을 만든 뒤 샘플 삭제: make remove-samples (미리보기 DRY_RUN=1)"
echo "  4) docs/FDE-CHECKLIST.md 로 투입 첫 주 체크"
