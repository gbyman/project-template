import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: './e2e',
  testMatch: '**/*.e2e.ts',
  reporter: [['list', { printSteps: true }]],
  timeout: 60_000,
  use: {
    browserName: 'chromium',
    baseURL: process.env.HTTPS_TEST_URL,
    ignoreHTTPSErrors: true, // 테스트에서 생성한 임시 자체 서명 인증서
  },
})
