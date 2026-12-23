// Test 26 của spec phiếu: màn Tạo phiếu. Tham số URL mở thẳng bước 2 đã điền sẵn; tài khoản không hợp lệ thì báo
// dưới ô và khóa Tiếp tục; ô CCCD che khi rời ô (QT-05); customer-check EXISTS khóa Tiếp tục, REUSABLE hiện Alert mà
// vẫn đi tiếp; chưa tick xác nhận thì không gửi. Test 22 của spec import: CCCD đang trong phiếu lô (IN_BATCH) khóa
// Tiếp tục. Sửa số CCCD sau khi đã tìm ra khách thì bỏ khách cũ; bấm Gửi hai lần sát nhau chỉ có một phiếu; backend báo
// lỗi ở ô của bước trước thì vẫn thấy câu lỗi. vi.mock thay các hàm gọi API bằng hàm giả.
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { App as AntApp } from 'antd'
import { AxiosError, AxiosHeaders } from 'axios'
import dayjs from 'dayjs'
import { MemoryRouter } from 'react-router'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { clickTwiceQuickly } from '../../testing/clickTwiceQuickly.ts'
import { fetchAccounts } from '../account/accountApi.ts'
import { CurrentUserContext, type CurrentUser } from '../auth/currentUser.ts'
import { fetchAccountTypes } from '../catalog/accountTypeApi.ts'
import { fetchCustomer, type CustomerDetail } from '../customer/customerApi.ts'
import CreateTicketPage from './CreateTicketPage.tsx'
import {
  checkCustomer,
  checkEligibility,
  createTicket,
  type CustomerCheckResult,
  type TicketEligibility,
} from './ticketApi.ts'

vi.mock('./ticketApi.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('./ticketApi.ts')>()
  return { ...original, checkEligibility: vi.fn(), checkCustomer: vi.fn(), createTicket: vi.fn() }
})

vi.mock('../customer/customerApi.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('../customer/customerApi.ts')>()
  return { ...original, fetchCustomer: vi.fn() }
})

vi.mock('../account/accountApi.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('../account/accountApi.ts')>()
  return { ...original, fetchAccounts: vi.fn() }
})

vi.mock('../catalog/accountTypeApi.ts', async (importOriginal) => {
  const original = await importOriginal<typeof import('../catalog/accountTypeApi.ts')>()
  return { ...original, fetchAccountTypes: vi.fn() }
})

const LAN: CurrentUser = {
  keycloakId: 'k-lan',
  fullName: 'Nguyễn Thị Lan',
  email: 'lan.nt@nhdemo.local',
  roles: ['MAKER'],
  branch: { id: 4, code: 'CN-TP', name: 'Chi nhánh Tân Phú' },
}

const BINH: CustomerDetail = {
  id: 21,
  fullName: 'Đỗ Thị Bình',
  dateOfBirth: '1990-03-15',
  gender: 'Nữ',
  cccd: '0991****0002',
  idIssueDate: '2023-11-07',
  idIssuePlace: 'Nơi cấp thử',
  phone: '090****002',
  email: 'bin***@nhdemo.local',
  branchName: 'Chi nhánh Tân Phú',
  createdDate: '2024-01-10',
}

function eligibility(allowed: boolean): TicketEligibility {
  return {
    accountId: 47,
    accountNumber: '1020000050',
    customerId: 21,
    customerName: 'Đỗ Thị Bình',
    customerCccd: '0991****0002',
    accountTypeName: 'Thanh toán cá nhân',
    branchName: 'Chi nhánh Tân Phú',
    currentStatus: 'ACTIVE',
    targetStatus: 'BLOCKED',
    allowed,
    message: allowed ? null : 'Tài khoản đang có phiếu PYC-2026-0418 chờ duyệt',
  }
}

function renderAt(path: string) {
  vi.mocked(fetchAccountTypes).mockResolvedValue([
    { id: 3, code: 'TTCN', name: 'Thanh toán cá nhân', description: null, dormantAfterMonths: 12, accountCount: 0,
      updatedAt: '2026-10-01T00:00:00Z' },
  ])
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <AntApp>
        <CurrentUserContext.Provider value={LAN}>
          <MemoryRouter initialEntries={[path]}>
            <CreateTicketPage />
          </MemoryRouter>
        </CurrentUserContext.Provider>
      </AntApp>
    </QueryClientProvider>,
  )
}

