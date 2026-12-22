// Test 20 của spec import: màn Import Excel (mục 10.2). Trình duyệt chặn trước file sai đuôi, quá 5 MB; tải lên thì mã
// lô vào URL và màn hỏi lại tới khi kiểm tra xong; mở lại đường dẫn ?lo= vẫn thấy lô; không có dòng hợp lệ thì khóa nút
// Gửi; Gửi bị 409 thì báo và tải lại; lô FAILED báo lý do; lô không có thì báo ngay, không gọi lại; lô đã gửi thì lọc
// "Hợp lệ" vẫn thấy đủ dòng. vi.mock thay các hàm gọi API bằng hàm giả.
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { App as AntApp } from 'antd'
import { AxiosError, AxiosHeaders } from 'axios'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createQueryClient } from '../../api/queryClient.ts'
import {
  fetchImportBatch,
  fetchImportRows,
  submitImportBatch,
  uploadImportFile,
  type ImportBatch,
  type ImportRowPage,
} from './importApi.ts'
import ImportPage from './ImportPage.tsx'

vi.mock('./importApi.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('./importApi.ts')>()
  return {
    ...original,
    uploadImportFile: vi.fn(),
    fetchImportBatch: vi.fn(),
    fetchImportRows: vi.fn(),
    submitImportBatch: vi.fn(),
  }
})

const CHECKING: ImportBatch = {
  id: 5,
  status: 'CHECKING',
  fileName: 'danh-sach.xlsx',
  totalRows: 200,
  checkedRows: 128,
  validRows: 0,
  errorRows: 0,
  creatorName: 'Nguyễn Thị Lan',
  createdAt: '2026-10-19T03:05:00Z',
  checkedAt: null,
  failureReason: null,
  ticketId: null,
  ticketCode: null,
  ticketStatus: null,
  requestingUnit: null,
  rowCounts: {},
  accountTypes: [],
}

const CHECKED: ImportBatch = {
  ...CHECKING,
  status: 'CHECKED',
  checkedRows: 200,
  validRows: 186,
  errorRows: 14,
  checkedAt: '2026-10-19T03:05:12Z',
  rowCounts: { VALID: 186, ERROR: 14 },
}

const ROWS: ImportRowPage = {
  items: [
    {
      id: 1,
      rowNumber: 2,
      fullName: 'Nguyễn Hoàng Nam',
      cccd: '0790****4410',
      dateOfBirth: '1996-02-14',
      accountTypeCode: 'TTCN',
      accountTypeName: 'Thanh toán cá nhân',
      result: 'VALID',
      errorReason: null,
      accountId: null,
      accountNumber: null,
    },
    {
      id: 2,
      rowNumber: 3,
      fullName: 'Trần Thị Mỹ Duyên',
      cccd: '0790****2201',
      dateOfBirth: '1999-07-30',
      accountTypeCode: 'XYZ',
      accountTypeName: null,
      result: 'ERROR',
      errorReason: 'Mã loại tài khoản XYZ không có hoặc đã ngừng dùng',
      accountId: null,
      accountNumber: null,
    },
  ],
  total: 200,
  counts: { VALID: 186, ERROR: 14 },
}

/** In ra đường dẫn và phần "?..." của địa chỉ đang mở. */
function LocationProbe() {
  const location = useLocation()
  return <div>{`${location.pathname}${location.search}`}</div>
}

function renderAt(path: string, queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })) {
  render(
    <QueryClientProvider client={queryClient}>
      <AntApp>
        <MemoryRouter initialEntries={[path]}>
          <Routes>
            <Route
              path="/bao-cao/import"
              element={
                <>
                  <ImportPage />
                  <LocationProbe />
                </>
              }
            />
          </Routes>
        </MemoryRouter>
      </AntApp>
    </QueryClientProvider>,
  )
}

/** File giả có cỡ tùy ý mà không phải tạo đủ số byte. */
function fileOf(name: string, size: number): File {
  const file = new File(['x'], name)
  Object.defineProperty(file, 'size', { value: size })
  return file
}

function chooseFile(file: File) {
  fireEvent.change(document.querySelector('input[type="file"]') as HTMLInputElement, { target: { files: [file] } })
}

/** Lỗi dạng chung của backend như axios ném ra. */
function apiError(status: number, message: string): AxiosError {
  const headers = new AxiosHeaders()
  return new AxiosError('Request failed', 'ERR_BAD_REQUEST', { headers }, null, {
    status,
    statusText: 'Error',
    headers: {},
    config: { headers },
    data: { status, message, fieldErrors: [] },
  })
}

