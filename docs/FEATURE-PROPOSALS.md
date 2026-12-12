# 템플릿 추가 기능 제안

2026-12-12 작성(`e71edcf` 기준), 같은 날 보완. 고객사마다 공통으로 반복되는 작업부터 제안한다. [소스 점검의 수정 사항](SOURCE-REVIEW.md)은 대부분 반영됐고 남은 항목은 그 문서의 "처리 현황"에 있다. 아래 기능은 필요한 배포 환경에 맞춰 도입한다.

| 도입 순서 | 기능 | 도입 시점 | 예상 작업량 | 폐쇄망 영향 |
|---|---|---|---|---|
| 1 | 브라우저 기반 HTTPS 로그인 회귀 테스트 | 별도 CI 작업 `https-browser`로 구현 | 완료 | Chromium 바이너리 반입 필요 |
| 2 | 백업 복원 점검 | 내장 DB와 첨부파일 볼륨 대상으로 구현 | 완료 | PostgreSQL·백엔드 이미지와 Python 3 필요 |
| 3 | 감사 로그 외부 보관(WORM·SIEM) 내보내기 | JSONL 내보내기와 디렉터리 저장소 구현 | 완료 | 고객사 수집기는 디렉터리에서 파일을 가져가거나 저장소 구현을 교체 |
| 4 | OpenAPI 계약 변경 검사 | 백엔드·프론트가 함께 수정되는 첫 업무 API부터 | 중~대 (3~5일) | 없음 (생성 도구는 npm 의존성으로 반입) |
| 5 | 개발 환경 사전 점검 명령 | 폐쇄망 또는 여러 고객사에 템플릿을 배포할 때 | 소 (반나절) | 없음 |

순서는 "실제로 장애가 났던 경로 → 운영 의무 → 개발 편의" 기준이다. 1번 경로(HTTPS·쿠키·출처)는 이미 두 번 수정됐고(`f6c82f4` 브라우저 로그인 복구, `dd36809` HTTPS origin 보존), 2·3번은 운영 중 문제가 생긴 뒤에는 되돌릴 수 없다.

### 1. 브라우저에서 HTTPS 로그인과 세션 복원 검사

CI의 `https-browser` 작업은 운영 Compose와 내장 DB를 띄운 뒤, nginx에서 임시 인증서로 TLS를 종단한다. Chromium은 비표준 HTTPS 포트로 관리자 로그인을 하고, `Secure` 갱신 쿠키를 받아 새로고침 후 보호 화면을 복원한다. 로그아웃 후에는 쿠키가 지워지고 같은 화면에 접근하면 로그인 페이지로 이동하는지 확인한다. [실행 스크립트](../scripts/test-https-browser.sh) · [Playwright 시나리오](../frontend/e2e/https-session.e2e.ts)

Playwright는 이 작업에서 Chromium을 별도로 설치한다. 로컬에서는 [README의 검증 명령](../README.md#검증-및-ci)으로 같은 시나리오를 실행할 수 있다.

### 2. PostgreSQL과 첨부파일을 함께 복원하는 점검 절차

앱을 중지한 상태에서 `make prod-backup`으로 내장 PostgreSQL과 로컬 첨부파일을 같은 백업에 저장한다. `make prod-restore-check`는 별도 Compose 프로젝트에서 파일 SHA-256과 DB 참조를 대조하고, 사용자 암호화 컬럼 복호화와 감사 로그 HMAC 체인을 검증한다. CI는 실제 시험용 첨부파일을 올려 복원하고, 잘못된 키와 손상된 아카이브를 거부하는지도 확인한다. [배포 가이드](DEPLOY.md#내장-postgresql과-첨부파일-볼륨-복원-점검) · [검증 스크립트](../scripts/test-backup-restore.sh)

### 3. 감사 로그 외부 보관 내보내기

예약·수동 Spring Batch로 마지막 보관 ID 이후의 감사 로그를 JSONL로 내보낸다. 파일에 첫·마지막 ID와 마지막 HMAC을 함께 기록하며, 다음 실행에서 파일과 DB의 마지막 보관 행을 대조한다. 템플릿은 디렉터리 저장소를 제공하고 고객사 WORM·SIEM은 수집기를 두거나 `AuditArchiveStore`를 구현해 연결한다. [배포 가이드](DEPLOY.md#감사-로그-외부-보관)

### 4. 백엔드 API와 프론트 타입의 계약 변경 검사

`make gen-api`와 생성 도구는 이미 있다. 현재 추적 중인 스키마는 빈 타입이고 사용자·배치 API는 각 기능의 DTO를 직접 선언한다. Java 응답 필드가 바뀌어도 기존 프론트 타입과 테스트 데이터가 함께 낡으면 타입 검사가 계속 통과할 수 있다. [생성 명령](../frontend/package.json) · [현재 스키마](../frontend/src/shared/api/schema.d.ts) · [사용자 DTO](../frontend/src/features/user-admin/types.ts) · [CI](../.github/workflows/ci.yml)

**먼저 확인할 것** — 모든 응답이 `ApiResponse<T>` 로 감싸져 있다. springdoc 가 이 제네릭 래퍼를 엔드포인트별 스키마로 내보내는지 확인하고, 생성 타입에서 `data` 부분을 꺼내는 헬퍼(예: `ResponseData<'/api/admin/users', 'get'>`)를 만든다. 백엔드 기동은 CI의 `stack-smoke` job을 재사용한다.

**최소 범위와 완료 기준** — 사용자 목록 한 경로부터 실제 OpenAPI 응답으로 타입을 생성해 프론트 API에서 사용한다. CI는 기동된 백엔드에서 스키마를 다시 생성해 커밋된 결과와 비교한다. 응답 필드를 변경한 시험 PR은 생성본이 오래됐을 때 CI가 실패하고, 생성본을 갱신하면 해당 필드를 참조하는 화면이 타입 검사 대상이 되어야 한다.

### 5. 실행 방식별 개발 환경 사전 점검 명령

README에는 요구 버전이 있고 `make help`에는 실행 명령이 있다. 신규 투입자가 Compose로만 실행할지, Java·Node를 직접 실행할지에 따라 필요한 도구가 달라진다. 첫 빌드를 기다리기 전에 실패 원인을 짧게 확인할 수 있다. [빠른 시작](../README.md#빠른-시작) · [Makefile](../Makefile) · [폐쇄망 가이드](AIRGAP.md)

**최소 범위와 완료 기준** — `make doctor`는 Compose 버전과 Docker 데몬 연결을 확인한다. 서비스별 로컬 개발 모드에서는 Java·Node 버전과 선택한 포트 점유도 확인한다. 필요한 도구가 없을 때 항목명·기대 버전·해결 방법을 출력하고 실패 코드로 끝내며, Compose 전용 환경에서는 호스트 JDK나 Node 설치를 요구하지 않는다.
