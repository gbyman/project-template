import { describe, expect, it } from 'vitest'
import { API } from './endpoints'

describe('API endpoints', () => {
  it('exposes auth, file, and admin static paths', () => {
    expect(API.auth.login).toBe('/api/auth/login')
    expect(API.auth.refresh).toBe('/api/auth/refresh')
    expect(API.files.upload).toBe('/api/files')
    expect(API.admin.users.list).toBe('/api/admin/users')
    expect(API.admin.batch.jobs).toBe('/api/admin/batch/jobs')
    expect(API.admin.auditLogs.verify).toBe('/api/admin/audit-logs/verify')
  })

  it('encodes dynamic path segments safely', () => {
    expect(API.files.download(42)).toBe('/api/files/42')
    expect(API.admin.users.resetPassword('user/1')).toBe('/api/admin/users/user%2F1/reset-password')
    expect(API.admin.users.action('a b', 'disable')).toBe('/api/admin/users/a%20b/disable')
    expect(API.admin.users.role('kim.01')).toBe('/api/admin/users/kim.01/role')
    expect(API.admin.batch.runAsync('job/name')).toBe('/api/admin/batch/job%2Fname/async')
    expect(API.admin.batch.recover(7)).toBe('/api/admin/batch/executions/7/recover')
  })

  // >>> sample
  it('exposes sample notice and assistant paths', () => {
    expect(API.sample.notices.list).toBe('/api/notices')
    expect(API.sample.notices.detail(12)).toBe('/api/notices/12')
    expect(API.sample.assistant.chat).toBe('/api/assistant/chat')
  })
  // <<< sample
})
