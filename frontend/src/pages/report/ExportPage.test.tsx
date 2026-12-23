// Test 14 của spec báo cáo: màn Xuất báo cáo (mục 8). Đổi loại báo cáo thì đổi Form lọc; Phiếu đã duyệt thiếu khoảng
// ngày thì không gọi xem trước; từ 5 dòng trở xuống thì không ghi "5 dòng đầu"; chọn PDF khi trên 2.000 dòng thì nút
// Xuất khóa kèm cảnh báo; xuất thì nút hiện "Đang tạo file…", xong hiện tên file; lỗi hiện câu của backend. vi.mock
// thay các hàm gọi API, lưu file bằng hàm giả; ngày hôm nay cố định ở 19/10/2026 (chỉ giả Date, hẹn giờ 0,4 giây của
// phần xem trước vẫn chạy thật).
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { App as AntApp } from 'antd'
import { AxiosError, AxiosHeaders } from 'axios'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { saveFile } from '../../components/fileSave.ts'
import { clickTwiceQuickly } from '../../testing/clickTwiceQuickly.ts'
import { CurrentUserContext, type CurrentUser } from '../auth/currentUser.ts'
import { fetchBranches } from '../catalog/branchApi.ts'
import type { DownloadedFile } from '../importbatch/importApi.ts'
import ExportPage from './ExportPage.tsx'
import { exportReport, fetchReportPreview, fetchReportReviewers, type ReportPreview } from './reportApi.ts'

vi.mock('./reportApi.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('./reportApi.ts')>()
  return { ...original, fetchReportPreview: vi.fn(), fetchReportReviewers: vi.fn(), exportReport: vi.fn() }
})

vi.mock('../catalog/branchApi.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('../catalog/branchApi.ts')>()
  return { ...original, fetchBranches: vi.fn() }
})

vi.mock('../catalog/accountTypeApi.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('../catalog/accountTypeApi.ts')>()
  return { ...original, fetchAccountTypes: vi.fn().mockResolvedValue([]) }
})

vi.mock('../../components/fileSave.ts', () => ({ saveFile: vi.fn() }))

const CURRENT_USER: CurrentUser = {
  keycloakId: '5b30439a-4e15-42ac-bf7d-c4e8dba67784',
  fullName: 'Nguyễn Thị Lan',
  email: 'lan.nt@nhdemo.local',
  roles: ['MAKER'],
  branch: { id: 4, code: 'CN-TP', name: 'Chi nhánh Tân Phú' },
}

const ACCOUNT_FILTER = { statuses: [], branchId: 4, openedFrom: null, openedTo: null, groupBy: 'STATUS' }

const ACCOUNT_PREVIEW: ReportPreview = {
  total: 724,
  rows: [
    {
      accountNumber: '1024118603',
      customerName: 'Huỳnh Văn Tài',
      accountTypeName: 'Thanh toán cá nhân',
      status: 'ACTIVE',
      branchName: 'Chi nhánh Tân Phú',
      openedAt: '2024-01-10',
    },
  ],
}

const PDF_LIMIT_MESSAGE = 'Báo cáo có 2.345 dòng. PDF tối đa 2.000 dòng, hãy chọn Excel hoặc thu hẹp bộ lọc'

function renderPage() {
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <AntApp>
        <CurrentUserContext.Provider value={CURRENT_USER}>
          <ExportPage />
        </CurrentUserContext.Provider>
      </AntApp>
    </QueryClientProvider>,
  )
}

function exportButton() {
  return screen.getByRole('button', { name: /Xuất báo cáo/ })
}

