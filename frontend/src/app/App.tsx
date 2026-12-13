import { useEffect } from 'react'
import { QueryClientProvider } from '@tanstack/react-query'
import { ReactQueryDevtools } from '@tanstack/react-query-devtools'
import { RouterProvider } from 'react-router/dom'
import { Toaster } from 'sonner'
import { useAuthStore } from '@/shared/auth/authStore'
import { subscribeAuthSync } from '@/shared/auth/authSync'
import { ErrorBoundary } from '@/shared/components/ErrorBoundary'
import { env } from '@/shared/config/env'
import { restoreSession } from '@/features/auth/api'
import { queryClient } from './queryClient'
import { router } from './router'

export default function App() {
  useEffect(() => {
    document.title = env.appTitle
    void restoreSession() // 새로고침 시 refresh cookie 로 로그인 상태 복구

    return subscribeAuthSync({
      onLogout: () => {
        useAuthStore.getState().clear({ loggedOut: true })
        queryClient.clear()
      },
      onUserChanged: (userId) => {
        const currentUser = useAuthStore.getState().user
        if (currentUser?.id !== userId) {
          queryClient.clear()
          void restoreSession()
        }
      },
    })
  }, [])

  return (
    <ErrorBoundary>
      <QueryClientProvider client={queryClient}>
        <RouterProvider router={router} />
        <Toaster position="top-right" richColors closeButton />
        {env.isDev && <ReactQueryDevtools initialIsOpen={false} />}
      </QueryClientProvider>
    </ErrorBoundary>
  )
}
