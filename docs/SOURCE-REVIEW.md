# README와 현재 소스 점검

2026-12-12, 커밋 `e71edcf` 기준. 고객사가 README를 따라 프로젝트를 초기화하고, 로컬에서 개발한 뒤 운영 Compose로 배포하는 경로를 점검했다. **가장 먼저 고칠 곳은 `make init`이다.** 정상 종료 메시지를 보고 작업을 시작해도 프로젝트 이름이나 화면 제목에 따라 생성된 소스를 사용할 수 없다.

## 처리 현황

| 항목 | 상태 |
|---|---|
| 1. 초기화 후 문법 오류 | 반영 (`78b0262`: Java 예약어 거부, js/ts 제목 이스케이프, 회귀 테스트) |
| 2. 설정 값 전달 경로 (Vite 제목·`API_BASE_URL`·로컬 `JWT_REFRESH_REUSE_GRACE`) | 반영 (`2dd97ff`: 로컬 `env.js` 빈 설정, 운영 frontend 에 `API_BASE_URL`, 로컬 compose 에 유예 시간, 설정 검사 추가) |
| 3. 작은 화면 메뉴 | 반영 (`fef7d23`, `e4fd2ab`: Radix Dialog 드로어, 375px 헤더 정리) |
| 4. 폐쇄망 이미지 명령·개발 기동 안내 | 반영 (이미지별 `docker pull`, `make be`·`make fe` 별도 터미널) |
| 5-1. 로그인 응답 시간 설명 | 반영 (README·CONVENTIONS: 없는 계정도 bcrypt 비교 1회로 표현) |
| 5-2. refresh 회전 설명 | 반영 (`0affaee`) |
| 5-3. OIDC 연동 안내 | 반영 (`7d89d0a`: ARCHITECTURE "SSO 연동") |

## 수정할 부분

### 1. 높음 · 초기화 성공 후 Java 또는 JavaScript 문법 오류

- **재현 결과** — 깨끗한 임시 복제본 두 개에서 각각 확인했다. `GROUP=com.acme PROJECT=class`는 성공으로 끝났지만 생성된 메인 클래스의 `package com.acme.class;`에서 Java 구문 오류가 발생했다. `PROJECT=portal TITLE="O'Brien 포털"`도 성공했지만 `node --check frontend/public/env.js`가 작은따옴표 위치에서 실패했다. 제목은 TypeScript, Java, HTML 등에도 같은 방식으로 치환된다. [초기화 스크립트](../scripts/init-project.sh) · [기존 초기화 테스트](../scripts/test-init-project.sh)
- **수정 기준** — 그룹의 각 구간과 프로젝트 이름을 Java 패키지 식별자로 검증해 예약어는 파일 변경 전에 거부한다. 표시 제목은 출력 형식에 맞게 인코딩한다. 두 재현값을 회귀 테스트에 넣고, 따옴표가 든 정상 제목은 초기화 후 프론트 빌드와 백엔드 컴파일까지 통과시킨다.
- **후속 검증 완료** — 수정 후 `PROJECT=class`는 작업 트리를 바꾸기 전에 거부됐다. `TITLE="O'Brien 포털"`로 생성한 프로젝트는 백엔드와 프론트 빌드를 통과했다. 줄바꿈이 포함된 제목은 초기화 전에 안내하고 종료한다.

### 2. 중간 · 설정 파일의 값이 앱까지 전달되지 않는 경로

| 경로 | 확인된 동작 | 수정 및 완료 기준 |
|---|---|---|
| Vite 로컬 개발 | 예시의 `VITE_APP_TITLE`을 바꿔도 먼저 읽는 `public/env.js`에 기본 제목이 있다. 두 파일의 실제 코드를 순서대로 평가하니 사용자 지정 제목과 API 주소가 각각 기본 제목과 빈 문자열로 해석됐다. | 로컬 기본 파일은 빈 설정 객체를 제공하고 컨테이너는 지금처럼 기동 때 값을 주입한다. 개발 모드에서 제목을 바꾸면 브라우저 탭과 메뉴에 표시되고, 배포 모드에서는 런타임 값이 우선하는지 검사한다. |
| 운영 Compose의 분리 배포 | 아키텍처 문서는 프론트의 `API_BASE_URL` 설정을 안내한다. 시험값을 전달해 Compose 설정을 렌더링하니 frontend 서비스 환경에 해당 키가 없었다. 기본 동일 출처 구성은 영향을 받지 않는다. | 분리 배포를 지원할 경우 운영 Compose와 예시 파일에 변수를 연결하고, 별도 호스트에서 쿠키를 포함한 갱신까지 검증한다. |
| 로컬 Compose의 토큰 재사용 유예 | `JWT_REFRESH_REUSE_GRACE=19s`로 두 Compose 설정을 렌더링했다. 운영 backend에는 `19s`가 전달됐고 로컬 backend에는 키가 없었다. `make up` 경로에서는 애플리케이션 기본값 10초가 적용된다. | 로컬 Compose와 예시에도 같은 변수를 연결하고 설정 검사에서 기본값과 재정의값을 확인한다. |

