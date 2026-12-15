// Test 21 của spec import: trang chi tiết phiếu với phiếu lô (mục 10.3). Nội dung lô thay nội dung yêu cầu và giấy tờ;
// ô tìm gọi API với q; người tạo thấy ô chọn và nút gửi lại khi phiếu Bị từ chối, người khác không thấy; duyệt mà API
// trả REJECTED (lô có dòng hỏng) thì báo cảnh báo và tải lại phiếu. vi.mock thay các hàm gọi API bằng hàm giả.
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { App as AntApp } from 'antd'
import { MemoryRouter, Route, Routes } from 'react-router'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { CurrentUserContext, type AppRole, type CurrentUser } from '../auth/currentUser.ts'
import {
  fetchImportBatch,
  fetchImportRows,
  resubmitImportBatch,
  type ImportBatch,
  type ImportRow,
  type ImportRowPage,
} from '../importbatch/importApi.ts'
import { approveTicket, fetchTicket, type TicketDetail } from './ticketApi.ts'
import TicketDetailPage from './TicketDetailPage.tsx'

vi.mock('./ticketApi.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('./ticketApi.ts')>()
  return { ...original, fetchTicket: vi.fn(), approveTicket: vi.fn() }
})

vi.mock('../importbatch/importApi.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('../importbatch/importApi.ts')>()
  return { ...original, fetchImportBatch: vi.fn(), fetchImportRows: vi.fn(), resubmitImportBatch: vi.fn() }
})

function viewer(roles: AppRole[]): CurrentUser {
  return {
    keycloakId: 'k-khoa',
    fullName: 'Trần Minh Khoa',
    email: 'khoa.tm@nhdemo.local',
    roles,
    branch: { id: 4, code: 'CN-TP', name: 'Chi nhánh Tân Phú' },
  }
}

const BATCH_TICKET: TicketDetail = {
  id: 42,
  code: 'PYC-2026-0042',
  type: 'MO_TK_THEO_LO',
  status: 'PENDING_APPROVAL',
  accountId: null,
  accountNumber: null,
  customerId: null,
  customerName: null,
  customerCccd: null,
  accountTypeName: null,
  fromStatus: null,
  toStatus: null,
  newCustomer: false,
  createdByName: 'Nguyễn Thị Lan',
  branchName: 'Chi nhánh Tân Phú',
  reviewedByName: null,
  reason: '',
  rejectReason: null,
  submitCount: 1,
  createdAt: '2026-10-19T03:22:00Z',
  lastSubmittedAt: '2026-10-19T03:22:00Z',
  attachments: [],
  history: [{ action: 'SUBMITTED', fromStatus: null, toStatus: 'PENDING_APPROVAL', actorName: 'Nguyễn Thị Lan',
    note: null, createdAt: '2026-10-19T03:22:00Z' }],
  canApprove: false,
  canReject: false,
  blockedReason: null,
  canEdit: false,
  canCancel: false,
  cancelForLockedCreator: false,
  importBatchId: 5,
  canResubmitBatch: false,
}

/** Người tạo xem phiếu lô Bị từ chối: được bỏ dòng rồi gửi lại, được hủy. */
const REJECTED_FOR_CREATOR: TicketDetail = {
  ...BATCH_TICKET,
  status: 'REJECTED',
  rejectReason: 'Dòng 3: CCCD đã có hồ sơ khách hàng',
  canCancel: true,
  canResubmitBatch: true,
}

const BATCH: ImportBatch = {
  id: 5,
  status: 'SUBMITTED',
  fileName: 'danh-sach.xlsx',
  totalRows: 200,
  checkedRows: 200,
  validRows: 186,
  errorRows: 14,
  creatorName: 'Nguyễn Thị Lan',
  createdAt: '2026-10-19T03:05:00Z',
  checkedAt: '2026-10-19T03:05:12Z',
  failureReason: null,
  ticketId: 42,
  ticketCode: 'PYC-2026-0042',
  ticketStatus: 'PENDING_APPROVAL',
  requestingUnit: 'Công ty ABC',
  rowCounts: { VALID: 186, ERROR: 14 },
  accountTypes: [
    { name: 'Thanh toán cá nhân', count: 120 },
    { name: 'Tiết kiệm không kỳ hạn', count: 66 },
  ],
}

function row(id: number, rowNumber: number, fullName: string): ImportRow {
  return {
    id,
    rowNumber,
    fullName,
    cccd: `0790****44${id}0`,
    dateOfBirth: '1996-02-14',
    accountTypeCode: 'TTCN',
    accountTypeName: 'Thanh toán cá nhân',
    result: 'VALID',
    errorReason: null,
    accountId: null,
    accountNumber: null,
  }
}

const ROWS: ImportRowPage = {
  items: [row(1, 2, 'Nguyễn Hoàng Nam'), row(2, 3, 'Trần Thị Mỹ Duyên')],
  total: 186,
  counts: { VALID: 186, ERROR: 14 },
}

function renderTicket(ticket: TicketDetail, roles: AppRole[] = ['MAKER']) {
  vi.mocked(fetchTicket).mockResolvedValue(ticket)
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <AntApp>
        <CurrentUserContext.Provider value={viewer(roles)}>
          <MemoryRouter initialEntries={[`/phieu/${ticket.id}`]}>
            <Routes>
              <Route path="/phieu/:id" element={<TicketDetailPage />} />
            </Routes>
          </MemoryRouter>
        </CurrentUserContext.Provider>
      </AntApp>
    </QueryClientProvider>,
  )
}

