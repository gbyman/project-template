# make up 헬스체크 + 전체 스택 스모크 테스트 설계

## 의도
고객사 투입 첫날 `make init` → `make up` 이 끝나면 바로 http://localhost:3000 에서 로그인할 수 있어야 한다.
지금은 `make up` 이 컨테이너를 띄우자마자 끝나 백엔드가 준비 중일 때 화면이 열리고, 이 경로를 검증하는 CI 도 없다.

## 목표
- `make up` 은 백엔드가 준비(readiness)되고 프론트가 응답할 때까지 기다렸다가 끝난다. 실패하면 0 이 아닌 종료 + 로그 보는 법 안내
- 프론트 컨테이너는 백엔드가 준비된 뒤에 시작한다
- `make smoke` (= `scripts/smoke-test.sh`) 로 nginx 를 거쳐 화면, 로그인, 공지 목록 조회를 확인한다
- CI 가 새 체크아웃에서 `make init` → `make up` → `make smoke` 를 실행한다

## 비목표
- 운영 배포(K8s) 헬스체크 변경 — K8s 는 기존 actuator probe 를 그대로 쓰고 이미지의 HEALTHCHECK 는 무시한다
- CI Docker 빌드 캐시 최적화
- 리뷰 문서의 P1(포트 바인딩, Swagger/쿠키 설정)

## 반(反)목표
- 폐쇄망에서 이미지 빌드가 깨지는 변경 (apt/apk 로 도구 설치 등)
- 오래된 Docker 엔진에서 빌드가 깨지는 Dockerfile 옵션 (`--start-interval` 등 Docker 25+ 전용)
- 초기화된 고객 프로젝트에서 CI 가 실패하는 것 (`make init` 은 템플릿일 때만)

## 제약
- 백엔드 런타임 이미지(eclipse-temurin:25-jre, Ubuntu)에는 bash 만 있고 curl/wget/python/perl 이 없다
- 프론트 이미지(nginx alpine)에는 busybox wget 이 있다
- `/actuator/health/readiness` 는 인증 없이 열려 있고 준비 시 200, 아니면 503
- 로그인 요청은 nginx 에서 IP 당 분당 10회로 제한된다 (스모크는 1회만 로그인)

## 접근 방식
| 방식 | 장점 | 단점 |
|---|---|---|
| **bash `/dev/tcp` 점검 스크립트 (선택)** | 추가 설치 없음, 폐쇄망 무관, 가볍다 | HTTP 를 직접 써야 함 (상태줄만 확인하면 충분) |
| 이미지에 curl 설치 | 익숙함 | 폐쇄망에서 apt 저장소 필요, 이미지 증가 |
| Java 점검 클래스를 이미지에 포함 | 도구 의존 없음 | 점검마다 JVM 기동(수백 MB, 1초 내외) |

선택: bash `/dev/tcp`. 반목표(폐쇄망)와 비용 때문에 나머지는 맞지 않는다.

## 설계
1. `backend/healthcheck.sh` — `127.0.0.1:${SERVER_PORT:-8080}` 에 `GET <path>`(기본 `/actuator/health/readiness`) 를 보내 상태줄이 `HTTP/1.x 200` 이면 0, 그 외(503, 연결 거부, 응답 없음)는 1. 읽기에 시간 제한
2. 백엔드 Dockerfile: 스크립트 복사 + `HEALTHCHECK --interval=5s --timeout=3s --start-period=240s --retries=3 CMD ["healthcheck.sh"]` (느린 호스트에서 기동 중 unhealthy 판정 방지, `make up` 대기 300s 보다 짧게)
   (이미지에 넣어 VM 에 `docker run` 으로 배포해도 동작, K8s 는 무시)
3. nginx: `location = /healthz { access_log off; return 200; }`, 프론트 Dockerfile `HEALTHCHECK ... CMD wget -q -O /dev/null http://127.0.0.1/healthz`
4. docker-compose: frontend `depends_on: backend: condition: service_healthy`
5. Makefile `up`: `--wait --wait-timeout 300` 추가. 성공 시 접속 주소·로컬 계정 출력, 실패 시 `docker compose --profile app ps` 와 `docker compose logs backend` 안내 후 실패 종료
6. `scripts/smoke-test.sh [base_url]` (기본 `http://localhost:${FRONTEND_PORT:-3000}`), curl + grep 만 사용:
   `/` 200 + HTML, `/healthz` 200, `/api/auth/login`(admin) → accessToken, `/api/notices` Bearer → `"success":true`. 단계별 PASS/FAIL, 실패 시 응답 일부 출력. `make smoke`
7. CI job `stack-smoke`: 템플릿이면 `make init GROUP=com.acme PROJECT=portal` → `make up` → `make smoke`, 실패 시 compose 로그 출력, 항상 `docker compose --profile app down -v`
8. 문서: README 빠른 시작(`make up` 이 준비될 때까지 기다림, `make smoke`), compose 머리말, Dockerfile 의 "헬스체크는 K8s probe 로" 주석 갱신

## 검증
- `healthcheck.sh`: 테스트용 HTTP 서버(200 / 503 / 연결 거부 / 응답 없음)로 종료 코드 확인 — 백엔드 단위 테스트(`DockerEntrypointTest` 와 같은 방식)
- 실제 스택: 로컬 Docker 에서 `make up` 이 healthy 까지 기다리는지, `make smoke` 통과, 백엔드를 멈춘 상태에서 `make smoke` 실패
- CI job 은 push 후 GitHub Actions 결과로 확인

## 구현자에게 맡기는 것
- 스모크 출력 형식, 타임아웃 세부 값(위 값은 기본안), healthcheck 테스트의 서버 구현
