# 자주 쓰는 명령 모음. `make help`
.DEFAULT_GOAL := help
SHELL := /bin/bash

help: ## 명령 목록
	@grep -E '^[a-zA-Z_-]+:.*?## ' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*?## "}; {printf "  \033[36m%-16s\033[0m %s\n", $$1, $$2}'

init: ## 고객사 프로젝트로 초기화 (예: make init GROUP=com.acme PROJECT=portal TITLE="ACME 포털", 미리보기: DRY_RUN=1)
	./scripts/init-project.sh $(if $(DRY_RUN),--dry-run) "$(GROUP)" "$(PROJECT)" "$(TITLE)"

remove-samples: ## 샘플(공지·AI 어시스턴트·예제) 삭제 - 첫 도메인을 만든 뒤 (미리보기: DRY_RUN=1)
	./scripts/remove-samples.sh $(if $(DRY_RUN),--dry-run)

secrets: ## JWT_SECRET / AES_KEY 생성
	./scripts/gen-secrets.sh

db: ## PostgreSQL 만 기동 (로컬 개발)
	docker compose up -d postgres

up: ## 전체 스택 기동, 모두 준비될 때까지 대기 (postgres + backend + frontend, 최대 5분)
	@docker compose --profile app up -d --build --wait --wait-timeout 300 || { \
		echo "✖ 기동 실패 또는 시간 초과. 컨테이너 상태:" >&2; \
		docker compose --profile app ps -a >&2; \
		echo "로그 확인: docker compose --profile app logs backend" >&2; \
		exit 1; }
	@port=$$(docker compose --profile app port frontend 80 2>/dev/null | head -1 | sed 's/.*://'); \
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

prod-config: prod-env-check ## 배포 설정 검사 (빠진 필수값이 있으면 실패, 비밀값은 출력하지 않음)
	@$(PROD_COMPOSE) config --quiet && echo "✔ 배포 설정 OK ($(PROD_ENV))"

prod-up: prod-env-check ## 배포 스택 빌드·기동, 모두 준비될 때까지 대기 (최대 5분). registry 이미지면 PROD_BUILD=
	@$(PROD_COMPOSE) up -d $(PROD_BUILD) --wait --wait-timeout 300 || { \
		echo "✖ 기동 실패 또는 시간 초과. 컨테이너 상태:" >&2; \
		$(PROD_COMPOSE) ps -a >&2; \
		echo '로그 확인: $(PROD_COMPOSE) logs backend' >&2; \
		exit 1; }
	@echo "✔ 배포 스택 준비 완료 ($$($(PROD_COMPOSE) port frontend 80 2>/dev/null | head -1))"

prod-down: prod-env-check ## 배포 스택 중지 (데이터 볼륨은 유지)
	$(PROD_COMPOSE) down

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

.PHONY: help init remove-samples secrets db up smoke down prod-env-check prod-config prod-up prod-down be be-test be-test-unit fe fe-check gen-api
