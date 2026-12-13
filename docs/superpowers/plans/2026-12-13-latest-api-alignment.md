# 최신 API 정렬 (Context7 점검 결과)

기준: `main` 14ad9a8. Context7 MCP·설정 메타데이터·`no-deprecated` lint 로 찾은 사용 중단 API 정리.
각 항목은 테스트(또는 검사)를 먼저 실패시킨 뒤 고친다. major 업그레이드(POI 6, TanStack Table 9, TypeScript 7, jsdom 31, @types/node 26)는 범위 밖.

## Backend
- [x] B1 `server.forward-headers-strategy` → `server.request.header.forwarded.strategy` (Boot 4.2 사용 중단, 4.4 제거 예정). X-Forwarded-For 가 감사 기록 IP 로 남는 통합 테스트로 고정
- [x] B2 `server.error.include-*` → `spring.web.error.include-*` (Boot 4.0 부터 적용 안 됨)
- [x] B3 application*.yml 에 사용 중단 Spring 설정 키가 없는지 검사하는 테스트 (B1·B2 재발 방지)
- [x] B4 docs(DEPLOY.md) 의 설정 키 이름 갱신

## Frontend
- [x] F1 dialog 닫기 버튼 `focus:outline-none` → `outline-hidden` + 포커스 링 (Tailwind v4). `focusStyles.test.ts` 가 `focus:outline-none` 금지
- [x] F2 `tseslint.config` → `defineConfig` (eslint/config), react-hooks 는 `configs.flat.recommended`
- [x] F3 `RouterProvider` 를 `react-router/dom` 에서 import (lint `no-restricted-imports` 로 고정)
- [x] F4 zod `message` → `error`
- [x] F5 `FormEvent` → `SubmitEvent`
- [x] F6 테스트의 `fetchQuery` → `queryClient.query`
- [x] F7 `@typescript-eslint/no-deprecated` 를 lint 에 상시 적용 (F4~F6 재발 방지). 의도적 사용(execCommand·returnValue 호환 경로)은 이유를 단 disable 주석

## 버전 (patch·minor)
- [x] V1 springdoc 3.2.1 → 3.3.0 (OpenAPI 계약 `gen:api --check` 확인)
- [x] V2 Gradle wrapper 9.9.3 → 9.9.4 (`gradle wrapper` 로 생성, jar 체크섬 공식값 일치)
- [x] V3 @hookform/resolvers 7.0.15, lucide-react 1.91.0

## 검증
- [x] backend `./gradlew build` (통합 포함) - 412 통과, MySQL 전용 2 건너뜀
- [x] frontend typecheck·lint·test(324)·build
- [x] PR
