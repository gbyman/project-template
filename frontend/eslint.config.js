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
    },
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
