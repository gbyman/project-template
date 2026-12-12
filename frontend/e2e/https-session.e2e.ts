import { expect, test, type Response } from '@playwright/test'

test('restores an admin session after reloading over HTTPS and clears it on logout', async ({
  baseURL,
  context,
  page,
}) => {
  const password = process.env.HTTPS_TEST_PASSWORD
  if (!baseURL || !password) {
    throw new Error('Run ./scripts/test-https-browser.sh to start the HTTPS test stack.')
  }
  const origin = new URL(baseURL)
  expect(origin.protocol).toBe('https:')
  expect(origin.port, 'use a non-default public HTTPS port').not.toBe('')

  const protectedPage = new URL('/admin/users', origin).href
  const loginPage = new URL('/login', origin).href
  const refreshUrl = new URL('/api/auth/refresh', origin).href
  const adminHeading = page.getByRole('heading', { name: '사용자 관리', exact: true })
  const adminRow = page.getByRole('cell', { name: 'https-smoke-admin', exact: true })
  const loginButton = page.getByRole('button', { name: '로그인', exact: true })

  const authResponse = (path: string) => {
    const url = new URL(path, origin).href
    return page.waitForResponse((response: Response) => response.url() === url && response.request().method() === 'POST')
  }

  await test.step('Log in over HTTPS and open the protected administrator page', async () => {
    await page.goto(protectedPage)
    await expect(page).toHaveURL(loginPage)
    await page.getByLabel('아이디', { exact: true }).fill('https-smoke-admin')
    await page.getByLabel('비밀번호', { exact: true }).fill(password)

    const [response] = await Promise.all([authResponse('/api/auth/login'), loginButton.click()])
    expect(response.status(), 'HTTPS login response').toBe(200)
    expect(await response.request().headerValue('origin')).toBe(origin.origin)
    await expect(page).toHaveURL(protectedPage)
    await expect(adminHeading).toBeVisible()
    await expect(adminRow).toBeVisible()
  })

  await test.step('Store a Secure refresh cookie and restore the session after reload', async () => {
    const before = (await context.cookies(refreshUrl)).find((cookie) => cookie.name === 'refresh_token')
    expect(before && { secure: before.secure, httpOnly: before.httpOnly, sameSite: before.sameSite }).toEqual({
      secure: true,
      httpOnly: true,
      sameSite: 'Strict',
    })

    const [response] = await Promise.all([authResponse('/api/auth/refresh'), page.reload()])
    expect(response.status(), 'refresh response after reload').toBe(200)
    await expect(page).toHaveURL(protectedPage)
    await expect(adminHeading).toBeVisible()
    await expect(adminRow).toBeVisible()

    const after = (await context.cookies(refreshUrl)).find((cookie) => cookie.name === 'refresh_token')
    expect(Boolean(after && after.value !== before?.value), 'refresh cookie rotates').toBe(true)
  })

  await test.step('Log out and require login again on the protected route', async () => {
    const [response] = await Promise.all([
      authResponse('/api/auth/logout'),
      page.getByRole('button', { name: '로그아웃', exact: true }).click(),
    ])
    expect(response.status(), 'logout response').toBe(200)
    await expect(page).toHaveURL(loginPage)
    expect((await context.cookies(refreshUrl)).some((cookie) => cookie.name === 'refresh_token')).toBe(false)

    await page.goto(protectedPage)
    await expect(page).toHaveURL(loginPage)
    await expect(loginButton).toBeVisible()
    await expect(adminHeading).toHaveCount(0)
  })
})
