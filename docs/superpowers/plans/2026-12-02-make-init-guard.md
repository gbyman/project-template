# make init 방어 로직 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `scripts/init-project.sh` 가 위험한 입력·상태에서는 아무것도 바꾸지 않고 실패하고, 실행 결과를 정직하게 보고하며, `--dry-run` 으로 미리 볼 수 있게 한다.

**Architecture:** 스크립트 앞부분에 사전 검사(모두 파일 변경 전)를 두고, 치환 대상은 `git grep` 으로 git 이 관리하는 파일(이동 후 아직 추적 전인 파일 포함)로 제한한다. 실행 후 옛 이름이 남았는지 다시 검사한다. 검증은 `scripts/test-init-project.sh` 가 임시 git 저장소 사본에서 실행하고, CI job 으로 돌린다.

**Tech Stack:** bash (macOS 기본 bash 3.2 호환), git, perl, GitHub Actions

**Spec:** `docs/superpowers/specs/2026-12-02-make-init-guard-design.md`

## Global Constraints

- 정상 경로 `make init GROUP=com.acme PROJECT=portal TITLE="ACME 포털"` 의 결과(패키지 이동, 메인 클래스 `PortalApplication`, Gradle group `com.acme`, rootProject/compose 이름 `portal`, 화면 타이틀)는 지금과 같아야 한다.
- 모든 사전 검사는 파일을 하나라도 바꾸기 전에 실행하고, 실패 시 이유를 stderr 에 출력하고 `exit 1`.
- 옛 이름 패턴 5개: `com.project.template`, `com/project/template`, `ProjectTemplateApplication`, `project-template`, `Project Template`.
- 치환·잔존 검사에서 제외: `scripts/init-project.sh`, `scripts/test-init-project.sh` (옛 이름을 의도적으로 담고 있음).
- macOS 기본 `/bin/bash` 3.2 에서 동작: `mapfile`, `${var,,}`, 연관 배열 금지 (기존 스크립트 주석과 같은 이유).
- 커밋은 사용자가 요청할 때만 한다 (아래 Commit 단계는 사용자가 커밋을 요청했을 때 수행).

## Review Focus

- `GROUP=com.project PROJECT=templatex` 처럼 원본 패키지와 **문자열 접두사만 같은** 경우는 겹침이 아니므로 허용해야 한다 (점 경계 비교) → Task 1 테스트 `prefix-only package is allowed`
- 저장소 경로에 **공백**이 있을 때(`~/My Projects/...`) 모든 검사·치환이 동작해야 한다 → Task 1 하네스가 공백 포함 경로에 사본을 만든다
- 저장소 루트가 아닌 **다른 디렉터리에서** 스크립트를 실행해도 같은 결과 → Task 1 하네스가 사본 밖 cwd 에서 절대 경로로 실행한다
- 실행 도중 실패(디스크, 권한)로 일부만 바뀐 상태 → 실행 후 검사 실패 메시지에 되돌리는 명령(`git checkout -- . && git clean -fd`)을 출력한다 (Task 2 테스트에서 메시지 확인)
- macOS 기본 bash 3.2 → Task 3 에서 `/bin/bash scripts/test-init-project.sh` 로 한 번 더 실행

---

### Task 1: 테스트 하네스 + 사전 검사

**Files:**
- Create: `scripts/test-init-project.sh`
- Modify: `scripts/init-project.sh` (입력 검사 직후, "1) Java 소스 디렉터리 이동" 앞에 사전 검사 추가)

