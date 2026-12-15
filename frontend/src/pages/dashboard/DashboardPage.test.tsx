// Test 11–17 (spec Tổng quan mục 8): khối theo role và thứ tự, link của từng khối, một API lỗi chỉ ảnh hưởng khối đó.
// vi.mock thay các hàm gọi API bằng hàm giả; người đang đăng nhập đặt sẵn qua CurrentUserContext. Bấm link thì
// LocationProbe ghi ra địa chỉ mới, để test kiểm tra link dẫn tới đâu.
import { fireEvent, render, screen, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { App as AntApp } from 'antd'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { CurrentUserContext, type AppRole, type CurrentUser } from '../auth/currentUser.ts'
import { fetchEmployees, type Employee } from '../employee/employeeApi.ts'
import DashboardPage from './DashboardPage.tsx'
import {
  fetchDashboardAccountStatus,
  fetchDashboardMyTickets,
  fetchDashboardPendingReview,
  type AccountStatusData,
  type MyTicketsData,
  type PendingReviewData,
  type RejectedTicket,
  type ReviewTicket,
} from './dashboardApi.ts'

vi.mock('./dashboardApi.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('./dashboardApi.ts')>()
  return {
    ...original,
    fetchDashboardPendingReview: vi.fn(),
    fetchDashboardMyTickets: vi.fn(),
    fetchDashboardAccountStatus: vi.fn(),
  }
})

vi.mock('../employee/employeeApi.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('../employee/employeeApi.ts')>()
  return { ...original, fetchEmployees: vi.fn() }
})

const LOAD_ERROR_TEXT = 'Không tải được dữ liệu. Vui lòng thử lại sau ít phút.'

function userWithRoles(roles: AppRole[]): CurrentUser {
  return {
    keycloakId: 'k-lan',
    fullName: 'Nguyễn Thị Lan',
    email: 'lan.nt@nhdemo.local',
    roles,
    branch: roles.includes('ADMIN') ? null : { id: 4, code: 'CN-TP', name: 'Chi nhánh Tân Phú' },
  }
}

function reviewTicket(id: number, waitingMinutes: number): ReviewTicket {
  return {
    id,
    code: `PYC-2026-00${id}`,
    type: 'PHONG_TOA',
    fromStatus: 'ACTIVE',
    newCustomer: false,
    accountNumber: '1029500000001',
    customerName: 'Phạm Văn Bình',
    batchFileName: null,
    batchRowCount: null,
    createdByName: 'Đỗ Thị Hoa',
    lastSubmittedAt: '2026-10-19T01:05:00Z',
    waitingMinutes,
  }
}

function rejectedTicket(id: number, type: RejectedTicket['type'], rejectReason: string): RejectedTicket {
  const isBatch = type === 'MO_TK_THEO_LO'
  return {
    id,
    code: `PYC-2026-00${id}`,
    type,
    fromStatus: null,
    newCustomer: !isBatch,
    accountNumber: null,
    customerName: isBatch ? null : 'Phạm Văn Bình',
    batchFileName: isBatch ? 'danh-sach.xlsx' : null,
    batchRowCount: isBatch ? 186 : null,
    lastSubmittedAt: '2026-10-19T01:05:00Z',
    rejectReason,
    reviewedByName: 'Trần Minh Khoa',
    reviewedAt: '2026-10-19T03:30:00Z',
  }
}

/** Khối 2: 3 phiếu chờ, 1 phiếu quá 24 giờ. */
const PENDING_REVIEW: PendingReviewData = {
  pendingCount: 3,
  overdueCount: 1,
  overdueTickets: [reviewTicket(31, 1700)],
  otherTickets: [reviewTicket(32, 45), reviewTicket(33, 10)],
}

/** Khối 1 và 4: 2 phiếu bị trả lại (1 phiếu lẻ, 1 phiếu lô), 1 phiếu đang chờ, 2 phiếu xong gần đây. */
const MY_TICKETS: MyTicketsData = {
  rejectedCount: 2,
  rejectedTickets: [
    rejectedTicket(21, 'MO_TAI_KHOAN', 'Ảnh CCCD mặt sau bị mờ'),
    rejectedTicket(22, 'MO_TK_THEO_LO', 'Dòng 3 trùng số CCCD'),
  ],
  waitingCount: 1,
  waitingTickets: [
    {
      ...reviewTicket(23, 1600),
      submitCount: 2,
      overdue: true,
    },
  ],
  recentDoneTickets: [
    { ...reviewTicket(24, 0), status: 'APPROVED', reviewedAt: '2026-10-19T04:00:00Z' },
    { ...reviewTicket(25, 0), status: 'COMPLETED', reviewedAt: '2026-10-18T04:00:00Z' },
  ],
}