function nextButton() {
  return screen.getByRole('button', { name: /Tiếp tục|Gửi phiếu/ })
}

/** Mở phiếu Phong tỏa đã điền sẵn tài khoản hợp lệ rồi đi tới bước 4. */
async function goToLastStep() {
  vi.mocked(checkEligibility).mockResolvedValue(eligibility(true))
  renderAt('/phieu/tao-moi?loai=PHONG_TOA&taiKhoan=1020000050')
  await goFromAccountToLastStep()
}

/** Bước 2 đã có số tài khoản: qua bước 3 rồi dừng ở bước 4 (Xác nhận), đã tick đối chiếu giấy tờ. */
async function goFromAccountToLastStep() {
  await screen.findByText(/Hợp lệ: trạng thái cho phép/)
  fireEvent.click(nextButton())
  fireEvent.change(await screen.findByRole('textbox', { name: 'Lý do' }), { target: { value: 'Khách báo mất thẻ' } })
  const pdf = new File(['%PDF-1.7'], 'don-de-nghi.pdf', { type: 'application/pdf' })
  fireEvent.change(document.querySelector('input[type="file"]') as HTMLInputElement, { target: { files: [pdf] } })
  await screen.findByText('don-de-nghi.pdf')
  fireEvent.click(nextButton())
  fireEvent.click(await screen.findByRole('checkbox', { name: /Tôi đã đối chiếu/ }))
}

/** Gõ ngày dd/mm/yyyy vào ô ngày, bấm Enter rồi rời ô. */
function typeDate(input: HTMLElement, text: string) {
  fireEvent.mouseDown(input)
  fireEvent.focus(input)
  fireEvent.change(input, { target: { value: text } })
  fireEvent.keyDown(input, { key: 'Enter', code: 'Enter' })
  fireEvent.blur(input)
}

/** Phiếu Mở tài khoản: chọn Khách hàng đã có, gõ đủ 12 số CCCD vào ô tìm rồi rời ô. */
async function searchExistingCustomer(cccd: string): Promise<HTMLElement> {
  renderAt('/phieu/tao-moi?loai=MO_TAI_KHOAN')
  fireEvent.click(await screen.findByText('Khách hàng đã có'))
  const cccdInput = await screen.findByRole('textbox', { name: 'Tìm khách hàng' })
  fireEvent.focus(cccdInput)
  fireEvent.change(cccdInput, { target: { value: cccd } })
  fireEvent.blur(cccdInput)
  return cccdInput
}