근거 파일은 [개발 환경 예시](../frontend/.env.example), [로컬 env.js](../frontend/public/env.js), [프론트 설정 우선순위](../frontend/src/shared/config/env.ts), [로컬 Compose](../docker-compose.yml), [운영 Compose](../docker-compose.prod.yml), [아키텍처 문서](ARCHITECTURE.md)다.

### 3. 중간 · 작은 화면에서 업무 메뉴가 사라짐

관리자·일반 사용자 메뉴는 한 곳에서 역할별로 잘 필터링한다. 다만 유일한 업무 내비게이션이 `hidden md:flex`인 사이드바 안에 있고 홈은 “왼쪽 메뉴에서 업무를 선택하세요”라고 안내한다. 작은 화면에서는 로그인 후 홈에서 관리 화면으로 이동할 메뉴가 없다. 기존 테스트는 링크와 권한을 검사하며 실제 화면 너비에 따른 표시 여부는 검사하지 않는다. [레이아웃](../frontend/src/layouts/AppLayout.tsx) · [홈](../frontend/src/features/home/HomePage.tsx) · [레이아웃 테스트](../frontend/src/layouts/AppLayout.test.tsx)

**수정 기준** — 같은 필터링 결과로 작은 화면용 메뉴를 제공하고 홈 안내도 맞춘다. 375px 너비에서 관리자가 사용자 관리로 이동하고, 일반 사용자에게는 관리자 링크가 표시되지 않으며, 키보드로 메뉴를 열고 닫을 수 있어야 한다. 이 항목은 소스 점검 결과다.

### 4. 중간 · 폐쇄망 이미지 준비 명령과 개발 기동 안내 수정

폐쇄망 가이드의 `docker pull` 한 줄에 이미지가 여러 개 있다. 문서와 같이 둘 이상의 이미지명을 전달하면 Docker CLI가 인자 수 오류로 종료한다. 이미지마다 한 번씩 pull한 뒤 기존의 단일 `docker save`로 묶도록 고친다. FDE 체크리스트의 `make db && make be && make fe` 역시 `make be`가 포그라운드에서 실행되어 프론트 단계에 도달하지 않는다. README의 서비스별 개발 절차에 맞춰 백엔드와 프론트를 별도 터미널에서 실행하도록 적는다. [폐쇄망 가이드](AIRGAP.md) · [FDE 체크리스트](FDE-CHECKLIST.md) · [Makefile](../Makefile)

### 5. 문서 보완 · 인증 설명의 보장 범위 명시

| 현재 설명 | 소스에 맞게 바꿀 내용 |
|---|---|
| README의 “없는 계정도 같은 응답 시간” | 없는 계정도 더미 해시에 대해 bcrypt 비교를 1회 수행한다고 적는다. 실제 응답 시간에는 DB 조회·실패 횟수 갱신 등 서로 다른 작업이 포함된다. [로그인 구현](../backend/src/main/java/com/project/template/auth/AuthService.java) |
| 아키텍처 문서의 “기존 refresh 삭제” | 회전하면 기존 토큰의 만료를 유예 시간 이내로 앞당긴다. 만료 뒤 요청은 거부되고 정리 스케줄러가 레코드를 삭제한다. README와 배포 가이드에 적힌 기본값은 10초다. [토큰 엔티티](../backend/src/main/java/com/project/template/auth/RefreshToken.java) · [정리 스케줄러](../backend/src/main/java/com/project/template/auth/RefreshTokenCleanupScheduler.java) |
| 아키텍처 문서의 OIDC 연동 시 역할 클레임만 맞추면 된다는 설명 | 현재 `sub`는 로그인 ID이고 숫자 `uid`는 내부 사용자 ID다. 외부 계정과 내부 사용자를 연결하는 방법까지 안내하고, 연동 후 내 정보 조회와 소유자 권한 판정을 확인하도록 한다. [토큰 발급](../backend/src/main/java/com/project/template/security/JwtTokenProvider.java) · [사용자 식별](../backend/src/main/java/com/project/template/security/SecurityUtils.java) |

## 확인 범위

README에 적힌 HTTPS 프록시 처리, 배치 중복 실행 방지, 파일 메타데이터 저장 실패 시 파일 정리는 현재 구현에서 확인했다. [nginx 전달 헤더](../frontend/nginx/default.conf.template) · [배치 실행 등록](../backend/src/main/java/com/project/template/batch/BatchJobRunner.java) · [파일 업로드](../backend/src/main/java/com/project/template/common/file/FileController.java)

기존 초기화 검사 24개와 운영 Compose 설정 검사 17개가 모두 통과했다. 별도로 임시 복제본에서 초기화 오류를 재현하고, 프론트 설정 평가, Compose 설정 렌더링, Docker CLI 인자 검사를 수행했다. 전체 애플리케이션 빌드, 실브라우저 점검, 운영 배포는 이번 검증 범위에서 제외했다. 신규 기능의 도입 순서와 인수 조건은 [추가 기능 제안](FEATURE-PROPOSALS.md)에 정리했다.
