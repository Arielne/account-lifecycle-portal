// Chữ hiển thị của import theo lô: kiểm file trước khi tải lên, tiến độ kiểm tra, chữ nút Gửi, số khách trong phiếu lô.
import { describe, expect, it } from 'vitest'
import type { ImportBatch } from './importApi.ts'
import { checkedPercent, fileProblem, progressText, submitLabel, ticketRowCount } from './importFormat.ts'

const BATCH: ImportBatch = {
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

/** File giả có cỡ tùy ý mà không phải tạo đủ số byte. */
function fileOf(name: string, size: number): File {
  const file = new File(['x'], name)
  Object.defineProperty(file, 'size', { value: size })
  return file
}

describe('fileProblem', () => {
  it('Sai đuôi báo "Chỉ nhận file .xlsx"; quá 5 MB báo tên file; đuôi viết hoa vẫn nhận', () => {
    expect(fileProblem(fileOf('danh-sach.xls', 100))).toBe('Chỉ nhận file .xlsx')
    expect(fileProblem(fileOf('danh-sach.csv', 100))).toBe('Chỉ nhận file .xlsx')
    expect(fileProblem(fileOf('lon.xlsx', 5 * 1024 * 1024 + 1))).toBe('File lon.xlsx lớn hơn 5 MB')
    expect(fileProblem(fileOf('vua.xlsx', 5 * 1024 * 1024))).toBeNull()
    expect(fileProblem(fileOf('DANH-SACH.XLSX', 100))).toBeNull()
  })
})

describe('checkedPercent, progressText', () => {
  it('Đang kiểm tra: phần trăm làm tròn xuống, câu nhắc chạy nền', () => {
    expect(checkedPercent({ ...BATCH, checkedRows: 199 })).toBe(99)
    expect(checkedPercent({ ...BATCH, totalRows: 0, checkedRows: 0 })).toBe(0)
    expect(progressText(BATCH)).toBe(
      'Đang kiểm tra 128 / 200 dòng · chạy nền, có thể rời trang và mở lại đường dẫn này',
    )
  })

  it('Kiểm tra xong: ghi số giây từ lúc tải lên tới lúc xong, số có dấu chấm ngăn hàng nghìn', () => {
    const checked = {
      ...BATCH,
      status: 'CHECKED' as const,
      totalRows: 1000,
      checkedRows: 1000,
      checkedAt: '2026-10-19T03:05:12Z',
    }
    expect(checkedPercent(checked)).toBe(100)
    expect(progressText(checked)).toBe('Đã kiểm tra 1.000 / 1.000 dòng trong 12 giây')
  })
})

describe('submitLabel', () => {
  it('1 dòng hợp lệ là "Gửi 1 phiếu (1 khách)"; nhiều dòng là "Gửi 1 phiếu lô (N khách)"', () => {
    expect(submitLabel(1)).toBe('Gửi 1 phiếu (1 khách)')
    expect(submitLabel(186)).toBe('Gửi 1 phiếu lô (186 khách)')
    expect(submitLabel(0)).toBe('Gửi 1 phiếu lô (0 khách)')
  })
})

describe('ticketRowCount', () => {
  it('Đếm dòng hợp lệ và dòng đã tạo tài khoản; không đếm dòng lỗi, dòng đã bỏ', () => {
    expect(ticketRowCount({ ...BATCH, rowCounts: { VALID: 180, ERROR: 14, EXCLUDED: 6 } })).toBe(180)
    expect(ticketRowCount({ ...BATCH, rowCounts: { CREATED: 186, ERROR: 14 } })).toBe(186)
    expect(ticketRowCount(BATCH)).toBe(0)
  })
})
