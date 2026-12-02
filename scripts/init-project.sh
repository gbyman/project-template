#!/usr/bin/env bash
# =========================================================
# 템플릿 → 고객사 프로젝트 초기화
#
#   ./scripts/init-project.sh <group> <project> [title]
#   예) ./scripts/init-project.sh com.acme portal "ACME 고객 포털"
#
# 변경 내용
#   - Java 패키지  com.fde.template → <group>.<project>   (디렉터리 이동 포함)
#   - 메인 클래스  FdeTemplateApplication → <Project>Application
#   - Gradle group / rootProject.name, spring.application.name, JWT issuer
#   - 프론트 package.json name, 화면 타이틀
#   - docker compose project name
# 실행 후 git diff 로 확인하고, 샘플 도메인(sample/notice)은 필요 없으면 삭제.
# macOS / Linux 모두 동작 (sed -i 차이를 피하려고 perl 사용)
# =========================================================
set -euo pipefail

GROUP="${1:-}"
PROJECT="${2:-}"
TITLE="${3:-}"

if [[ -z "$GROUP" || -z "$PROJECT" ]]; then
  echo "usage: $0 <group: com.acme> <project: portal> [title]" >&2
  exit 1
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

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

OLD_PKG="com.fde.template"
NEW_PKG="${GROUP}.${PROJECT}"
OLD_DIR="com/fde/template"
NEW_DIR="${NEW_PKG//.//}"
PASCAL="$(echo "${PROJECT:0:1}" | tr '[:lower:]' '[:upper:]')${PROJECT:1}"
TITLE="${TITLE:-$PASCAL}"

echo "▶ package : $OLD_PKG → $NEW_PKG"
echo "▶ app     : FdeTemplateApplication → ${PASCAL}Application"
echo "▶ title   : $TITLE"

# 1) Java 소스 디렉터리 이동 (main / test)
for base in backend/src/main/java backend/src/test/java; do
  if [[ -d "$base/$OLD_DIR" ]]; then
    mkdir -p "$base/$NEW_DIR"
    # 하위 내용을 새 위치로 이동
    (cd "$base/$OLD_DIR" && tar cf - .) | (cd "$base/$NEW_DIR" && tar xf -)
    rm -rf "${base:?}/$OLD_DIR"
    # 비어버린 상위 디렉터리 정리 (com/fde)
    find "$base" -type d -empty -delete
  fi
done

# 2) 텍스트 치환 (macOS 기본 bash 3.2 호환을 위해 mapfile 대신 while-read)
grep -rIl --exclude-dir={node_modules,dist,build,.gradle,.git} \
  -e "$OLD_PKG" -e "$OLD_DIR" -e "FdeTemplateApplication" -e "fde-template" -e "FDE Template" . 2>/dev/null |
while IFS= read -r f; do
  [[ "$f" == "./scripts/init-project.sh" ]] && continue
  OLD_PKG="$OLD_PKG" NEW_PKG="$NEW_PKG" OLD_DIR="$OLD_DIR" NEW_DIR="$NEW_DIR" PASCAL="$PASCAL" PROJECT="$PROJECT" TITLE="$TITLE" GROUP="$GROUP" \
  perl -pi -e '
    s/\Q$ENV{OLD_PKG}\E/$ENV{NEW_PKG}/g;
    s/\Q$ENV{OLD_DIR}\E/$ENV{NEW_DIR}/g;
    s/FdeTemplateApplication/$ENV{PASCAL}Application/g;
    s/FDE Template/$ENV{TITLE}/g;
    s/fde-template/$ENV{PROJECT}/g;
  ' "$f"
done

# 3) 메인 클래스 파일명 변경
MAIN_OLD="backend/src/main/java/$NEW_DIR/FdeTemplateApplication.java"
[[ -f "$MAIN_OLD" ]] && mv "$MAIN_OLD" "backend/src/main/java/$NEW_DIR/${PASCAL}Application.java"

# 4) Gradle group (com.fde → <group>)
GROUP="$GROUP" perl -pi -e 's/^group = "com\.fde"/group = "$ENV{GROUP}"/' backend/build.gradle.kts

# 5) MyBatis XML 의 resultMap type / namespace 는 2) 에서 함께 치환됨
echo "✔ 완료. 다음 단계:"
echo "  1) git diff 로 변경 확인"
echo "  2) cd backend && ./gradlew build -PexcludeIntegration"
echo "  3) 샘플 도메인 삭제 시: backend/.../sample, frontend/src/features/notice, db/migration 의 notice 테이블"
echo "  4) docs/FDE-CHECKLIST.md 로 투입 첫 주 체크"
