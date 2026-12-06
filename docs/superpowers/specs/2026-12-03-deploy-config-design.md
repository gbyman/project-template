# 로컬 · 배포 설정 정리 설계 (리뷰 P1)

## 의도
로컬에서 띄운 스택이 같은 네트워크에 DB·백엔드를 노출하지 않고, 같은 이미지를 배포할 때 Swagger 가 켜지거나
쿠키 정책이 암묵적으로 정해지지 않게 한다. FDE 가 VM 에 `docker compose` 로 바로 배포할 수 있는 설정을 템플릿에 둔다.

## 목표
- 로컬 compose 의 공개 포트는 기본 `127.0.0.1` 바인딩 (필요하면 `.env` 로 열 수 있음)
- 배포용 compose(`docker-compose.prod.yml`) + `.env.prod.example`: prod 프로필, Swagger 기본 off, DB·백엔드 포트 비공개,
  필수 변수 누락 시 compose 가 컨테이너를 만들기 전에 실패
- 쿠키 Secure 는 배포 시 **명시적으로** 정한다 (HTTPS → true, HTTP 사내망 → false 와 그 영향)
- `docs/DEPLOY.md` 에 필수 환경변수, 쿠키·Swagger 정책, 포트, K8s 로 옮길 때 대응 항목을 정리
- 배포 설정을 CI 가 실제로 띄워 검증

## 비목표
- K8s 매니페스트/Helm 차트 (문서에 대응 항목만)
- 운영 최초 관리자 계정 생성 절차 (리뷰의 별도 항목) — 문서에 "아직 없음, 현재 방법" 만 적는다
- TLS 종단(인증서) 구성 — 앞단 LB/프록시 또는 고객 인프라 몫. 문서에 전제만 적는다

## 반(反)목표
- 로컬 개발 흐름이 바뀌는 것 (`make up`/`make smoke`/`make be` 는 그대로 동작)
- HTTP 사내망 배포에서 Secure 쿠키가 기본으로 켜져 30분 뒤 조용히 로그아웃되는 것
- 배포 compose 에 샘플 키·기본 비밀번호가 들어가는 것

## 현재 상태 (확인한 사실)
- 로컬 compose: postgres `5432`, backend `8080`, frontend `3000` 모두 전체 인터페이스 공개, DB 비밀번호 기본 `fde`
- `SWAGGER_ENABLED: "true"` 고정 — prod 프로필에서만 의미 (local 은 항상 켜짐)
- 쿠키 Secure: app 기본 `true`, compose 기본 `false`, `application-local.yml` 은 `false` 고정
- prod 는 JWT_SECRET/AES_KEY 누락 시 기동 실패. CORS 는 비워도 됨(같은 출처 nginx 프록시)
- 배포 설정 파일·문서 없음 (`application-prod.yml` 머리말, `ARCHITECTURE.md` 배포 절만)

## 접근 방식 (사용자 선택: B)
| 방식 | 내용 |
|---|---|
| A | 문서만 |
| **B (선택)** | 배포 compose + `.env.prod.example` + 문서 |
| C | B + K8s 매니페스트 예시 |

B 안의 세부 선택 (Claude 결정):
- **독립 파일**(`docker-compose.prod.yml`, override 아님): 로컬 compose 의 포트·샘플 값이 섞여 들어갈 여지를 없앤다
- **DB 는 외부가 기본, 같은 VM 에 띄울 때만 `db` profile 로 postgres 포함** (PoC VM 용). DB 포트는 어느 경우도 비공개
- **`JWT_COOKIE_SECURE` 는 필수 변수** (기본값 없음): 기본 true 면 HTTP 사내망에서 조용히 깨지고, 기본 false 면 HTTPS 에서 약해진다
- 이미지: `build` + `image: ${BACKEND_IMAGE:-…}` — VM 에서 빌드하거나 사내 registry 에서 pull 둘 다

## 설계
1. 로컬 compose: 포트를 `"${BIND_ADDRESS:-127.0.0.1}:${PORT}:…"` 로 (postgres/backend/frontend). `SWAGGER_ENABLED: ${SWAGGER_ENABLED:-false}`
   (prod 프로필로 바꿔 시험할 때 운영과 같은 기본값). `.env.example` 에 `BIND_ADDRESS` 설명
2. `docker-compose.prod.yml` (compose 이름 `project-template-prod`):
   - backend: `SPRING_PROFILES_ACTIVE=prod`, `DB_URL`·`DB_USERNAME`·`DB_PASSWORD`·`JWT_SECRET`·`AES_KEY`·`JWT_COOKIE_SECURE` 는 `${VAR:?안내}`,
     `SWAGGER_ENABLED: ${SWAGGER_ENABLED:-false}`, 포트 없음, 파일·로그는 named volume, `restart: unless-stopped`
   - frontend: `${FRONTEND_BIND:-0.0.0.0}:${FRONTEND_PORT:-80}:80`, backend `service_healthy` 대기, 요청 제한·`TRUSTED_PROXIES` 전달
   - postgres: `profiles: ["db"]`, `DB_PASSWORD` 필수, 포트 없음, named volume
   - 모든 서비스 json-file 로그 회전(`max-size`/`max-file`)
3. `.env.prod.example`: 필수/선택 구분, 생성 방법(`./scripts/gen-secrets.sh`), 쿠키 Secure 선택 기준, `.gitignore` 에 `.env.prod`
4. Makefile: `prod-up` (`--env-file .env.prod ... up -d --build --wait`, 실패 시 안내), `prod-down`, `prod-config` (설정 검증·출력)
5. `docs/DEPLOY.md`: 필수/선택 환경변수 표, 쿠키·Swagger·포트 정책, DB 내장/외부, 갱신·백업(AES_KEY), 최초 관리자(현재 방법), K8s 대응 항목
   (probe, Secret, 같은 변수명). README·FDE-CHECKLIST·`application-prod.yml` 머리말에서 링크
6. `scripts/test-prod-compose.sh` + CI job `prod-compose`:
   - 필수 변수 없이 `config` → 실패하고 변수 이름이 메시지에 나옴
   - 테스트 값(`db` profile, 생성한 키, Secure=false)으로 기동 → 모두 healthy
   - nginx 경유: `/` 200, `/healthz` 200, 잘못된 로그인 → 401 JSON (백엔드 연결 확인; prod 에는 시드 계정 없음)
   - Swagger 꺼짐: 컨테이너 안에서 `/v3/api-docs` 가 200 이 아님
   - backend·postgres 포트 미공개 (`docker compose port` 결과 없음)
   - 항상 `down -v`

## 검증
- 로컬: `docker compose config` 에 `host_ip: 127.0.0.1`, `make up`/`make smoke` 그대로 통과, `stack-smoke` CI 통과
- 배포: `scripts/test-prod-compose.sh` 로컬 실행 + CI job
- `make init` 테스트(새 파일들의 옛 이름 치환) 통과

## 구현자에게 맡기는 것
- 로그 회전 값, 안내 문구, DEPLOY.md 의 구성
