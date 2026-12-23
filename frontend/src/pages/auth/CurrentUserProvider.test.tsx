// Test 11 (spec auth mục 8): mở app mà /api/me trả 401 thì chuyển sang /oauth2/authorization/keycloak.
// vi.mock thay 2 hàm bằng hàm giả: fetchCurrentUser giả trả lỗi 401; redirectToLogin giả chỉ ghi lại là đã được gọi
// (jsdom không chuyển trang thật được). Các phần còn lại của 2 module giữ nguyên (importOriginal).
// Đã vào app rồi thì quay lại tab không gọi lại /api/me: gọi lại mà lỗi thì mất chữ đang gõ trên form.
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { focusManager, QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { App as AntApp } from 'antd'
import { AxiosError, AxiosHeaders, type AxiosResponse } from 'axios'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { redirectToLogin } from '../../api/httpClient.ts'
import CurrentUserProvider from './CurrentUserProvider.tsx'
import { fetchCurrentUser, type CurrentUser } from './currentUser.ts'

vi.mock('../../api/httpClient.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('../../api/httpClient.ts')>()
  return { ...original, redirectToLogin: vi.fn() }
})

vi.mock('./currentUser.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('./currentUser.ts')>()
  return { ...original, fetchCurrentUser: vi.fn() }
})

function unauthorizedError(): AxiosError {
  const response: AxiosResponse = {
    status: 401,
    statusText: 'Unauthorized',
    headers: {},
    config: { headers: new AxiosHeaders() },
    data: null,
  }
  return new AxiosError('Request failed with status code 401', 'ERR_BAD_REQUEST', undefined, undefined, response)
}

const LAN: CurrentUser = {
  keycloakId: 'k-lan',
  fullName: 'Nguyễn Thị Lan',
  email: 'lan.nt@nhdemo.local',
  roles: ['MAKER'],
  branch: null,
}

/** Người dùng sang tab khác rồi quay lại: TanStack Query gọi lại các API có dữ liệu đã cũ. */
async function leaveAndReturnToTab() {
  await act(async () => {
    focusManager.setFocused(false)
    focusManager.setFocused(true)
  })
}

describe('CurrentUserProvider', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('/api/me trả 401 thì chuyển trình duyệt sang trang đăng nhập của KeyCloak, không hiện nội dung app', async () => {
    // Chuẩn bị: chưa đăng nhập
    vi.mocked(fetchCurrentUser).mockRejectedValue(unauthorizedError())

    // Chạy
    render(
      <QueryClientProvider client={new QueryClient()}>
        <AntApp>
          <CurrentUserProvider>
            <div>Nội dung app</div>
          </CurrentUserProvider>
        </AntApp>
      </QueryClientProvider>,
    )

    // Kiểm tra kết quả
    await waitFor(() => expect(redirectToLogin).toHaveBeenCalled())
    expect(screen.queryByText('Nội dung app')).not.toBeInTheDocument()
  })

  it('Quay lại tab khi phiên vừa hết: không gọi lại /api/me, chữ đang gõ trên form vẫn còn', async () => {
    // Chuẩn bị: lần đầu vào được app, từ lần sau /api/me trả 401
    vi.mocked(fetchCurrentUser).mockResolvedValueOnce(LAN).mockRejectedValue(unauthorizedError())
    render(
      <QueryClientProvider client={new QueryClient()}>
        <AntApp>
          <CurrentUserProvider>
            <input aria-label="Lý do" />
          </CurrentUserProvider>
        </AntApp>
      </QueryClientProvider>,
    )
    fireEvent.change(await screen.findByRole('textbox', { name: 'Lý do' }), { target: { value: 'Khách báo mất thẻ' } })

    // Chạy
    await leaveAndReturnToTab()

    // Kiểm tra kết quả
    expect(screen.getByRole('textbox', { name: 'Lý do' })).toHaveValue('Khách báo mất thẻ')
    expect(fetchCurrentUser).toHaveBeenCalledTimes(1)
    expect(redirectToLogin).not.toHaveBeenCalled()
  })
})