**Interfaces:**
- Produces (test-init-project.sh 내부 함수, Task 2 가 사용):
  - `new_sandbox` → 공백이 포함된 임시 경로(`$TMP_ROOT/repo copy N`)에 현재 작업 트리의 `git ls-files -co --exclude-standard` 파일(삭제된 파일 제외)을 복사하고 `git init` + 전체 커밋한 경로를 `SANDBOX` 변수에 둔다. 커밋은 `git -c user.name=test -c user.email=test@example.com` 사용
  - `run_init <args...>` → `$TMP_ROOT`(사본 밖) 를 cwd 로 `"$SANDBOX/scripts/init-project.sh" <args...>` 실행, 출력 전체를 `OUT`, 종료 코드를 `STATUS` 에 둔다
  - `expect_fail_unchanged <name> <message-substring> <args...>` → `STATUS≠0`, `OUT` 에 문구 포함, 사본의 `git status --porcelain` 이 실행 전과 같음
  - `pass <name>` / `fail <name> <detail>` → 결과 출력, 실패 수 집계. 스크립트 끝에서 실패가 있으면 `exit 1`
- Produces (init-project.sh 오류 문구, 테스트가 그대로 검사):
  - git 아님: `git 저장소가 아닙니다`
  - 초기화됨: `이미 초기화된 프로젝트입니다`
  - 겹침: `원본 패키지(com.project.template)와 같거나 겹칩니다`
  - 대상 존재: `새 패키지 디렉터리가 이미 있습니다`
  - 미커밋 변경: `커밋하지 않은 변경이 있습니다`

- [ ] **Step 1: 하네스와 실패해야 하는 테스트 작성** (`scripts/test-init-project.sh`, 실행 권한)

각 케이스는 새 사본에서 실행한다:

| 테스트 이름 | 준비 | 실행 인자 | 기대 |
| --- | --- | --- | --- |
| `same package is rejected` | - | `com.project template` | fail, 겹침 문구, 무변경 |
| `sub package is rejected` | - | `com.project.template x` | fail, 겹침 문구, 무변경 |
| `parent package is rejected` | - | `com project` | fail, 겹침 문구, 무변경 |
| `existing target dir is rejected` | `backend/src/main/java/com/acme/portal/Keep.java` 추가 후 커밋 | `com.acme portal` | fail, 대상 존재 문구, 무변경, `Keep.java` 남아 있음 |
| `dirty tree is rejected` | `README.md` 에 한 줄 추가(커밋 안 함) | `com.acme portal` | fail, 미커밋 문구, README 변경 외 무변경 |
| `non-git copy is rejected` | 사본의 `.git` 삭제 | `com.acme portal` | fail, git 아님 문구, `backend/src/main/java/com/project/template` 남아 있음 |
| `prefix-only package is allowed` | - | `com.project templatex` | exit 0, `backend/src/main/java/com/project/templatex/TemplatexApplication.java` 존재 |
| `init then rerun is rejected` | `com.acme portal "ACME 포털"` 성공 후 커밋 | `com.other app` | fail, 초기화됨 문구, 무변경 |

`dirty tree` 의 "무변경"은 실행 전 `git status --porcelain` 과 같음으로 판단한다.

- [ ] **Step 2: 테스트 실행 → 실패 확인**

Run: `./scripts/test-init-project.sh`
Expected: 거부 케이스 6개 FAIL (현재 스크립트는 같은/하위 패키지에서 소스를 지우고 exit 0, 재실행도 exit 0), `prefix-only` 와 `init then rerun` 의 첫 실행은 PASS 가능. 마지막 줄 실패 수 > 0, exit 1.

- [ ] **Step 3: 사전 검사 구현** (`scripts/init-project.sh`)

순서: 입력 형식(기존) → git 저장소(`git -C "$ROOT" rev-parse --show-toplevel` 이 `$ROOT` 와 같음. `ROOT` 는 `pwd -P` 로 구한 실제 경로 - macOS 임시 폴더는 `/var` → `/private/var` 심볼릭 링크라 논리 경로로 비교하면 거짓 거부) → 초기화 여부(`backend/src/main/java/com/project/template/ProjectTemplateApplication.java` 존재) → 겹침 → 대상 디렉터리(main/test 의 `$NEW_DIR`) 없음 → 미커밋 변경(`git status --porcelain` 비어 있음).
겹침 판정은 점 경계로: `NEW_PKG == OLD_PKG` 또는 `NEW_PKG` 가 `OLD_PKG.` 로 시작 또는 `OLD_PKG` 가 `NEW_PKG.` 로 시작.
초기화됨 문구 뒤에는 "다시 초기화하려면 템플릿을 새로 받으세요" 한 줄을 덧붙인다.

