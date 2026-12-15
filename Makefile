# 자주 쓰는 명령 모음. `make help`
.DEFAULT_GOAL := help
SHELL := /bin/bash

help: ## 명령 목록
	@grep -E '^[a-zA-Z_-]+:.*?## ' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*?## "}; {printf "  \033[36m%-16s\033[0m %s\n", $$1, $$2}'

init: export INIT_TITLE := $(value TITLE)
init: ## 고객사 프로젝트로 초기화 (예: make init GROUP=com.acme PROJECT=portal TITLE="ACME 포털", 미리보기: DRY_RUN=1)
	./scripts/init-project.sh $(if $(DRY_RUN),--dry-run) "$$GROUP" "$$PROJECT" "$$INIT_TITLE"

remove-samples: ## 샘플(공지·AI 어시스턴트·예제) 삭제 - 첫 도메인을 만든 뒤 (미리보기: DRY_RUN=1)
	./scripts/remove-samples.sh $(if $(DRY_RUN),--dry-run)

secrets: ## JWT_SECRET / AES_KEY 생성
	./scripts/gen-secrets.sh

doctor: export MODE ?= compose
doctor: ## 개발 환경 사전 점검 (서비스별 로컬 실행은 MODE=local)
	@./scripts/doctor.sh "$$MODE"

db: ## 선택한 개발 DB 기동
	@service=$$(docker compose config --services | grep -Ex 'postgres|mysql|oracle') && docker compose up -d --wait "$$service"

up: ## 전체 스택 기동, 모두 준비될 때까지 대기 (postgres + backend + frontend, 최대 5분)
	@docker compose --profile app up -d --build --wait --wait-timeout 300 || { \
		echo "✖ 기동 실패 또는 시간 초과. 컨테이너 상태:" >&2; \
		docker compose --profile app ps -a >&2; \
		echo "로그 확인: docker compose --profile app logs backend" >&2; \
		exit 1; }
	@port=$$(docker compose --profile app port frontend 8080 2>/dev/null | head -1 | sed 's/.*://'); \
		echo "✔ 준비 완료: http://localhost:$${port:-3000}  (local 프로필 계정 admin / Admin1234!, user / User1234!)"; \
		echo "  동작 확인: make smoke"

# ---- 배포 (docker-compose.prod.yml, docs/DEPLOY.md) ----
# 내장 DB 사용 여부 등 모든 선택은 .env.prod 에 (COMPOSE_PROFILES=db) → prod-up/down/logs 가 같은 서비스를 다룬다
# 사내 registry 이미지로 갱신할 때는 재빌드하지 않도록 PROD_BUILD= (pull 후 make prod-up PROD_BUILD=)
PROD_ENV ?= .env.prod
PROD_BUILD ?= --build
PROD_COMPOSE = docker compose -f docker-compose.prod.yml --env-file "$(PROD_ENV)"

prod-env-check:
	@test -f "$(PROD_ENV)" || { echo "✖ $(PROD_ENV) 가 없습니다: cp .env.prod.example $(PROD_ENV) 후 값을 채우세요 (docs/DEPLOY.md)" >&2; exit 1; }

prod-config: prod-env-check ## 배포 필수값과 DB 설정 일치 여부 검사
	@set -o pipefail; $(PROD_COMPOSE) config --format json | python3 scripts/check-prod-db.py && \
		echo "✔ 배포 설정 OK ($(PROD_ENV))"

prod-up: prod-config ## 배포 설정 검사 후 빌드·기동, 모두 준비될 때까지 대기 (최대 5분). registry 이미지면 PROD_BUILD=
	@$(PROD_COMPOSE) up -d $(PROD_BUILD) --wait --wait-timeout 300 || { \
		echo "✖ 기동 실패 또는 시간 초과. 컨테이너 상태:" >&2; \
		$(PROD_COMPOSE) ps -a >&2; \
		echo '로그 확인: $(PROD_COMPOSE) logs backend' >&2; \
		exit 1; }
	@echo "✔ 배포 스택 준비 완료 ($$($(PROD_COMPOSE) port frontend 8080 2>/dev/null | head -1))"

prod-down: prod-env-check ## 배포 스택 중지 (데이터 볼륨은 유지)
	$(PROD_COMPOSE) down

prod-backup prod-restore-check: export BACKUP_PROD_ENV := $(PROD_ENV)

