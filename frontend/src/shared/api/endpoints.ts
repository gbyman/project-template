/**
 * 백엔드 API 엔드포인트 단일 진입점.
 *
 * - 소·중규모에서는 이 파일에서 도메인별 네임스페이스로 한눈에 관리한다.
 * - 도메인이 커지면 도메인 블록만 별도 파일로 분리해 여기서 조합하면 호출부를 바꾸지 않고 확장할 수 있다.
 * - 동적 경로 세그먼트는 encodeURIComponent 를 내장한 함수로 정의한다.
 */
const encode = encodeURIComponent

export const API = {
  auth: {
    login: '/api/auth/login',
    logout: '/api/auth/logout',
    refresh: '/api/auth/refresh',
    me: '/api/auth/me',
    password: '/api/auth/password',
  },

  files: {
    upload: '/api/files',
    download: (id: number) => `/api/files/${id}`,
  },

  admin: {
    users: {
      list: '/api/admin/users',
      create: '/api/admin/users',
      excel: '/api/admin/users/excel',
      resetPassword: (loginId: string) => `/api/admin/users/${encode(loginId)}/reset-password`,
      action: (loginId: string, action: 'disable' | 'enable' | 'unlock') =>
        `/api/admin/users/${encode(loginId)}/${action}`,
      role: (loginId: string) => `/api/admin/users/${encode(loginId)}/role`,
    },
    batch: {
      jobs: '/api/admin/batch/jobs',
      jobNames: '/api/admin/batch/job-names',
      executions: '/api/admin/batch/executions',
      execution: (id: number) => `/api/admin/batch/executions/${id}`,
      runAsync: (name: string) => `/api/admin/batch/${encode(name)}/async`,
      recover: (id: number) => `/api/admin/batch/executions/${id}/recover`,
    },
    auditLogs: {
      list: '/api/admin/audit-logs',
      verify: '/api/admin/audit-logs/verify',
    },
  },

  // >>> sample
  sample: {
    notices: {
      list: '/api/notices',
      create: '/api/notices',
      detail: (id: number) => `/api/notices/${id}`,
      update: (id: number) => `/api/notices/${id}`,
      delete: (id: number) => `/api/notices/${id}`,
      stats: '/api/notices/stats',
      excel: '/api/notices/excel',
    },
    assistant: {
      chat: '/api/assistant/chat',
    },
  },
  // <<< sample
} as const