/** Khối 6: tổng 1.520 tài khoản. */
const ACCOUNT_STATUS: AccountStatusData = {
  total: 1520,
  counts: [
    { status: 'PENDING_OPEN', count: 3 },
    { status: 'ACTIVE', count: 1234 },
    { status: 'BLOCKED', count: 12 },
    { status: 'DORMANT', count: 270 },
    { status: 'CLOSED', count: 1 },
  ],
}

function employee(id: number, fullName: string, roles: Employee['roles'], status: Employee['status']): Employee {
  return {
    id,
    keycloakId: `0a1b2c3d-0000-4000-8000-00000000000${id}`,
    fullName,
    email: `nv${id}@nhdemo.local`,
    branchId: null,
    branchName: null,
    roles,
    status,
    createdAt: `2026-10-1${id}T01:05:00Z`,
  }
}

/** Khối 5: 2 người Chờ cấp quyền; người đã khóa dù chưa có role không tính. */
const EMPLOYEES: Employee[] = [
  employee(1, 'Nguyễn Thị Lan', ['MAKER'], 'ACTIVE'),
  employee(2, 'Bắc Đẩu Thu', [], 'ACTIVE'),
  employee(3, 'Hà Minh Tú', [], 'ACTIVE'),
  employee(4, 'Vũ Văn Lâm', [], 'LOCKED'),
]

/** In ra đường dẫn và phần "?..." của địa chỉ đang mở. */
function LocationProbe() {
  const location = useLocation()
  return <div>{`${location.pathname}${location.search}`}</div>
}

function renderDashboard(roles: AppRole[]) {
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <AntApp>
        <CurrentUserContext.Provider value={userWithRoles(roles)}>
          <MemoryRouter initialEntries={['/']}>
            <Routes>
              <Route path="/" element={<DashboardPage />} />
              <Route path="*" element={<LocationProbe />} />
            </Routes>
          </MemoryRouter>
        </CurrentUserContext.Provider>
      </AntApp>
    </QueryClientProvider>,
  )
}