prod-backup: prod-env-check ## 중지한 앱의 내장 DB·첨부파일 백업 (BACKUP_DIR=새 경로)
	@test -n "$$BACKUP_DIR" || { echo '사용법: make prod-backup BACKUP_DIR=/백업/새-경로' >&2; exit 2; }
	python3 scripts/backup-restore.py backup --env-file "$$BACKUP_PROD_ENV" "$$BACKUP_DIR"

prod-restore-check: prod-env-check ## 내장 DB·첨부파일을 새 볼륨에서 복원 점검 (BACKUP_DIR=백업 경로)
	@test -n "$$BACKUP_DIR" || { echo '사용법: make prod-restore-check BACKUP_DIR=/백업/경로' >&2; exit 2; }
	python3 scripts/backup-restore.py verify --env-file "$$BACKUP_PROD_ENV" "$$BACKUP_DIR"

# 비밀번호: scripts/read-password.sh (터미널이면 숨김 입력 두 번) → 셸 변수 → 내장 printf → 컨테이너 표준입력
# (명령 인자·환경변수·파일·셸 히스토리에 남기지 않는다). 내장 DB 는 실행 중이어야 한다 (--no-deps)
# LOGIN_ID/NAME 은 $(...) 로 레시피에 붙이지 않고 환경변수($$NAME)로 읽는다 - 따옴표·백틱이 든 값도 셸 코드로 풀리지 않게
# (값의 $ 는 make 문법이므로 $$ 로 쓴다)
PROD_DB_HINT = echo '※ 내장 DB(COMPOSE_PROFILES=db)를 쓰면 make prod-up 으로 먼저 기동해 두어야 합니다.' >&2

prod-create-admin: prod-env-check ## 최초 관리자 생성 (LOGIN_ID= NAME=, 비밀번호는 입력). 사용 가능한 관리자가 있으면 거부
	@test -n "$$LOGIN_ID" -a -n "$$NAME" || { echo '사용법: make prod-create-admin LOGIN_ID=admin NAME=관리자' >&2; exit 2; }
	@$(PROD_DB_HINT)
	@pw="$$(scripts/read-password.sh)" || exit 1; \
		printf '%s\n' "$$pw" | $(PROD_COMPOSE) run --rm -T --no-deps backend \
			create-admin --login-id="$$LOGIN_ID" --name="$$NAME"

prod-reset-admin-password: prod-env-check ## 관리자 비밀번호 복구 (LOGIN_ID=, 새 비밀번호는 입력). 잠금·사용 중지도 해제
	@test -n "$$LOGIN_ID" || { echo '사용법: make prod-reset-admin-password LOGIN_ID=admin' >&2; exit 2; }
	@$(PROD_DB_HINT)
	@pw="$$(scripts/read-password.sh)" || exit 1; \
		printf '%s\n' "$$pw" | $(PROD_COMPOSE) run --rm -T --no-deps backend \
			reset-admin-password --login-id="$$LOGIN_ID"

smoke: ## 실행 중인 스택 확인 (nginx 경유 화면 · 로그인 · 사용자 조회)
	./scripts/smoke-test.sh

down: ## 전체 중지
	docker compose --profile app down

be: ## 백엔드 실행 (local profile)
	cd backend && ./gradlew bootRun

be-test: ## 백엔드 테스트 (Docker 필요 - Testcontainers)
	cd backend && ./gradlew test

be-test-unit: ## 백엔드 단위 테스트만 (Docker 불필요)
	cd backend && ./gradlew test -PexcludeIntegration

fe: ## 프론트 개발 서버 (http://localhost:5173)
	cd frontend && npm run dev

fe-check: ## 프론트 타입체크 + 린트 + 테스트
	cd frontend && npm run typecheck && npm run lint && npm test

gen-api: ## 백엔드 OpenAPI → 프론트 TS 타입 생성 (백엔드 실행 중이어야 함)
	cd frontend && npm run gen:api

check-api: ## 실행 중인 백엔드의 OpenAPI 계약과 체크인된 프론트 타입 비교
	cd frontend && npm run gen:api -- --check

.PHONY: help init remove-samples secrets doctor db up smoke down prod-env-check prod-config prod-up prod-down prod-backup prod-restore-check prod-create-admin prod-reset-admin-password be be-test be-test-unit fe fe-check gen-api check-api