describe('ImportPage', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    vi.mocked(fetchImportRows).mockResolvedValue(ROWS)
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('Chặn trước file sai đuôi và file quá 5 MB, không gọi API tải lên', async () => {
    // Chuẩn bị
    renderAt('/bao-cao/import')

    // Chạy, kiểm tra: file sai đuôi
    chooseFile(fileOf('danh-sach.csv', 100))
    expect(await screen.findByText('Chỉ nhận file .xlsx')).toBeInTheDocument()

    // Chạy, kiểm tra: file quá 5 MB
    chooseFile(fileOf('lon.xlsx', 5 * 1024 * 1024 + 1))
    expect(await screen.findByText('File lon.xlsx lớn hơn 5 MB')).toBeInTheDocument()
    expect(uploadImportFile).not.toHaveBeenCalled()
  })

  it('Backend trả 400 khi tải lên (file hỏng): câu của backend hiện dưới vùng tải file', async () => {
    // Chuẩn bị
    const reason = 'Không đọc được file Excel: file hỏng, có mật khẩu hoặc không phải file .xlsx'
    vi.mocked(uploadImportFile).mockRejectedValue(apiError(400, reason))
    renderAt('/bao-cao/import')

    // Chạy
    chooseFile(fileOf('hong.xlsx', 100))

    // Kiểm tra kết quả
    expect(await screen.findByText(reason)).toBeInTheDocument()
    expect(screen.getByText('/bao-cao/import')).toBeInTheDocument()
  })

  it('Tải lên: mã lô vào URL, hỏi lại 2 giây một lần tới khi kiểm tra xong; xong thì có số đếm, nút Gửi', async () => {
    // Chuẩn bị: lần hỏi đầu còn Đang kiểm tra, lần sau đã xong
    vi.useFakeTimers({ shouldAdvanceTime: true })
    vi.mocked(uploadImportFile).mockResolvedValue(5)
    vi.mocked(fetchImportBatch).mockResolvedValueOnce(CHECKING).mockResolvedValue(CHECKED)
    renderAt('/bao-cao/import')

    // Chạy: chọn file 412 KB
    chooseFile(fileOf('danh-sach.xlsx', 412 * 1024))

    // Kiểm tra: URL có ?lo=5, đang kiểm tra 128 / 200 dòng
    expect(await screen.findByText('/bao-cao/import?lo=5')).toBeInTheDocument()
    expect(await screen.findByText(/^Đang kiểm tra 128 \/ 200 dòng/)).toBeInTheDocument()
    expect(screen.getByText('412 KB · 200 dòng dữ liệu')).toBeInTheDocument()
    expect(screen.getByText('Đang xử lý…')).toBeInTheDocument()

    // Chạy: qua 2 giây
    await act(() => vi.advanceTimersByTimeAsync(2000))

    // Kiểm tra kết quả
    expect(await screen.findByRole('button', { name: 'Gửi 1 phiếu lô (186 khách)' })).toBeEnabled()
    expect(screen.getByText('Đã kiểm tra 200 / 200 dòng trong 12 giây')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Tải file lỗi \(14 dòng\)/ })).toBeInTheDocument()
    expect(screen.getByText('Mã loại tài khoản XYZ không có hoặc đã ngừng dùng')).toBeInTheDocument()
    expect(fetchImportBatch).toHaveBeenCalledTimes(2)
    expect(fetchImportBatch).toHaveBeenCalledWith(5)
  })

  it('Mở lại đường dẫn ?lo=: thấy lô, không có vùng tải file; không có dòng hợp lệ thì khóa nút Gửi', async () => {
    // Chuẩn bị
    vi.mocked(fetchImportBatch).mockResolvedValue({
      ...CHECKED,
      validRows: 0,
      errorRows: 200,
      rowCounts: { ERROR: 200 },
    })

    // Chạy
    renderAt('/bao-cao/import?lo=5')

    // Kiểm tra kết quả
    expect(await screen.findByRole('button', { name: 'Gửi 1 phiếu lô (0 khách)' })).toBeDisabled()
    expect(screen.getByText('200 dòng dữ liệu')).toBeInTheDocument()
    expect(screen.queryByText('Kéo thả file Excel vào đây hoặc bấm để chọn')).not.toBeInTheDocument()
    expect(fetchImportBatch).toHaveBeenCalledWith(5)
  })

  it('Mở ?lo= của lô không có (404): báo câu của backend ngay, không gọi lại', async () => {
    // Chuẩn bị: QueryClient của app thật (lỗi 4xx không gọi lại)
    vi.mocked(fetchImportBatch).mockRejectedValue(apiError(404, 'Không tìm thấy lô import'))

    // Chạy
    renderAt('/bao-cao/import?lo=999', createQueryClient())

    // Kiểm tra kết quả
    expect(await screen.findByText('Không tìm thấy lô import')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Chọn file khác' })).toBeInTheDocument()
    expect(fetchImportBatch).toHaveBeenCalledTimes(1)
  })

  it('Gửi thành công: gửi kèm Đơn vị đề nghị; báo mã phiếu lô và link Xem phiếu', async () => {
    // Chuẩn bị
    vi.mocked(fetchImportBatch).mockResolvedValue(CHECKED)
    vi.mocked(submitImportBatch).mockResolvedValue({ ticketId: 42, ticketCode: 'PYC-2026-0042', rowCount: 186 })
    renderAt('/bao-cao/import?lo=5')
    const submitButton = await screen.findByRole('button', { name: 'Gửi 1 phiếu lô (186 khách)' })

    // Chạy
    fireEvent.change(screen.getByPlaceholderText('Tên công ty, trường… gửi danh sách'), {
      target: { value: 'Công ty ABC' },
    })
    fireEvent.click(submitButton)

    // Kiểm tra kết quả
    expect(await screen.findByText('PYC-2026-0042')).toBeInTheDocument()
    expect(submitImportBatch).toHaveBeenCalledWith(5, 'Công ty ABC')
    expect(screen.getByRole('link', { name: 'Xem phiếu' })).toHaveAttribute('href', '/phieu/42')
    expect(screen.queryByRole('button', { name: /Gửi 1 phiếu/ })).not.toBeInTheDocument()
  })

  it('Gửi bị 409 vì có dòng vừa thành lỗi: báo câu của backend, tải lại lô và bảng (I2)', async () => {
    // Chuẩn bị
    const reason = 'Có 2 dòng vừa thành lỗi, xem lại rồi bấm Gửi'
    vi.mocked(fetchImportBatch).mockResolvedValue(CHECKED)
    vi.mocked(submitImportBatch).mockRejectedValue(apiError(409, reason))
    renderAt('/bao-cao/import?lo=5')

    // Chạy
    fireEvent.click(await screen.findByRole('button', { name: 'Gửi 1 phiếu lô (186 khách)' }))

    // Kiểm tra kết quả
    expect(await screen.findByText(reason)).toBeInTheDocument()
    await waitFor(() => expect(fetchImportBatch).toHaveBeenCalledTimes(2))
    await waitFor(() => expect(fetchImportRows).toHaveBeenCalledTimes(2))
  })

  it('Lô FAILED: báo lý do; Chọn file khác bỏ ?lo khỏi URL và hiện lại vùng tải file', async () => {
    // Chuẩn bị
    const reason = 'File có 1.200 dòng, vượt giới hạn 1.000 dòng'
    vi.mocked(fetchImportBatch).mockResolvedValue({ ...CHECKING, status: 'FAILED', failureReason: reason })
    renderAt('/bao-cao/import?lo=5')

    // Kiểm tra: lý do lỗi, không có thanh tiến độ
    expect(await screen.findByText(reason)).toBeInTheDocument()
    expect(screen.queryByRole('progressbar')).not.toBeInTheDocument()

    // Chạy
    fireEvent.click(screen.getByRole('button', { name: 'Chọn file khác' }))

    // Kiểm tra kết quả
    expect(await screen.findByText('Kéo thả file Excel vào đây hoặc bấm để chọn')).toBeInTheDocument()
    expect(screen.getByText('/bao-cao/import')).toBeInTheDocument()
  })

  it('Lọc "Hợp lệ": lô chưa gửi hỏi các dòng hợp lệ', async () => {
    // Chuẩn bị
    vi.mocked(fetchImportBatch).mockResolvedValue(CHECKED)
    renderAt('/bao-cao/import?lo=5')

    // Chạy
    fireEvent.click(await screen.findByRole('radio', { name: 'Hợp lệ 186' }))

    // Kiểm tra kết quả
    await waitFor(() => expect(fetchImportRows).toHaveBeenLastCalledWith(5, 'VALID', '', 1))
  })

  it('Lọc "Hợp lệ" của lô đã duyệt: hỏi mọi dòng thuộc phiếu, vì dòng hợp lệ đã thành Đã tạo hoặc Đã bỏ', async () => {
    // Chuẩn bị
    vi.mocked(fetchImportBatch).mockResolvedValue({
      ...CHECKED,
      status: 'SUBMITTED',
      ticketId: 42,
      ticketCode: 'PYC-2026-0042',
      ticketStatus: 'COMPLETED',
      rowCounts: { CREATED: 186, ERROR: 14 },
    })
    renderAt('/bao-cao/import?lo=5')

    // Chạy
    fireEvent.click(await screen.findByRole('radio', { name: 'Hợp lệ 186' }))

    // Kiểm tra kết quả
    await waitFor(() => expect(fetchImportRows).toHaveBeenLastCalledWith(5, 'TICKET', '', 1))
  })

  it('Bảng các dòng tải lỗi: báo lỗi kèm nút Thử lại, bấm thì hiện bảng', async () => {
    // Chuẩn bị
    vi.mocked(fetchImportBatch).mockResolvedValue(CHECKED)
    vi.mocked(fetchImportRows).mockRejectedValueOnce(new Error('Network Error')).mockResolvedValue(ROWS)
    renderAt('/bao-cao/import?lo=5')

    // Chạy
    expect(await screen.findByText('Không tải được dữ liệu. Vui lòng thử lại sau ít phút.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }))

    // Kiểm tra kết quả
    expect(await screen.findByText('Nguyễn Hoàng Nam')).toBeInTheDocument()
    expect(screen.queryByText('Không tải được dữ liệu. Vui lòng thử lại sau ít phút.')).not.toBeInTheDocument()
  })
})