describe('Màn Tổng quan', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    vi.mocked(fetchDashboardPendingReview).mockResolvedValue(PENDING_REVIEW)
    vi.mocked(fetchDashboardMyTickets).mockResolvedValue(MY_TICKETS)
    vi.mocked(fetchDashboardAccountStatus).mockResolvedValue(ACCOUNT_STATUS)
    vi.mocked(fetchEmployees).mockResolvedValue(EMPLOYEES)
  })

  describe('Khối theo role (test 11)', () => {
    it('Giao dịch viên thấy khối 1, 3, 4, 6; không gọi API phiếu chờ duyệt', async () => {
      // Chuẩn bị, chạy
      renderDashboard(['MAKER'])

      // Kiểm tra kết quả
      expect(await screen.findByText('Phiếu bị trả lại, cần sửa')).toBeInTheDocument()
      expect(screen.getByText('Tạo phiếu nhanh')).toBeInTheDocument()
      expect(screen.getByText('Phiếu của tôi')).toBeInTheDocument()
      expect(await screen.findByText('Tài khoản theo trạng thái')).toBeInTheDocument()
      expect(fetchDashboardPendingReview).not.toHaveBeenCalled()
      expect(fetchEmployees).not.toHaveBeenCalled()
    })

    it('Kiểm soát viên thấy khối 2, 6; không gọi API phiếu của tôi', async () => {
      // Chuẩn bị, chạy
      renderDashboard(['CHECKER'])

      // Kiểm tra kết quả
      expect(await screen.findByText('3 phiếu đang chờ bạn duyệt')).toBeInTheDocument()
      expect(await screen.findByText('Tài khoản theo trạng thái')).toBeInTheDocument()
      expect(screen.queryByText('Tạo phiếu nhanh')).not.toBeInTheDocument()
      expect(screen.queryByText('Phiếu của tôi')).not.toBeInTheDocument()
      expect(fetchDashboardMyTickets).not.toHaveBeenCalled()
    })

    it('Admin chỉ thấy khối 5 và không gọi API nào của Tổng quan', async () => {
      // Chuẩn bị, chạy
      renderDashboard(['ADMIN'])

      // Kiểm tra kết quả
      expect(await screen.findByText('2 nhân viên chờ cấp quyền')).toBeInTheDocument()
      expect(screen.queryByText('Tài khoản theo trạng thái')).not.toBeInTheDocument()
      expect(fetchDashboardPendingReview).not.toHaveBeenCalled()
      expect(fetchDashboardMyTickets).not.toHaveBeenCalled()
      expect(fetchDashboardAccountStatus).not.toHaveBeenCalled()
    })

    it('Người giữ cả 2 role thấy khối 1, 2, 3, 4, 6 đúng thứ tự', async () => {
      // Chuẩn bị, chạy
      renderDashboard(['MAKER', 'CHECKER'])
      await screen.findByText('Phiếu bị trả lại, cần sửa')
      await screen.findByText('3 phiếu đang chờ bạn duyệt')
      await screen.findByText('Tài khoản theo trạng thái')

      // Kiểm tra kết quả: vị trí tiêu đề của các khối trong trang tăng dần
      const pageText = document.body.textContent ?? ''
      const positions = [
        'Phiếu bị trả lại, cần sửa',
        '3 phiếu đang chờ bạn duyệt',
        'Tạo phiếu nhanh',
        'Phiếu của tôi',
        'Tài khoản theo trạng thái',
      ].map((title) => pageText.indexOf(title))
      expect(positions.every((position) => position >= 0)).toBe(true)
      expect([...positions].sort((first, second) => first - second)).toEqual(positions)
    })
  })

  describe('Khối 1: phiếu bị trả lại (test 12)', () => {
    it('Không có phiếu Bị từ chối thì không hiện khối 1', async () => {
      // Chuẩn bị
      vi.mocked(fetchDashboardMyTickets).mockResolvedValue({ ...MY_TICKETS, rejectedCount: 0, rejectedTickets: [] })

      // Chạy
      renderDashboard(['MAKER'])

      // Kiểm tra kết quả
      expect(await screen.findByText('Phiếu của tôi')).toBeInTheDocument()
      expect(screen.queryByText('Phiếu bị trả lại, cần sửa')).not.toBeInTheDocument()
    })

    it('Giữ thứ tự backend trả; phiếu lẻ có nút Sửa và gửi lại, phiếu lô có nút Mở phiếu', async () => {
      // Chuẩn bị
      renderDashboard(['MAKER'])
      const firstReason = await screen.findByText('“Ảnh CCCD mặt sau bị mờ”')
      const secondReason = screen.getByText('“Dòng 3 trùng số CCCD”')

      // Kiểm tra thứ tự: lý do của phiếu 21 đứng trước phiếu 22
      expect(firstReason.compareDocumentPosition(secondReason) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
      expect(screen.getAllByRole('button', { name: 'Sửa và gửi lại' })).toHaveLength(1)

      // Chạy: bấm Sửa và gửi lại
      fireEvent.click(screen.getByRole('button', { name: 'Sửa và gửi lại' }))

      // Kiểm tra kết quả
      expect(await screen.findByText('/phieu/21/sua')).toBeInTheDocument()
    })

    it('Phiếu lô bị trả lại: ghi số khách, tên file; Mở phiếu dẫn tới chi tiết (spec import test 23)', async () => {
      // Chuẩn bị
      renderDashboard(['MAKER'])

      // Kiểm tra: phiếu lô ghi số khách và tên file thay cho họ tên khách
      expect(await screen.findByText(/186 khách · danh-sach\.xlsx/)).toBeInTheDocument()

      // Chạy
      fireEvent.click(screen.getByRole('button', { name: 'Mở phiếu' }))

      // Kiểm tra kết quả
      expect(await screen.findByText('/phieu/22')).toBeInTheDocument()
    })
  })

  describe('Khối 2: phiếu chờ duyệt (test 13)', () => {
    it('Duyệt từ phiếu cũ nhất mở màn Chờ duyệt', async () => {
      // Chuẩn bị
      renderDashboard(['CHECKER'])

      // Chạy
      fireEvent.click(await screen.findByRole('button', { name: 'Duyệt từ phiếu cũ nhất' }))

      // Kiểm tra kết quả
      expect(await screen.findByText('/phieu/cho-duyet')).toBeInTheDocument()
    })

    it('Mở để duyệt mở màn Chờ duyệt ở đúng phiếu đó', async () => {
      // Chuẩn bị
      renderDashboard(['CHECKER'])

      // Chạy
      fireEvent.click(await screen.findByRole('button', { name: 'Mở để duyệt' }))

      // Kiểm tra kết quả
      expect(await screen.findByText('/phieu/cho-duyet?phieu=31')).toBeInTheDocument()
    })

    it('Không còn phiếu chờ thì có câu báo, không có nút và không có danh sách', async () => {
      // Chuẩn bị
      vi.mocked(fetchDashboardPendingReview).mockResolvedValue({
        pendingCount: 0,
        overdueCount: 0,
        overdueTickets: [],
        otherTickets: [],
      })

      // Chạy
      renderDashboard(['CHECKER'])

      // Kiểm tra kết quả
      expect(await screen.findByText('Không có phiếu nào chờ bạn duyệt')).toBeInTheDocument()
      expect(screen.queryByRole('button', { name: 'Duyệt từ phiếu cũ nhất' })).not.toBeInTheDocument()
      expect(screen.queryByText('Xem tất cả phiếu chờ duyệt')).not.toBeInTheDocument()
    })

    it('Màu cảnh báo theo danh sách backend trả: chỉ phiếu quá 24 giờ có Tag vàng', async () => {
      // Chuẩn bị, chạy
      renderDashboard(['CHECKER'])

      // Kiểm tra kết quả: 1700 phút (phiếu quá hạn) có màu cảnh báo, 45 phút thì không
      const overdueTag = (await screen.findByText('1 ngày 4 giờ')).closest('.ant-tag')
      const otherTag = screen.getByText('45 phút').closest('.ant-tag')
      expect(overdueTag).toHaveClass('ant-tag-warning')
      expect(otherTag).not.toHaveClass('ant-tag-warning')
    })
  })

  it('Khối 3: 4 ô phiếu lẻ mở Tạo phiếu đúng loại, ô thứ 5 mở màn Import (test 14, spec import test 23)', async () => {
    // Chuẩn bị
    renderDashboard(['MAKER'])
    await screen.findByText('Tạo phiếu nhanh')

    // Kiểm tra kết quả: href của 5 link theo đúng thứ tự ô
    const titles = ['Mở tài khoản', 'Phong tỏa', 'Gỡ phong tỏa, Kích hoạt lại', 'Đóng tài khoản', 'Mở theo lô từ Excel']
    const links = titles.map((title) => screen.getByText(title).closest('a'))
    expect(links.map((link) => link?.getAttribute('href'))).toEqual([
      '/phieu/tao-moi?loai=MO_TAI_KHOAN',
      '/phieu/tao-moi?loai=PHONG_TOA',
      '/phieu/tao-moi?loai=GO_PHONG_TOA',
      '/phieu/tao-moi?loai=DONG_TAI_KHOAN',
      '/bao-cao/import',
    ])
  })

  it('Khối 6: số có dấu chấm ngăn hàng nghìn; bấm Ngủ đông mở màn Tài khoản đã lọc (test 15)', async () => {
    // Chuẩn bị
    renderDashboard(['CHECKER'])

    // Kiểm tra số
    expect(await screen.findByText('Tổng 1.520 tài khoản · bấm để mở danh sách đã lọc')).toBeInTheDocument()
    expect(screen.getByText('1.234')).toBeInTheDocument()

    // Chạy: bấm ô Ngủ đông
    fireEvent.click(screen.getByText('Ngủ đông'))

    // Kiểm tra kết quả
    expect(await screen.findByText('/tai-khoan?trang-thai=DORMANT')).toBeInTheDocument()
  })

  it('Một API lỗi thì chỉ khối đó báo lỗi, các khối khác vẫn hiện (test 16)', async () => {
    // Chuẩn bị
    vi.mocked(fetchDashboardAccountStatus).mockRejectedValue(new Error('Lỗi mạng'))

    // Chạy
    renderDashboard(['CHECKER'])

    // Kiểm tra kết quả
    expect(await screen.findByText(LOAD_ERROR_TEXT)).toBeInTheDocument()
    expect(screen.getAllByText(LOAD_ERROR_TEXT)).toHaveLength(1)
    expect(await screen.findByText('3 phiếu đang chờ bạn duyệt')).toBeInTheDocument()
  })

  it('Khối 5: số bằng số người Chờ cấp quyền, nút Gán role mở màn Nhân viên ở đúng người (test 17)', async () => {
    // Chuẩn bị: Tú (id 3) đăng ký sau Thu (id 2) nên đứng đầu bảng
    renderDashboard(['ADMIN'])
    expect(await screen.findByText('2 nhân viên chờ cấp quyền')).toBeInTheDocument()
    expect(screen.queryByText('Vũ Văn Lâm')).not.toBeInTheDocument()
    const firstRow = screen.getAllByRole('row')[1]
    expect(within(firstRow).getByText('Hà Minh Tú')).toBeInTheDocument()

    // Chạy
    fireEvent.click(within(firstRow).getByRole('link', { name: 'Gán role' }))

    // Kiểm tra kết quả
    expect(await screen.findByText('/nhan-vien?gan-role=3')).toBeInTheDocument()
  })
})