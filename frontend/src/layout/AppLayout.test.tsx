// Khung chung ở màn hẹp (điện thoại): menu tự thu lại để nội dung đủ chỗ, mở bằng nút ở góc trái header, chọn một mục
// xong thì thu lại. Màn rộng thì menu luôn mở. matchMedia giả trả lời câu hỏi "màn có hẹp không" của AntD.
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { App as AntApp } from 'antd'
import { MemoryRouter, Route, Routes } from 'react-router'
import { describe, expect, it, vi } from 'vitest'
import { CurrentUserContext, type CurrentUser } from '../pages/auth/currentUser.ts'
import AppLayout from './AppLayout.tsx'

const LAN: CurrentUser = {
  keycloakId: 'k-lan',
  fullName: 'Nguyễn Thị Lan',
  email: 'lan.nt@nhdemo.local',
  roles: ['MAKER'],
  branch: { id: 4, code: 'CN-TP', name: 'Chi nhánh Tân Phú' },
}

function renderLayout(isNarrowScreen: boolean) {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: isNarrowScreen,
    media: query,
    onchange: null,
    addListener: () => {},
    removeListener: () => {},
    addEventListener: () => {},
    removeEventListener: () => {},
    dispatchEvent: () => false,
  }))
  render(
    <QueryClientProvider client={new QueryClient()}>
      <AntApp>
        <CurrentUserContext.Provider value={LAN}>
          <MemoryRouter initialEntries={['/khach-hang/63']}>
            <Routes>
              <Route element={<AppLayout />}>
                <Route path="/khach-hang/:id" element={<p>Chi tiết khách hàng</p>} />
                <Route path="/tai-khoan" element={<p>Danh sách tài khoản</p>} />
              </Route>
            </Routes>
          </MemoryRouter>
        </CurrentUserContext.Provider>
      </AntApp>
    </QueryClientProvider>,
  )
}

/** Khối menu bên trái; AntD thêm class -collapsed khi thu lại. */
function sider(): HTMLElement {
  return document.querySelector('aside') as HTMLElement
}

describe('AppLayout', () => {
  it('Màn rộng: menu mở, mục danh sách được tô sáng ở trang chi tiết', () => {
    // Chuẩn bị, chạy
    renderLayout(false)

    // Kiểm tra kết quả
    expect(sider()).not.toHaveClass('ant-layout-sider-collapsed')
    expect(screen.getByRole('menuitem', { name: /Khách hàng/ })).toHaveClass('ant-menu-item-selected')
  })

  it('Màn hẹp: menu thu lại; mở menu, chọn một mục thì sang trang đó và menu lại thu vào', async () => {
    // Chuẩn bị
    renderLayout(true)
    await waitFor(() => expect(sider()).toHaveClass('ant-layout-sider-collapsed'))

    // Chạy: bấm nút mở menu
    fireEvent.click(document.querySelector('.ant-layout-sider-zero-width-trigger') as HTMLElement)

    // Kiểm tra: menu mở
    await waitFor(() => expect(sider()).not.toHaveClass('ant-layout-sider-collapsed'))

    // Chạy: chọn mục Tài khoản
    fireEvent.click(screen.getByRole('menuitem', { name: /Tài khoản/ }))

    // Kiểm tra kết quả
    expect(await screen.findByText('Danh sách tài khoản')).toBeInTheDocument()
    await waitFor(() => expect(sider()).toHaveClass('ant-layout-sider-collapsed'))
  })
})
