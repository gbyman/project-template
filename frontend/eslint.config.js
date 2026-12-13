import js from '@eslint/js'
import { defineConfig, globalIgnores } from 'eslint/config'
import reactHooks from 'eslint-plugin-react-hooks'
import reactRefresh from 'eslint-plugin-react-refresh'
import globals from 'globals'
import tseslint from 'typescript-eslint'

export default defineConfig([
  globalIgnores(['dist', 'src/shared/api/schema.d.ts']),
  {
    extends: [js.configs.recommended, tseslint.configs.recommended, reactHooks.configs.flat.recommended],
    files: ['**/*.{ts,tsx}'],
    languageOptions: {
      ecmaVersion: 2022,
      globals: globals.browser,
    },
    plugins: {
      'react-refresh': reactRefresh,
    },
    rules: {
      'react-refresh/only-export-components': ['warn', { allowConstantExport: true }],
      '@typescript-eslint/no-unused-vars': ['error', { argsIgnorePattern: '^_', varsIgnorePattern: '^_' }],
      // 이 규칙은 shared·features 계층 블록이 다시 정의하므로 그 계층에는 적용되지 않는다 (RouterProvider 는 app 계층에서만 쓴다)
      'no-restricted-imports': [
        'error',
        {
          paths: [
            {
              name: 'react-router',
              importNames: ['RouterProvider'],
              message: "브라우저 앱은 flushSync 가 연결된 'react-router/dom' 의 RouterProvider 를 쓴다.",
            },
          ],
        },
      ],
    },
  },
  {
    // 사용 중단(@deprecated) API 금지 - 라이브러리를 올릴 때 새로 사용 중단된 API 도 여기서 걸린다 (타입 정보 필요)
    files: ['src/**/*.{ts,tsx}'],
    languageOptions: {
      parserOptions: { projectService: true, tsconfigRootDir: import.meta.dirname },
    },
    rules: { '@typescript-eslint/no-deprecated': 'error' },
  },
  {
    // shadcn 스타일 ui 컴포넌트는 variants 등을 함께 export 한다
    // router · feature 의 index.tsx(라우트·메뉴 묶음) · page 헬퍼는 lazy 페이지 선언용 설정 파일
    files: ['src/shared/ui/**/*.tsx', 'src/shared/components/page.tsx', 'src/app/router.tsx', 'src/features/*/index.tsx'],
    rules: { 'react-refresh/only-export-components': 'off' },
  },
  {
    // 계층 경계: shared 는 상위 계층(app·layouts·features)을 참조하지 않는다
    files: ['src/shared/**/*.{ts,tsx}'],
    ignores: ['**/*.test.{ts,tsx}'],
    rules: {
      'no-restricted-imports': [
        'error',
        {
          patterns: [
            {
              group: ['@/app/*', '@/layouts/*', '@/features/*'],
              message: 'shared 계층은 app/layouts/features 를 참조할 수 없습니다.',
            },
          ],
        },
      ],
    },
  },
  {
    // 계층 경계: features 는 app·layouts 를 참조하지 않는다
    files: ['src/features/**/*.{ts,tsx}'],
    ignores: ['**/*.test.{ts,tsx}'],
    rules: {
      'no-restricted-imports': [
        'error',
        {
          patterns: [
            {
              group: ['@/app/*', '@/layouts/*'],
              message: 'features 계층은 app/layouts 를 참조할 수 없습니다. 공통 모듈은 shared 로 옮기세요.',
            },
          ],
        },
      ],
    },
  },
])