/** Lỗi axios như backend trả, thân lỗi đã đọc ra JSON (exportReport làm việc này với thân lỗi Blob). */
function axiosError(status: number, message: string) {
  const headers = new AxiosHeaders()
  return new AxiosError('Request failed', 'ERR_BAD_REQUEST', { headers }, null, {
    status,
    statusText: 'Error',
    headers: {},
    config: { headers },
    data: { status, message, fieldErrors: [] },
  })
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-10-19T03:00:00Z'))
  vi.mocked(fetchReportPreview).mockReset().mockResolvedValue(ACCOUNT_PREVIEW)
  vi.mocked(fetchReportReviewers).mockReset().mockResolvedValue([
    { id: 11, fullName: 'Trần Minh Khoa', branchName: 'Chi nhánh Tân Phú' },
  ])
  vi.mocked(exportReport).mockReset()
  vi.mocked(fetchBranches).mockReset().mockResolvedValue([
    { id: 4, code: 'CN-TP', name: 'Chi nhánh Tân Phú', address: 'Địa chỉ', phone: '02838000000', employeeCount: 5,
      accountCount: 724 },
  ])
  vi.mocked(saveFile).mockReset()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('Màn Xuất báo cáo', () => {
  it('Mở màn thì xem trước Danh sách tài khoản của chi nhánh mình, kèm số dòng ước tính', async () => {
    // Chuẩn bị, chạy
    renderPage()

    // Kiểm tra kết quả
    expect(await screen.findByText('5 dòng đầu · ước tính 724 dòng')).toBeInTheDocument()
    expect(screen.getByText('Huỳnh Văn Tài')).toBeInTheDocument()
    expect(screen.getByTitle('Chi nhánh Tân Phú')).toBeInTheDocument()
    expect(fetchReportPreview).toHaveBeenCalledTimes(1)
    expect(fetchReportPreview).toHaveBeenCalledWith({ type: 'ACCOUNTS', filter: ACCOUNT_FILTER })
  })

  it('Đổi bộ lọc thì đợi 0,4 giây rồi mới xem trước lại', async () => {
    // Chuẩn bị
    renderPage()
    await screen.findByText('5 dòng đầu · ước tính 724 dòng')

    // Chạy
    fireEvent.click(screen.getByRole('radio', { name: 'Chi nhánh' }))

    // Kiểm tra kết quả: chưa gọi ngay, gọi 1 lần sau khi hết hẹn giờ
    expect(fetchReportPreview).toHaveBeenCalledTimes(1)
    await waitFor(() => expect(fetchReportPreview).toHaveBeenCalledTimes(2))
    expect(fetchReportPreview).toHaveBeenLastCalledWith({
      type: 'ACCOUNTS',
      filter: { ...ACCOUNT_FILTER, groupBy: 'BRANCH' },
    })
  })

  it('Từ 5 dòng trở xuống thì không ghi "5 dòng đầu"; không có dòng nào thì ghi rõ', async () => {
    // Chuẩn bị: lần xem trước đầu có 1 dòng, lần sau không có dòng nào
    vi.mocked(fetchReportPreview)
      .mockResolvedValueOnce({ ...ACCOUNT_PREVIEW, total: 1 })
      .mockResolvedValue({ rows: [], total: 0 })
    renderPage()
    expect(await screen.findByText('Ước tính 1 dòng')).toBeInTheDocument()

    // Chạy
    fireEvent.click(screen.getByRole('radio', { name: 'Chi nhánh' }))

    // Kiểm tra kết quả
    expect(await screen.findByText('Không có dòng nào')).toBeInTheDocument()
    expect(screen.queryByText(/5 dòng đầu/)).not.toBeInTheDocument()
  })

  it('Đổi loại báo cáo thì đổi Form lọc và xem trước báo cáo mới', async () => {
    // Chuẩn bị
    renderPage()
    await screen.findByText('5 dòng đầu · ước tính 724 dòng')
    vi.mocked(fetchReportPreview).mockResolvedValue({ total: 86, rows: [] })

    // Chạy
    fireEvent.click(screen.getByRole('radio', { name: /Tài khoản ngủ đông/ }))

    // Kiểm tra kết quả
    expect(screen.getByText('Chuyển ngủ đông trong khoảng')).toBeInTheDocument()
    expect(screen.getByText('Loại tài khoản')).toBeInTheDocument()
    expect(screen.queryByText('Nhóm theo')).not.toBeInTheDocument()
    expect(screen.getByRole('columnheader', { name: 'Giao dịch gần nhất' })).toBeInTheDocument()
    expect(await screen.findByText('5 dòng đầu · ước tính 86 dòng')).toBeInTheDocument()
    expect(fetchReportPreview).toHaveBeenLastCalledWith({
      type: 'DORMANT_ACCOUNTS',
      filter: { branchId: 4, accountTypeId: null, dormantFrom: null, dormantTo: null },
    })
  })

  it('Phiếu đã duyệt mặc định 30 ngày gần nhất; xóa khoảng ngày thì báo thiếu, không xem trước, khóa nút Xuất',
    async () => {
      // Chuẩn bị
      renderPage()
      await screen.findByText('5 dòng đầu · ước tính 724 dòng')
      fireEvent.click(screen.getByRole('radio', { name: /Phiếu đã duyệt/ }))
      await waitFor(() =>
        expect(fetchReportPreview).toHaveBeenLastCalledWith({
          type: 'APPROVED_TICKETS',
          filter: { reviewedFrom: '2026-09-20', reviewedTo: '2026-10-19', type: null, reviewerId: null },
        }),
      )
      const callCount = vi.mocked(fetchReportPreview).mock.calls.length

      // Chạy
      fireEvent.click(document.querySelector('.ant-picker-clear') as HTMLElement)

      // Kiểm tra kết quả
      expect(await screen.findByText('Chọn khoảng ngày duyệt')).toBeInTheDocument()
      expect(exportButton()).toBeDisabled()
      await act(() => new Promise((resolve) => window.setTimeout(resolve, 600)))
      expect(fetchReportPreview).toHaveBeenCalledTimes(callCount)
    })

  it('Chọn PDF khi trên 2.000 dòng thì khóa nút Xuất kèm cảnh báo; chọn lại Excel thì mở', async () => {
    // Chuẩn bị
    vi.mocked(fetchReportPreview).mockResolvedValue({ ...ACCOUNT_PREVIEW, total: 2345 })
    renderPage()
    await screen.findByText('5 dòng đầu · ước tính 2.345 dòng')

    // Chạy
    fireEvent.click(screen.getByRole('radio', { name: /PDF/ }))

    // Kiểm tra kết quả
    expect(screen.getByText(PDF_LIMIT_MESSAGE)).toBeInTheDocument()
    expect(exportButton()).toBeDisabled()
    fireEvent.click(screen.getByRole('radio', { name: /Excel/ }))
    expect(screen.queryByText(PDF_LIMIT_MESSAGE)).not.toBeInTheDocument()
    expect(exportButton()).toBeEnabled()
  })

  it('Xuất thì nút hiện Đang tạo file…, xong lưu file và hiện tên file', async () => {
    // Chuẩn bị
    let finish: (downloaded: DownloadedFile) => void = () => {}
    vi.mocked(exportReport).mockReturnValue(new Promise((resolve) => (finish = resolve)))
    renderPage()
    await screen.findByText('5 dòng đầu · ước tính 724 dòng')

    // Chạy
    fireEvent.click(exportButton())

    // Kiểm tra kết quả
    expect(await screen.findByRole('button', { name: /Đang tạo file…/ })).toBeInTheDocument()
    const file = new Blob(['xlsx'])
    await act(async () => finish({ file, fileName: 'tai-khoan_TanPhu_19102026.xlsx' }))
    expect(await screen.findByText('tai-khoan_TanPhu_19102026.xlsx')).toBeInTheDocument()
    expect(screen.getByText(/Đã tải/)).toBeInTheDocument()
    expect(saveFile).toHaveBeenCalledWith(file, 'tai-khoan_TanPhu_19102026.xlsx')
    expect(exportReport).toHaveBeenCalledWith({ type: 'ACCOUNTS', filter: ACCOUNT_FILTER }, 'XLSX')
    expect(exportButton()).toBeEnabled()
  })

  it('Bấm đúp nút Xuất thì chỉ tải một file', async () => {
    // Chuẩn bị: file trả về sau lần bấm thứ hai, trả ngay thì nút mở lại trước
    let finish: (downloaded: DownloadedFile) => void = () => {}
    vi.mocked(exportReport).mockReturnValue(new Promise((resolve) => (finish = resolve)))
    renderPage()
    await screen.findByText('5 dòng đầu · ước tính 724 dòng')

    // Chạy
    await clickTwiceQuickly(exportButton())
    await act(async () => finish({ file: new Blob(['xlsx']), fileName: 'tai-khoan_TanPhu_19102026.xlsx' }))

    // Kiểm tra kết quả
    expect(await screen.findByText('tai-khoan_TanPhu_19102026.xlsx')).toBeInTheDocument()
    expect(exportReport).toHaveBeenCalledTimes(1)
    expect(saveFile).toHaveBeenCalledTimes(1)
  })

  it('Xuất bị backend từ chối thì hiện câu của backend, không lưu file', async () => {
    // Chuẩn bị: lúc xem có 724 dòng, lúc xuất backend đếm lại được 2.001 dòng
    const backendMessage = 'Báo cáo có 2.001 dòng. PDF tối đa 2.000 dòng, hãy chọn Excel hoặc thu hẹp bộ lọc'
    vi.mocked(exportReport).mockRejectedValue(axiosError(400, backendMessage))
    renderPage()
    await screen.findByText('5 dòng đầu · ước tính 724 dòng')
    fireEvent.click(screen.getByRole('radio', { name: /PDF/ }))

    // Chạy
    fireEvent.click(exportButton())

    // Kiểm tra kết quả
    expect(await screen.findByText(backendMessage)).toBeInTheDocument()
    expect(exportReport).toHaveBeenCalledWith({ type: 'ACCOUNTS', filter: ACCOUNT_FILTER }, 'PDF')
    expect(saveFile).not.toHaveBeenCalled()
  })
})
