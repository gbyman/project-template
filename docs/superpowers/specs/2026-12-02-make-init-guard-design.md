# make init 방어 로직 - 설계 (short)

근거: `template-docs/project-template-review.md` P0 · 초기화 스크립트

## 의도

`make init`(= `scripts/init-project.sh`)이 잘못된 입력이나 재실행으로 소스를 지우거나,
아무것도 바꾸지 못했는데 성공으로 끝나는 일을 막는다. 템플릿으로 새 프로젝트를 시작하는 첫 명령이라
실패는 "아무것도 바뀌지 않은 채 이유를 알려주는" 실패여야 한다.

현재 문제 (코드로 확인):
- 원본과 대상 패키지가 같거나 겹치면, 새 경로로 복사한 뒤 원래 경로를 `rm -rf` → 소스 삭제, 그래도 "완료"
- 초기화된 복사본에서 재실행하면 옮길 디렉터리·바꿀 문자열이 없어 아무것도 안 하고 "완료"
- 무엇이 바뀌는지 미리 볼 방법이 없음

## 목표 / 비목표

- 목표: 위험한 입력·상태에서는 파일을 바꾸기 전에 실패(exit 1)한다. 실행 결과가 정직하다(옛 이름이 남으면 실패).
  `--dry-run` 으로 변경 예정 내용을 본다. 이 동작을 CI 에서 검증한다.
- 비목표: `demo`/`minimal` 샘플 선택, `make up` 준비 상태 대기, 초기화한 복사본의 빌드·전체 기동 CI (리뷰 문서의 별도 항목)
- 안티 목표: 정상 경로(`make init GROUP=com.acme PROJECT=portal TITLE=...`)의 결과가 지금과 달라지는 것

## 접근 (결정됨)

치환 대상 범위:
1. **git 이 관리하는 파일로 제한 (선택)** - `git ls-files` 중 옛 이름이 들어 있는 파일만 바꾼다.
   `.env`·빌드 결과·로그·node_modules 는 자동 제외, 새 파일도 관리 없이 포함. git 저장소가 아니면 거부.
2. 명시적인 파일 목록 - 범위가 가장 분명하지만 파일이 늘 때마다 목록을 고쳐야 하고 빠뜨리면 옛 이름이 남는다.

선택 이유: 템플릿은 GitHub 저장소로 받아 쓰고, 목록 관리 누락이 "옛 이름 잔존"이라는 같은 종류의 실패를 다시 만든다.

## 동작

사용법: `./scripts/init-project.sh [--dry-run] <group> <project> [title]`, `make init ... DRY_RUN=1`

사전 검사 (모두 파일 변경 전, 실패 시 이유 출력 후 exit 1):
1. 입력 형식 (기존 검사 유지)
2. 저장소 루트가 git 저장소
3. 아직 초기화되지 않음: `backend/src/main/java/com/project/template/ProjectTemplateApplication.java` 존재
4. 새 패키지가 원본과 같거나 겹치지 않음: `com.project.template` 와 같음 / 그 하위(`com.project.template.x`) / 그 상위(`com.project`, `com`) 모두 거부
5. 새 패키지 디렉터리가 main/test 에 이미 있지 않음
6. 작업 트리가 깨끗함(`git status --porcelain` 비어 있음) - 결과를 `git diff` 로 확인하고 되돌릴 수 있게. `--dry-run` 은 예외

`--dry-run`: 패키지·메인 클래스·타이틀 매핑, 옮길 디렉터리, 내용이 바뀔 파일 목록(개수 포함), 이름이 바뀔 파일을 출력하고 아무것도 바꾸지 않는다.

실행 후 검사: 추적 파일에 옛 이름(`com.project.template`, `com/project/template`, `ProjectTemplateApplication`, `project-template`, `Project Template`)이
남았거나 새 메인 클래스가 없으면 남은 위치를 출력하고 exit 1. 통과하면 "완료".

안내 문구: 샘플 삭제 대상에 `sample/assistant`, `features/assistant` 도 포함.

## 검증

- `scripts/test-init-project.sh` (CI `nginx/test-nginx.sh` 와 같은 방식): 추적 파일을 임시 폴더로 복사해 새 git 저장소를 만든 뒤
  dry-run 무변경 / 같은·하위·상위 패키지 거부(무변경) / 작업 트리 변경 시 거부 / git 저장소 아님 거부 /
  정상 초기화 성공(옛 이름 없음, 메인 클래스·디렉터리 이동) / 초기화 후 재실행 거부 를 확인
- CI 에 위 스크립트를 실행하는 단계 추가

## 빌더 재량

출력 문구, 테스트 스크립트 내부 구조, CI 에서 별도 job 으로 둘지 기존 job 에 붙일지.