describe('TicketDetailPage với phiếu lô', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    vi.mocked(fetchImportBatch).mockResolvedValue(BATCH)
    vi.mocked(fetchImportRows).mockResolvedValue(ROWS)
  })

  it('Phiếu Chờ duyệt: Nội dung lô có số khách, đơn vị đề nghị, số khách theo loại; không có giấy tờ', async () => {
    // Chuẩn bị, chạy
    renderTicket(BATCH_TICKET)

    // Kiểm tra kết quả. Lần render đầu của trang trong file này chậm khi máy bận, nên chờ tới 5 giây.
    expect(await screen.findByText('Nội dung lô', {}, { timeout: 5000 })).toBeInTheDocument()
    expect(screen.getByText('186 khách hàng và 186 tài khoản')).toBeInTheDocument()
    expect(screen.getByText(/14 dòng lỗi đã loại khi kiểm tra/)).toBeInTheDocument()
    expect(screen.getByText('Công ty ABC')).toBeInTheDocument()
    expect(screen.getByText('Thanh toán cá nhân 120 · Tiết kiệm không kỳ hạn 66')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'danh-sach.xlsx' })).toBeInTheDocument()
    expect(await screen.findByText('Nguyễn Hoàng Nam', {}, { timeout: 5000 })).toBeInTheDocument()
    expect(screen.queryByText('Giấy tờ đính kèm')).not.toBeInTheDocument()
    expect(fetchImportRows).toHaveBeenCalledWith(5, 'TICKET', '', 1)
  })

  it('Ô tìm gọi API với q là chữ vừa gõ, về trang 1', async () => {
    // Chuẩn bị
    renderTicket(BATCH_TICKET)
    const searchInput = await screen.findByPlaceholderText('Tìm họ tên hoặc 4 số cuối CCCD')

    // Chạy
    fireEvent.change(searchInput, { target: { value: '4410' } })
    fireEvent.keyDown(searchInput, { key: 'Enter', code: 'Enter', keyCode: 13 })

    // Kiểm tra kết quả
    await waitFor(() => expect(fetchImportRows).toHaveBeenCalledWith(5, 'TICKET', '4410', 1))
  })

  it('Người tạo phiếu Bị từ chối: chọn dòng bỏ rồi gửi lại; xác nhận nhắc đưa người bị bỏ vào file mới', async () => {
    // Chuẩn bị
    vi.mocked(resubmitImportBatch).mockResolvedValue()
    renderTicket(REJECTED_FOR_CREATOR)
    await screen.findByText('Nguyễn Hoàng Nam')
    expect(screen.getByRole('button', { name: 'Gửi lại' })).toBeInTheDocument()

    // Chạy: chọn dòng của Nguyễn Hoàng Nam
    const namRow = screen.getByText('Nguyễn Hoàng Nam').closest('tr') as HTMLElement
    fireEvent.click(within(namRow).getByRole('checkbox'))
    fireEvent.click(await screen.findByRole('button', { name: 'Bỏ 1 dòng đã chọn và gửi lại' }))

    // Kiểm tra hộp xác nhận
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByText(/Bỏ 1 dòng khỏi phiếu, gửi lại 185 khách/)).toBeInTheDocument()
    expect(within(dialog).getByText(/Người bị bỏ đưa vào file mới/)).toBeInTheDocument()

    // Chạy: xác nhận
    fireEvent.click(within(dialog).getByRole('button', { name: 'Gửi lại' }))

    // Kiểm tra kết quả
    await waitFor(() => expect(resubmitImportBatch).toHaveBeenCalledWith(5, [1]))
    expect(await screen.findByText('Đã gửi lại phiếu PYC-2026-0042')).toBeInTheDocument()
  })

  it('Người khác xem phiếu lô Bị từ chối: không có ô chọn, không có nút gửi lại', async () => {
    // Chuẩn bị, chạy
    renderTicket({ ...REJECTED_FOR_CREATOR, canCancel: false, canResubmitBatch: false })
    await screen.findByText('Nguyễn Hoàng Nam')

    // Kiểm tra kết quả
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Gửi lại/ })).not.toBeInTheDocument()
    // Phiếu không còn Chờ duyệt thì bảng có cột Kết quả
    expect(screen.getAllByText('Hợp lệ').length).toBeGreaterThan(0)
  })

  it('Duyệt phiếu lô: xác nhận ghi số khách; API trả REJECTED thì báo câu của backend và tải lại phiếu', async () => {
    // Chuẩn bị
    vi.mocked(approveTicket).mockResolvedValue({
      status: 'REJECTED',
      message: 'Lô có 1 dòng hỏng, phiếu đã trả về người tạo',
    })
    renderTicket({ ...BATCH_TICKET, canApprove: true, canReject: true }, ['CHECKER'])

    // Chạy
    fireEvent.click(await screen.findByRole('button', { name: 'Duyệt' }))

    // Kiểm tra hộp xác nhận
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByText(
      'Tạo 186 khách hàng và 186 tài khoản Hoạt động. Hãy chắc bạn đã xem danh sách khách trong lô.',
    )).toBeInTheDocument()

    // Chạy: xác nhận
    fireEvent.click(within(dialog).getByRole('button', { name: 'Duyệt' }))

    // Kiểm tra kết quả
    expect(await screen.findByText('Lô có 1 dòng hỏng, phiếu đã trả về người tạo')).toBeInTheDocument()
    expect(approveTicket).toHaveBeenCalledWith(42)
    await waitFor(() => expect(fetchTicket).toHaveBeenCalledTimes(2))
  })
})
