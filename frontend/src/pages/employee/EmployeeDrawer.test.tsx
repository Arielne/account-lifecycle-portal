// Drawer Gán role (CN-22): chặn Admin đi cùng Giao dịch viên, Kiểm soát viên; lưu chi nhánh xong mà gán role lỗi
// thì bấm Lưu lần nữa chỉ gán role, và bảng được tải lại. Drawer Thêm nhân viên: báo dưới ô khi họ tên, email có ký tự
// KeyCloak không nhận; bấm đúp nút tạo chỉ gửi một lần. vi.mock thay các hàm gọi API bằng hàm giả.
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { App as AntApp } from 'antd'
import { describe, expect, it, vi } from 'vitest'
import { clickTwiceQuickly } from '../../testing/clickTwiceQuickly.ts'
import type { Branch } from '../catalog/branchApi.ts'
import EmployeeDrawer from './EmployeeDrawer.tsx'
import {
  assignEmployeeRoles,
  createEmployee,
  EMPLOYEES_QUERY_KEY,
  updateEmployee,
  type Employee,
} from './employeeApi.ts'

vi.mock('./employeeApi.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('./employeeApi.ts')>()
  return { ...original, createEmployee: vi.fn(), updateEmployee: vi.fn(), assignEmployeeRoles: vi.fn() }
})

const THU: Employee = {
  id: 9,
  keycloakId: '0a1b2c3d-0000-4000-8000-0000000000d1',
  fullName: 'Bắc Đẩu Thu',
  email: 'thu.dangky@nhdemo.local',
  branchId: 4,
  branchName: 'Chi nhánh Tân Phú',
  roles: ['MAKER'],
  status: 'ACTIVE',
  createdAt: '2026-10-19T01:05:00Z',
}

function branch(id: number, name: string): Branch {
  return { id, code: `CN-${id}`, name, address: 'Địa chỉ giả', phone: '0280000000', employeeCount: 0, accountCount: 0 }
}

const BRANCHES = [branch(4, 'Chi nhánh Tân Phú'), branch(5, 'Chi nhánh Thủ Đức')]

/** Mở Drawer Gán role cho Thu; trả về QueryClient để kiểm tra bảng có được tải lại không. */
function renderAssignDrawer(onClose: () => void = vi.fn()) {
  vi.mocked(updateEmployee).mockReset()
  vi.mocked(assignEmployeeRoles).mockReset()
  const queryClient = new QueryClient()
  render(
    <QueryClientProvider client={queryClient}>
      <AntApp>
        <EmployeeDrawer mode="assign" employee={THU} branches={BRANCHES} onClose={onClose} />
      </AntApp>
    </QueryClientProvider>,
  )
  return queryClient
}

function clickSave() {
  fireEvent.click(screen.getByRole('button', { name: 'Lưu' }))
}

describe('EmployeeDrawer, chế độ Gán role', () => {
  it('Chọn Admin cùng Kiểm soát viên: báo lỗi dưới ô Role, không gọi API', async () => {
    // Chuẩn bị
    renderAssignDrawer()

    // Chạy: bỏ Giao dịch viên, chọn Kiểm soát viên và Admin
    fireEvent.click(screen.getByRole('checkbox', { name: /^Giao dịch viên/ }))
    fireEvent.click(screen.getByRole('checkbox', { name: /^Kiểm soát viên/ }))
    fireEvent.click(screen.getByRole('checkbox', { name: /^Admin/ }))
    clickSave()

    // Kiểm tra kết quả
    expect(await screen.findByText('Admin không giữ thêm role Giao dịch viên hoặc Kiểm soát viên')).toBeInTheDocument()
    expect(updateEmployee).not.toHaveBeenCalled()
    expect(assignEmployeeRoles).not.toHaveBeenCalled()
  })

  it('Đổi chi nhánh, gán role lỗi: tải lại bảng; bấm Lưu lần nữa chỉ gán role, không lưu lại chi nhánh', async () => {
    // Chuẩn bị: lưu chi nhánh được, gán role lỗi lần đầu, lần sau được
    const onClose = vi.fn()
    const queryClient = renderAssignDrawer(onClose)
    const invalidateSpy = vi.spyOn(queryClient, 'invalidateQueries')
    vi.mocked(updateEmployee).mockResolvedValue()
    vi.mocked(assignEmployeeRoles).mockRejectedValueOnce(new Error('KeyCloak lỗi')).mockResolvedValueOnce()
    fireEvent.mouseDown(screen.getByRole('combobox', { name: 'Chi nhánh làm việc' }))
    fireEvent.click(await screen.findByTitle('Chi nhánh Thủ Đức'))

    // Chạy: lần 1 lỗi ở bước gán role
    clickSave()
    await waitFor(() => expect(assignEmployeeRoles).toHaveBeenCalledTimes(1))
    await waitFor(() => expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: EMPLOYEES_QUERY_KEY }))
    // Chạy: lần 2
    clickSave()

    // Kiểm tra kết quả: chi nhánh chỉ lưu 1 lần, role gán 2 lần, lần 2 xong thì đóng Drawer
    await waitFor(() => expect(onClose).toHaveBeenCalled())
    expect(updateEmployee).toHaveBeenCalledTimes(1)
    expect(updateEmployee).toHaveBeenCalledWith(9, {
      fullName: 'Bắc Đẩu Thu',
      email: 'thu.dangky@nhdemo.local',
      branchId: 5,
    })
    expect(assignEmployeeRoles).toHaveBeenCalledTimes(2)
  })
})