- [ ] **Step 4: 테스트 실행 → 통과 확인**

Run: `./scripts/test-init-project.sh`
Expected: 8개 PASS, exit 0

- [ ] **Step 5: Commit**

```bash
git add scripts/init-project.sh scripts/test-init-project.sh
git commit -m "Guard make init against overlapping packages, re-runs and dirty trees"
```

### Task 2: git 범위 치환, `--dry-run`, 실행 후 검사

**Files:**
- Modify: `scripts/init-project.sh` (인자 파싱, "2) 텍스트 치환", 마지막 안내 문구)
- Modify: `scripts/test-init-project.sh` (케이스 추가)
- Modify: `Makefile` (`init` 타깃)

**Interfaces:**
- Consumes: Task 1 의 `new_sandbox`, `run_init`, `expect_fail_unchanged`, `pass`, `fail`, 오류 문구
- Produces:
  - 사용법 `init-project.sh [--dry-run] <group> <project> [title]` (`--dry-run` 은 첫 인자만 인정)
  - dry-run 출력: 첫 줄 `[dry-run]` 포함, `변경할 파일 (N개)` 다음 줄부터 경로 목록, 마지막 줄 `아무것도 바꾸지 않았습니다`
  - 실행 후 검사 실패 문구: `옛 이름이 남아 있습니다` + 남은 파일 경로 목록 + `되돌리기: git checkout -- . && git clean -fd`
  - `make init ... DRY_RUN=1` → `--dry-run` 전달

- [ ] **Step 1: 실패해야 하는 테스트 추가**

| 테스트 이름 | 준비 | 실행 인자 | 기대 |
| --- | --- | --- | --- |
| `dry-run lists changes without changing files` | - | `--dry-run com.acme portal` | exit 0, `OUT` 에 `[dry-run]`, `변경할 파일`, `docker-compose.yml`, `backend/src/main/java/com/project/template` (이동 대상), `아무것도 바꾸지 않았습니다`; `git status --porcelain` 빈 값 |
| `dry-run works on a dirty tree` | `README.md` 수정 | `--dry-run com.acme portal` | exit 0, 미커밋 문구 없음 |
| `init renames everything` | - | `com.acme portal "ACME 포털"` | exit 0; `git grep --untracked -l -e <패턴 5개> -- . ':!scripts/init-project.sh' ':!scripts/test-init-project.sh'` 결과 없음; `PortalApplication.java` 가 main 의 `com/acme/portal` 에 있음; test 쪽 `com/acme/portal` 존재; `com/project` 디렉터리 없음; `build.gradle.kts` 에 `group = "com.acme"`; `settings.gradle.kts` 에 `rootProject.name = "portal"`; `frontend/package.json` 에 `"name": "portal-frontend"`; `frontend/src/shared/config/env.ts` 에 `ACME 포털` |
| `prefix-only init passes the post-run check` | - | `com.project templatex` | exit 0, `옛 이름이 남아 있습니다` 없음 |
| `ignored files are not touched` | 사본에 `.env` (gitignore 대상) 생성, 내용 `APP_TITLE=Project Template` | `com.acme portal` | exit 0, `.env` 내용 그대로 |
| `leftover old name fails the run` | 사본에 NUL 바이트와 `project-template` 을 담은 `docs/blob.bin` 추가 후 커밋 (`printf 'x\0project-template'`) | `com.acme portal` | exit≠0, `OUT` 에 `옛 이름이 남아 있습니다`, `docs/blob.bin`, `git checkout -- . && git clean -fd` |

- [ ] **Step 2: 테스트 실행 → 실패 확인**

Run: `./scripts/test-init-project.sh`
Expected: dry-run 2개 FAIL(인자 형식 오류), `ignored files` FAIL(`.env` 치환됨), `leftover` FAIL(exit 0). `init renames everything` 은 기존 동작이라 PASS 가능 - 회귀 방지용.