describe('CreateTicketPage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(fetchCustomer).mockResolvedValue(BINH)
    vi.mocked(fetchAccounts).mockResolvedValue({ items: [], total: 0 })
  })

  it('?loai=PHONG_TOA&taiKhoan=... mở thẳng bước 2, số tài khoản điền sẵn và được kiểm ngay', async () => {
    // Chuẩn bị
    vi.mocked(checkEligibility).mockResolvedValue(eligibility(true))

    // Chạy
    renderAt('/phieu/tao-moi?loai=PHONG_TOA&taiKhoan=1020000050')

    // Kiểm tra kết quả: thẻ tài khoản hiện, CCCD đã che, nút Tiếp tục mở
    expect(await screen.findByText(/Hợp lệ: trạng thái cho phép/)).toBeInTheDocument()
    expect(checkEligibility).toHaveBeenCalledWith('PHONG_TOA', '1020000050')
    expect(screen.getByDisplayValue('1020000050')).toBeInTheDocument()
    expect(screen.getByText('0991****0002')).toBeInTheDocument()
    expect(nextButton()).toBeEnabled()
  })

  it('Tài khoản không hợp lệ: báo lý do dưới ô, khóa nút Tiếp tục, thẻ chỉ hiện trạng thái hiện tại', async () => {
    // Chuẩn bị
    vi.mocked(checkEligibility).mockResolvedValue(eligibility(false))

    // Chạy
    renderAt('/phieu/tao-moi?loai=PHONG_TOA&taiKhoan=1020000050')

    // Kiểm tra kết quả: không hiện trạng thái sau (Phong tỏa) vì phiếu không tạo được
    expect(await screen.findByText('Tài khoản đang có phiếu PYC-2026-0418 chờ duyệt')).toBeInTheDocument()
    await waitFor(() => expect(nextButton()).toBeDisabled())
    expect(screen.getByText('Hoạt động')).toBeInTheDocument()
    expect(screen.queryByText('Phong tỏa')).not.toBeInTheDocument()
  })

  it('QT-05: ô CCCD hiện đủ số khi đang gõ, che phần giữa khi rời ô; số đã có hồ sơ thì khóa Tiếp tục', async () => {
    // Chuẩn bị
    vi.mocked(checkCustomer).mockResolvedValue({ state: 'EXISTS', customerId: 21, ticketCode: null })
    renderAt('/phieu/tao-moi?loai=MO_TAI_KHOAN')
    const cccdInput = await screen.findByPlaceholderText('Nhập đủ 12 số CCCD')

    // Chạy: gõ đủ 12 số rồi rời ô
    fireEvent.focus(cccdInput)
    fireEvent.change(cccdInput, { target: { value: '099190000002' } })
    expect(cccdInput).toHaveValue('099190000002')
    fireEvent.blur(cccdInput)

    // Kiểm tra kết quả
    expect(cccdInput).toHaveValue('0991****0002')
    expect(await screen.findByText('Số CCCD đã có hồ sơ khách hàng. Hãy chọn Khách hàng đã có')).toBeInTheDocument()
    expect(checkCustomer).toHaveBeenCalledWith('099190000002')
    await waitFor(() => expect(nextButton()).toBeDisabled())
  })

  it('I9: CCCD nằm trong phiếu lô chờ duyệt thì báo mã phiếu lô, khóa Tiếp tục (spec import test 22)', async () => {
    // Chuẩn bị
    vi.mocked(checkCustomer).mockResolvedValue({ state: 'IN_BATCH', customerId: null, ticketCode: 'PYC-2026-0420' })
    renderAt('/phieu/tao-moi?loai=MO_TAI_KHOAN')
    const cccdInput = await screen.findByPlaceholderText('Nhập đủ 12 số CCCD')

    // Chạy
    fireEvent.change(cccdInput, { target: { value: '099190000002' } })
    fireEvent.blur(cccdInput)

    // Kiểm tra kết quả
    expect(await screen.findByText('CCCD đang nằm trong phiếu lô PYC-2026-0420 chờ duyệt')).toBeInTheDocument()
    await waitFor(() => expect(nextButton()).toBeDisabled())
  })

  it('D6: số CCCD thuộc hồ sơ chưa từng mở tài khoản thì hiện cảnh báo ghi đè, vẫn đi tiếp được', async () => {
    // Chuẩn bị
    vi.mocked(checkCustomer).mockResolvedValue({ state: 'REUSABLE', customerId: 21, ticketCode: null })
    renderAt('/phieu/tao-moi?loai=MO_TAI_KHOAN')
    const cccdInput = await screen.findByPlaceholderText('Nhập đủ 12 số CCCD')

    // Chạy
    fireEvent.change(cccdInput, { target: { value: '099190000002' } })
    fireEvent.blur(cccdInput)

    // Kiểm tra kết quả
    expect(await screen.findByText(/có hồ sơ cũ chưa từng mở được tài khoản/)).toBeInTheDocument()
    expect(nextButton()).toBeEnabled()
  })

  it('Email nhận thông báo có dấu thì báo lỗi dưới ô, sửa thành không dấu thì hết lỗi', async () => {
    // Chuẩn bị
    renderAt('/phieu/tao-moi?loai=MO_TAI_KHOAN')
    const emailInput = await screen.findByRole('textbox', { name: 'Email nhận thông báo' })

    // Chạy
    fireEvent.change(emailInput, { target: { value: 'tên.khách@example.com' } })

    // Kiểm tra kết quả
    expect(await screen.findByText('Email không được có dấu hoặc ký tự lạ')).toBeInTheDocument()

    // Chạy và kiểm tra kết quả
    fireEvent.change(emailInput, { target: { value: 'ten.khach@example.com' } })
    await waitFor(() => expect(screen.queryByText('Email không được có dấu hoặc ký tự lạ')).not.toBeInTheDocument())
  })

  it('Chưa tick xác nhận đối chiếu giấy tờ thì không gửi được; tick xong thì gửi đúng dữ liệu kèm file', async () => {
    // Chuẩn bị: đi tới bước 4 của phiếu Phong tỏa
    vi.mocked(checkEligibility).mockResolvedValue(eligibility(true))
    vi.mocked(createTicket).mockResolvedValue({ id: 7, code: 'PYC-2026-0007' })
    renderAt('/phieu/tao-moi?loai=PHONG_TOA&taiKhoan=1020000050')
    await screen.findByText(/Hợp lệ: trạng thái cho phép/)
    fireEvent.click(nextButton())
    fireEvent.change(await screen.findByRole('textbox', { name: 'Lý do' }), { target: { value: 'Khách báo mất thẻ' } })
    const pdf = new File(['%PDF-1.7'], 'don-de-nghi.pdf', { type: 'application/pdf' })
    fireEvent.change(document.querySelector('input[type="file"]') as HTMLInputElement, { target: { files: [pdf] } })
    expect(await screen.findByText('don-de-nghi.pdf')).toBeInTheDocument()
    fireEvent.click(nextButton())
    expect(await screen.findByText('Kiểm tra lại trước khi gửi')).toBeInTheDocument()

    // Chạy: bấm Gửi khi chưa tick
    fireEvent.click(nextButton())

    // Kiểm tra kết quả
    expect(await screen.findByText('Cần xác nhận đã đối chiếu thông tin với giấy tờ gốc')).toBeInTheDocument()
    expect(createTicket).not.toHaveBeenCalled()

    // Chạy: tick rồi gửi
    fireEvent.click(screen.getByRole('checkbox', { name: /Tôi đã đối chiếu/ }))
    fireEvent.click(nextButton())

    // Kiểm tra kết quả: dữ liệu không có chi nhánh (QT-04), kèm đúng file
    expect(await screen.findByText('PYC-2026-0007')).toBeInTheDocument()
    const [data, files] = vi.mocked(createTicket).mock.calls[0]
    expect(data).toEqual({
      type: 'PHONG_TOA',
      customerId: null,
      newCustomer: null,
      accountTypeId: null,
      accountNumber: '1020000050',
      reason: 'Khách báo mất thẻ',
      confirmed: true,
    })
    expect(files.map((file) => file.name)).toEqual(['don-de-nghi.pdf'])
  })

  it('Khách hàng đã có: tìm ra khách rồi sửa số CCCD thì bỏ khách cũ, không đi tiếp được với khách cũ', async () => {
    // Chuẩn bị: chọn Khách hàng đã có, tìm ra Đỗ Thị Bình
    vi.mocked(checkCustomer).mockResolvedValue({ state: 'EXISTS', customerId: 21, ticketCode: null })
    const cccdInput = await searchExistingCustomer('099190000002')
    expect(await screen.findByText('Đỗ Thị Bình')).toBeInTheDocument()

    // Chạy: gõ dở số khác rồi bấm Tiếp tục
    fireEvent.focus(cccdInput)
    fireEvent.change(cccdInput, { target: { value: '0991900' } })

    // Kiểm tra kết quả
    await waitFor(() => expect(screen.queryByText('Đỗ Thị Bình')).not.toBeInTheDocument())
    fireEvent.click(nextButton())
    expect(await screen.findByText('Tìm khách hàng bằng số CCCD trước')).toBeInTheDocument()
  })

  it('Khách hàng đã có: kết quả tìm của số cũ về muộn thì không gán khách của số cũ', async () => {
    // Chuẩn bị: lần tìm đầu chưa có kết quả
    let finishFirstLookup: (result: CustomerCheckResult) => void = () => {}
    vi.mocked(checkCustomer).mockImplementationOnce(() => new Promise((resolve) => {
      finishFirstLookup = resolve
    }))
    const cccdInput = await searchExistingCustomer('099190000002')
    await waitFor(() => expect(checkCustomer).toHaveBeenCalledTimes(1))

    // Chạy: người dùng gõ sang số khác rồi kết quả của số cũ mới về
    fireEvent.focus(cccdInput)
    fireEvent.change(cccdInput, { target: { value: '0991900' } })
    await act(async () => finishFirstLookup({ state: 'EXISTS', customerId: 21, ticketCode: null }))

    // Kiểm tra kết quả
    expect(screen.getByText('Chưa chọn khách hàng')).toBeInTheDocument()
    expect(fetchCustomer).not.toHaveBeenCalled()
  })

  it('Bấm nút Gửi phiếu hai lần sát nhau: chỉ gửi một lần', async () => {
    // Chuẩn bị
    vi.mocked(createTicket).mockResolvedValue({ id: 7, code: 'PYC-2026-0007' })
    await goToLastStep()

    // Chạy
    await clickTwiceQuickly(nextButton())

    // Kiểm tra kết quả
    expect(await screen.findByText('PYC-2026-0007')).toBeInTheDocument()
    expect(createTicket).toHaveBeenCalledTimes(1)
  })

  it('Gửi xong bấm "Tạo phiếu khác": tạo và gửi được phiếu thứ hai', async () => {
    // Chuẩn bị: gửi xong phiếu đầu
    vi.mocked(createTicket)
      .mockResolvedValueOnce({ id: 7, code: 'PYC-2026-0007' })
      .mockResolvedValue({ id: 8, code: 'PYC-2026-0008' })
    await goToLastStep()
    fireEvent.click(nextButton())

    // Chạy: làm lại từ bước 1
    fireEvent.click(await screen.findByRole('button', { name: 'Tạo phiếu khác' }))
    fireEvent.click(await screen.findByRole('radio', { name: 'Phong tỏa' }))
    fireEvent.click(nextButton())
    const accountInput = await screen.findByPlaceholderText('Nhập 10 số tài khoản')
    fireEvent.change(accountInput, { target: { value: '1020000050' } })
    fireEvent.blur(accountInput)
    await goFromAccountToLastStep()
    fireEvent.click(nextButton())

    // Kiểm tra kết quả
    expect(await screen.findByText('PYC-2026-0008')).toBeInTheDocument()
    expect(createTicket).toHaveBeenCalledTimes(2)
  })

  it('Backend báo lỗi ở ô của bước trước: câu lỗi hiện ở bước 4, bấm Gửi lại được', async () => {
    // Chuẩn bị: lần đầu backend trả lỗi ô Lý do (ô này ở bước 3, không có trên màn), lần sau nhận
    const headers = new AxiosHeaders()
    vi.mocked(createTicket)
      .mockRejectedValueOnce(new AxiosError('Request failed', 'ERR_BAD_REQUEST', { headers }, null, {
        status: 400,
        statusText: 'Bad Request',
        headers: {},
        config: { headers },
        data: { status: 400, message: 'Dữ liệu chưa hợp lệ',
          fieldErrors: [{ field: 'reason', message: 'Lý do tối đa 500 ký tự' }] },
      }))
      .mockResolvedValue({ id: 7, code: 'PYC-2026-0007' })
    await goToLastStep()

    // Chạy, kiểm tra: lần gửi đầu
    fireEvent.click(nextButton())
    expect(await screen.findByText('Lý do tối đa 500 ký tự')).toBeInTheDocument()

    // Chạy, kiểm tra: gửi lại
    await waitFor(() => expect(nextButton()).toBeEnabled())
    fireEvent.click(nextButton())
    expect(await screen.findByText('PYC-2026-0007')).toBeInTheDocument()
  })

  it('Ngày sinh: hôm nay không chọn được, hôm qua chọn được (backend chỉ nhận ngày trong quá khứ)', async () => {
    // Chuẩn bị
    renderAt('/phieu/tao-moi?loai=MO_TAI_KHOAN')
    const birthDateInput = await screen.findByRole('textbox', { name: 'Ngày sinh' })

    // Chạy: mở lịch của ô Ngày sinh (đang ở tháng này)
    fireEvent.mouseDown(birthDateInput)
    fireEvent.click(birthDateInput)

    // Kiểm tra kết quả: mọi ngày từ hôm nay trở đi bị khóa, mọi ngày trước hôm nay thì không
    await waitFor(() => expect(document.querySelector('.ant-picker-cell-today')).toBeInTheDocument())
    const cells = Array.from(document.querySelectorAll('.ant-picker-cell'))
    const todayIndex = cells.findIndex((cell) => cell.classList.contains('ant-picker-cell-today'))
    const isDisabled = (cell: Element) => cell.classList.contains('ant-picker-cell-disabled')
    expect(cells.slice(todayIndex).every(isDisabled)).toBe(true)
    expect(cells.slice(0, todayIndex).some(isDisabled)).toBe(false)
  })

  it('Gõ tay ngày sinh ở tương lai: ô không nhận, bấm Tiếp tục thì báo thiếu ngày sinh', async () => {
    // Chuẩn bị
    renderAt('/phieu/tao-moi?loai=MO_TAI_KHOAN')
    const birthDateInput = await screen.findByRole('textbox', { name: 'Ngày sinh' })

    // Chạy
    typeDate(birthDateInput, '01/01/2099')
    fireEvent.click(nextButton())

    // Kiểm tra kết quả
    expect(await screen.findByText('Vui lòng nhập ngày sinh')).toBeInTheDocument()
    expect(birthDateInput).toHaveValue('')
  })

  it('Khách mai mới đủ 15 tuổi thì báo lỗi dưới ô Ngày sinh; hôm nay vừa đủ thì hết lỗi (QT-14)', async () => {
    // Chuẩn bị
    renderAt('/phieu/tao-moi?loai=MO_TAI_KHOAN')
    const birthDateInput = await screen.findByRole('textbox', { name: 'Ngày sinh' })
    const message = 'Khách hàng phải từ đủ 15 tuổi'
    const fifteenToday = dayjs().subtract(15, 'year')

    // Chạy, kiểm tra kết quả
    typeDate(birthDateInput, fifteenToday.add(1, 'day').format('DD/MM/YYYY'))
    expect(await screen.findByText(message)).toBeInTheDocument()

    typeDate(birthDateInput, fifteenToday.format('DD/MM/YYYY'))
    await waitFor(() => expect(screen.queryByText(message)).not.toBeInTheDocument())
    expect(birthDateInput).toHaveValue(fifteenToday.format('DD/MM/YYYY'))
  })

  it('Ngày cấp trước ngày sinh thì báo lỗi dưới ô; trùng thì hết lỗi; đổi ngày sinh thì kiểm lại', async () => {
    // Chuẩn bị
    renderAt('/phieu/tao-moi?loai=MO_TAI_KHOAN')
    const birthDateInput = await screen.findByRole('textbox', { name: 'Ngày sinh' })
    const issueDateInput = screen.getByRole('textbox', { name: 'Ngày cấp' })
    const message = 'Ngày cấp không được trước ngày sinh'

    // Chạy, kiểm tra kết quả
    typeDate(birthDateInput, '15/03/1990')
    typeDate(issueDateInput, '14/03/1990')
    expect(await screen.findByText(message)).toBeInTheDocument()

    typeDate(issueDateInput, '15/03/1990')
    await waitFor(() => expect(screen.queryByText(message)).not.toBeInTheDocument())

    typeDate(birthDateInput, '16/03/1990')
    expect(await screen.findByText(message)).toBeInTheDocument()
  })

  it('Bước 3: ô Giấy tờ đính kèm có dấu sao bắt buộc như ô Lý do', async () => {
    // Chuẩn bị
    vi.mocked(checkEligibility).mockResolvedValue(eligibility(true))
    renderAt('/phieu/tao-moi?loai=PHONG_TOA&taiKhoan=1020000050')
    await screen.findByText(/Hợp lệ: trạng thái cho phép/)

    // Chạy
    fireEvent.click(nextButton())

    // Kiểm tra kết quả
    expect((await screen.findByText('Giấy tờ đính kèm')).closest('label')).toHaveClass('ant-form-item-required')
  })
})