describe('EmployeeDrawer, chế độ Thêm nhân viên', () => {
  function renderCreateDrawer(onClose: () => void) {
    vi.mocked(createEmployee).mockReset().mockResolvedValue()
    render(
      <QueryClientProvider client={new QueryClient()}>
        <AntApp>
          <EmployeeDrawer mode="create" employee={null} branches={BRANCHES} onClose={onClose} />
        </AntApp>
      </QueryClientProvider>,
    )
  }

  it('Bấm đúp nút Tạo và gửi mail: chỉ gọi API một lần', async () => {
    // Chuẩn bị: backend chưa trả lời ngay, để lần bấm sau tới khi lần đầu còn đang gửi
    const onClose = vi.fn()
    renderCreateDrawer(onClose)
    let finishCreating = () => {}
    vi.mocked(createEmployee).mockReturnValue(new Promise((resolve) => {
      finishCreating = resolve
    }))
    fireEvent.change(screen.getByRole('textbox', { name: 'Họ tên' }), { target: { value: 'Nguyễn Văn An' } })
    const emailInput = screen.getByRole('textbox', { name: 'Email công việc' })
    fireEvent.change(emailInput, { target: { value: 'an.nv@nhdemo.local' } })
    fireEvent.click(screen.getByRole('checkbox', { name: /^Admin/ }))

    // Chạy
    await clickTwiceQuickly(screen.getByRole('button', { name: 'Tạo và gửi mail' }))
    await waitFor(() => expect(createEmployee).toHaveBeenCalled())
    finishCreating()

    // Kiểm tra kết quả
    await waitFor(() => expect(onClose).toHaveBeenCalled())
    expect(createEmployee).toHaveBeenCalledTimes(1)
  })

  it('Họ tên, email có ký tự KeyCloak không nhận: báo dưới từng ô, không gọi API; sửa lại thì tạo được', async () => {
    // Chuẩn bị
    const onClose = vi.fn()
    renderCreateDrawer(onClose)
    const nameInput = screen.getByRole('textbox', { name: 'Họ tên' })
    const emailInput = screen.getByRole('textbox', { name: 'Email công việc' })

    // Chạy: họ tên có dấu ngoặc, email có dấu
    fireEvent.change(nameInput, { target: { value: 'Nguyễn Văn An (HN)' } })
    fireEvent.change(emailInput, { target: { value: 'tên.moi@nhdemo.local' } })
    fireEvent.click(screen.getByRole('checkbox', { name: /^Admin/ }))
    fireEvent.click(screen.getByRole('button', { name: 'Tạo và gửi mail' }))

    // Kiểm tra kết quả
    expect(await screen.findByText('Họ tên không được có dấu ngoặc, dấu / hoặc ký tự đặc biệt')).toBeInTheDocument()
    expect(await screen.findByText('Email không được có dấu hoặc ký tự lạ')).toBeInTheDocument()
    expect(createEmployee).not.toHaveBeenCalled()

    // Chạy, kiểm tra: họ tên có dấu tiếng Việt, dấu gạch nối, dấu nháy, dấu chấm vẫn được
    fireEvent.change(nameInput, { target: { value: "Nguyễn Thị-Minh D'An Jr." } })
    fireEvent.change(emailInput, { target: { value: 'ten.moi@nhdemo.local' } })
    fireEvent.click(screen.getByRole('button', { name: 'Tạo và gửi mail' }))
    await waitFor(() => expect(onClose).toHaveBeenCalled())
    expect(createEmployee).toHaveBeenCalledTimes(1)
  })
})