- [ ] **Step 3: 구현**

- 인자: 첫 인자가 `--dry-run` 이면 `DRY_RUN=1` 후 shift. dry-run 이면 미커밋 변경 검사를 건너뛴다.
- 치환 대상: `git grep -z -l -I --untracked -e <패턴 5개> -- . ':!scripts/init-project.sh' ':!scripts/test-init-project.sh'` 를 `while IFS= read -r -d ''` 로 읽는다 (기존 `grep -rIl --exclude-dir=...` 대체, 디렉터리 이동 후 실행이라 `--untracked` 필요).
- dry-run: 매핑 3줄, 이동할 디렉터리(main/test 중 존재하는 것), 위 명령의 파일 목록과 개수(이동 전 경로), 이름이 바뀔 메인 클래스 파일을 출력하고 exit 0.
- 실행 후 검사: 같은 pathspec 으로 `git grep -l --untracked -F -w -e <패턴 5개>` (`-I` 없이 - 바이너리도 검사. `-w` 단어 경계: `com.project.templatex` 로 초기화한 결과의 `com.project.templatex` 를 옛 이름으로 오인하지 않도록) 와 새 메인 클래스 존재를 확인. 실패 시 위 문구로 stderr 출력 후 `exit 1`. 통과 시에만 "✔ 완료" 안내.
- 안내 문구의 샘플 삭제 대상: `backend/.../sample/notice`, `backend/.../sample/assistant`, `backend/.../batch/notice`, `frontend/src/features/notice`, `frontend/src/features/assistant`, 라우트·메뉴, `db/migration` 의 notice 테이블(새 V 파일로).
- `Makefile` `init`: `./scripts/init-project.sh $(if $(DRY_RUN),--dry-run) "$(GROUP)" "$(PROJECT)" "$(TITLE)"`, 도움말에 `DRY_RUN=1` 예시.

- [ ] **Step 4: 테스트 실행 → 통과 확인**

Run: `./scripts/test-init-project.sh`
Expected: 14개 PASS, exit 0. 추가로 `make init GROUP=com.acme PROJECT=portal DRY_RUN=1` 을 실제 저장소에서 실행해 `[dry-run]` 출력과 `git status --porcelain` 무변경 확인.

- [ ] **Step 5: Commit**

```bash
git add scripts/init-project.sh scripts/test-init-project.sh Makefile
git commit -m "Limit make init to git-tracked files, add --dry-run and post-run check"
```

### Task 3: CI 와 문서

**Files:**
- Modify: `.github/workflows/ci.yml` (job 추가)
- Modify: `README.md` (빠른 시작의 `make init` 줄 아래)
- Modify: `docs/FDE-CHECKLIST.md:9`

**Interfaces:**
- Consumes: `scripts/test-init-project.sh` (exit 0 = 통과)

- [ ] **Step 1: CI job 추가**

`init-script` job: `ubuntu-latest`, `actions/checkout@v7`, `run: ./scripts/test-init-project.sh`. 다른 job 과 독립.

- [ ] **Step 2: 문서**

README 빠른 시작: `make init ... DRY_RUN=1` 로 먼저 미리보기, 깨끗한 git 작업 트리에서 한 번만 실행(재실행 거부)이라는 두 줄. FDE-CHECKLIST 9행에 `DRY_RUN=1` 미리보기 언급.

- [ ] **Step 3: 검증**

Run: `/bin/bash scripts/test-init-project.sh` (macOS 기본 bash 3.2) 와 `./scripts/test-init-project.sh`
Expected: 둘 다 14개 PASS, exit 0.
Run: `git diff --check` → 출력 없음. `docker compose config -q` 는 해당 없음(Compose 변경 없음).

- [ ] **Step 4: Commit**

```bash
git add .github/workflows/ci.yml README.md docs/FDE-CHECKLIST.md
git commit -m "Run make init tests in CI and document dry-run"
```
