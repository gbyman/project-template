# FDE 투입 체크리스트

## D-7 ~ D-1 (투입 전)
- [ ] 고객사 환경 확인: 인터넷 가능 여부(폐쇄망?), 개발 PC OS, 배포 대상(K8s / VM / WAS), 클라우드(Azure / AWS / On-prem)
- [ ] 허용 기술 확인: **Java 버전 제한**, DB 종류/버전, 컨테이너 사용 가능 여부, 오픈소스 라이선스 정책
- [ ] 인증 방식: 자체 로그인 / 사내 SSO(OIDC·SAML) / AD(LDAP)
- [ ] 보안 요구: 개인정보 항목, 암호화 모듈 지정 여부, 로그 보관 기간, 접근 로그(개인정보 조회 이력) 필요 여부
- [ ] 폐쇄망이면 `docs/AIRGAP.md` 대로 의존성/이미지 준비
- [ ] `make init GROUP=... PROJECT=... DRY_RUN=1` 로 바뀔 내용 확인 후 `make init GROUP=... PROJECT=...` 으로 프로젝트 생성, 고객사 Git 저장소 생성

## Day 1
- [ ] 로컬 기동 확인: `make db` 후 터미널 두 개에서 각각 `make be` · `make fe` (둘 다 계속 실행되는 명령), 또는 `make up && make smoke` 로 전체 스택(컨테이너) 확인
- [ ] `./scripts/gen-secrets.sh` 로 dev/stg/prod 비밀키 생성 → 고객사 Secret 저장소에 등록
- [ ] 브랜드 적용: `frontend/src/styles/index.css` 의 `--primary` 등 token, `APP_TITLE`, favicon
- [ ] 고객 DB 연결 정보로 `DB_URL` 설정, Flyway 적용 확인 (`flyway_schema_history`)

## Week 1
- [ ] 고객사 인증 연동: SSO 면 연결 키(IdP 의 바뀌지 않는 사용자 ID)·등록 방식·역할 기준을 정하고 ARCHITECTURE.md "SSO 연동" 의 방식 A(권장)/B 로 구현 → "연동 후 확인" 항목 점검
<!-- >>> sample -->
- [ ] 첫 도메인: 샘플 `sample/notice`(backend) · `features/sample/notice`(frontend) 복사 → 고객 업무로 변경 → 빌드·테스트 통과
- [ ] 샘플 삭제: `make remove-samples DRY_RUN=1` 로 확인 → `make remove-samples` → `git diff` 확인, 백엔드·프론트 검사 후 커밋
      (local DB 의 notice 테이블은 다음 기동 때 새 V 파일로 삭제. 첫 도메인이 notice 테이블을 쓰면 V 파일을 만들지 않는다)
<!-- <<< sample -->
- [ ] 로그 수집 경로 확인 (stdout JSON → 고객 수집기), traceId 로 검색 가능한지 확인
- [ ] 배포 방식 결정: VM 이면 `docker-compose.prod.yml` + `.env.prod` (`docs/DEPLOY.md`), 접속이 HTTPS 인지 확인해 `JWT_COOKIE_SECURE` 결정
- [ ] 첫 배포 후 `make prod-create-admin LOGIN_ID=... NAME=...` 로 최초 관리자 생성 → 나머지 사용자는 화면 '사용자 관리'에서 등록
      (비밀번호 분실 시 `make prod-reset-admin-password`, 고객사 비밀번호 정책이 다르면 `PasswordPolicy` · `password.ts` 같이 수정)
- [ ] 운영자가 화면에서 돌릴 배치는 `ManualBatchJob` 빈 + `parameterSpecs()` 선언으로 등록 → 화면 '배치 관리'에서 실행·이력 확인
- [ ] 배포 파이프라인: 고객 CI(Jenkins/GitLab/Azure DevOps)에 `.github/workflows/ci.yml` 단계 이식
- [ ] 백업/보관 정책: 첨부파일 저장소(PV/NAS/Blob), `AES_KEY` 백업 위치
- [ ] 접속기록(감사 로그): 보관 기간 1년/2년 판단(정보주체 5만 명·고유식별·민감정보), 월 1회 점검 담당자, 개인정보 다운로드 사유 정책 확인
      → 개인정보를 보여주거나 내려주는 업무 API 에 `@AuditLog` (다운로드는 `requireReason = true`), 운영은 `docs/DEPLOY.md` "감사 로그"
- [ ] 네트워크 경로 확인: 사용자 → (LB/사내 프록시/ingress?) → frontend nginx. 앞단이 있으면 그 대역을 `TRUSTED_PROXIES` 에 지정
      (안 하면 IP 요청 제한이 전 직원을 한 IP 로 묶음). nginx 를 안 거치면 앞단에서 동일한 요청 제한 설정
