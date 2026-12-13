# 6차 리뷰 수정 체크리스트 (2026-12-13)

기준: `main` 8f7eaa5 (PR #15 MySQL 지원 포함). 브랜치 `fix/review-round6`, PR 로 올린다.
방식: important 먼저, 항목마다 실패 테스트 → 수정 → 통과 → 체크 → 커밋. 시작 전 항목이 아직 유효한지 확인.
사용량 제한으로 멈추면 체크 안 된 첫 항목부터 이어간다.

## A. important
- [x] A1 MySQL 스키마 collation 미지정 → 대소문자 구분 컬럼(login_id, token_hash, storage_key 등) `utf8mb4_0900_as_cs` 명시
- [x] A2 MySQL V6 `CREATE TRIGGER` binlog 권한 → 사전 조건 문서화 + 기동 시 명확한 오류
- [x] A3 `useCursorFetch` 가 기본 DB_URL 에만 → hikari data-source-properties 로 강제
- [x] A4 NoticeArchiveJobConfig DB `now()` → 앱 시각(KST) 파라미터
- [x] A5 AttachmentCleanupService confirm 소유자·TEMP 확인 없음 (+ 일괄 UPDATE, 단건 confirm 정리)
- [x] A6 AuthService 병렬 로그인으로 잠금 우회
- [x] A7 한 탭 유휴 만료가 모든 탭 로그아웃 → 마지막 활동 시각 공유 (useIdleTimeout deadline + ticker 하나로 단순화)
- [x] A8 refresh 로 사용자가 바뀌면 sessionEpoch 증가
- [x] A9 FileUploadField 일부 실패·업로드 중 삭제·드롭·초과 파일 무시 · 같은 파일 재선택

## B. backend nit
- [x] B1 BatchJobRunner RELEASE_LOCK finally 예외 / MariaDB 등 미지원 DB 명확한 오류 (+ simplify: DB 분기 정리)
- [x] B2 MySQL 배치 실행 상태 인덱스 → 오탐: mysql V2 에 idx_batch_running(STATUS, JOB_INSTANCE_ID) 있음, InnoDB 는 FK 인덱스 자동 생성
- [x] B3 SqlLike 주석 escape 문자 (LIKE 구문 <sql> fragment 는 ${} 금지 규칙과 충돌해 보류)
- [x] B4 ClientIpUtils 16진수 호스트명 DNS 조회
- [x] B5 ExcelExporter 100만 행 초과 시 조용히 잘림 / Number → double 정밀도
- [x] B6 AsyncConfig 실패 인자 전체 로그
- [x] B7 GlobalExceptionHandler JSON 파싱 오류 메시지 원문 로그
- [x] B8 개인정보 엑셀 다운로드 감사 targets 없음
- [x] B9 DirectoryAuditArchiveStore 하드 링크 미지원 볼륨
- [x] B10 AttachmentCleanupService 긴 트랜잭션·커밋 전 파일 삭제
- [x] B11 application.yml 기본 프로필 local
- [x] B12 AuthDtos 비밀번호 100자 vs bcrypt 72바이트 → 문제 없음: 새 비밀번호는 PasswordPolicy 가 72바이트로 막고, 긴 로그인 비밀번호는 401 (테스트로 고정)
- [x] B13 UserAdminService 아이디 대소문자 중복
- [x] B14 FileController 업로드 파일명 제어문자
- [x] B15 ExcelImporter 전체 워크북 메모리 → 10MB 제한 (readAndValidate 는 템플릿 공개 API 라 유지)
- [x] B16 Texts.isBlank 추가 → AuthService·MaskingUtils·BatchParams

## C. frontend nit
- [x] C1 IdleTimeoutDialog Esc 로 닫으면 로그아웃 (extendedRef 제거)
- [x] C2 로그아웃한 탭이 다른 탭 로그인을 따라가지 않음
- [x] C3 authSync: BroadcastChannel 제거, localStorage storage 이벤트만, 형식 하나로
- [x] C4 stream.ts 401 시 이미 갱신된 토큰 재사용
- [x] C5 client.ts 취소된 요청이 NETWORK 오류로
- [x] C6 ExcelImportDialog 가져오기 중 닫기
- [x] C7 AccessReasonDialog / ResetPasswordDialog zod 검증 → 보류: 사유·비밀번호 검증은 서버 한 곳(PR #7)으로 모은 설계, 기존 테스트가 이를 고정
- [x] C8 useListSearch 기본값 없는 boolean 'false' 문자열
- [x] C9 useListSearch from > to 조회
- [x] C10 formatFileSize 1024 KB

## D. /simplify (MySQL 구조)
- [x] D1 마이그레이션 두 벌 → CI/테스트에서 스키마 일치 검사
- [x] D2 스크립트별 MySQL 판별 → 보류: doctor(개발 compose 의 mysql 서비스)와 backup-restore(운영 DB_VENDOR)는 보는 설정이 달라 규칙 하나로 합치면 한쪽이 틀린다
- [x] D3 GREATEST NULL 처리 설명 (잠금 동작 설명은 DatabaseVendor 로 모음)

## 보류
- 감사 마지막 해시 캐시: 다중 인스턴스에서 해시 체인이 깨질 수 있음
- AuditChain 날짜 포맷: 해시 입력용이라 별도가 맞음
- FileController 컬럼 길이 상수 위치: 효과 작음
