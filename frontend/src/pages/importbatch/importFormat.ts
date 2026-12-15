// Chữ hiển thị riêng của import theo lô (spec import mục 10): kết quả một dòng, kiểm tra file trước khi tải lên, tiến
// độ kiểm tra, chữ nút Gửi. Dùng ở màn Import Excel và phần phiếu lô của trang chi tiết phiếu.
import type { BadgeProps } from 'antd'
import dayjs from 'dayjs'
import { formatNumber } from '../catalog/format.ts'
import type { ImportBatch, ImportRowResult } from './importApi.ts'

const MAX_FILE_BYTES = 5 * 1024 * 1024

export const ROW_RESULT_BADGES: Record<ImportRowResult, { status: BadgeProps['status']; text: string }> = {
  VALID: { status: 'success', text: 'Hợp lệ' },
  ERROR: { status: 'error', text: 'Lỗi' },
  EXCLUDED: { status: 'default', text: 'Đã bỏ' },
  CREATED: { status: 'success', text: 'Đã tạo' },
}

/** Lý do không nhận file, null khi nhận được. Backend vẫn kiểm lại cả nội dung file (spec mục 6.2). */
export function fileProblem(file: File): string | null {
  if (!file.name.toLowerCase().endsWith('.xlsx')) {
    return 'Chỉ nhận file .xlsx'
  }
  if (file.size > MAX_FILE_BYTES) {
    return `File ${file.name} lớn hơn 5 MB`
  }
  return null
}

/** Phần trăm đã kiểm tra, làm tròn xuống để chưa xong thì không hiện 100%. */
export function checkedPercent(batch: ImportBatch): number {
  return batch.totalRows === 0 ? 0 : Math.floor((batch.checkedRows * 100) / batch.totalRows)
}

/** "Đang kiểm tra 128 / 200 dòng · ..." khi chạy; "Đã kiểm tra 200 / 200 dòng trong 12 giây" khi xong. */
export function progressText(batch: ImportBatch): string {
  const counted = `${formatNumber(batch.checkedRows)} / ${formatNumber(batch.totalRows)} dòng`
  if (batch.status === 'CHECKING') {
    return `Đang kiểm tra ${counted} · chạy nền, có thể rời trang và mở lại đường dẫn này`
  }
  const seconds = batch.checkedAt === null ? 0 : dayjs(batch.checkedAt).diff(dayjs(batch.createdAt), 'second')
  return `Đã kiểm tra ${counted} trong ${formatNumber(Math.max(0, seconds))} giây`
}

/** "Gửi 1 phiếu lô (186 khách)"; chỉ 1 dòng hợp lệ thì "Gửi 1 phiếu (1 khách)" (spec mục 10.2). */
export function submitLabel(validRows: number): string {
  return validRows === 1 ? 'Gửi 1 phiếu (1 khách)' : `Gửi 1 phiếu lô (${formatNumber(validRows)} khách)`
}

/** Số khách còn trong phiếu lô: dòng hợp lệ chưa duyệt và dòng đã tạo tài khoản; không tính dòng lỗi, dòng đã bỏ. */
export function ticketRowCount(batch: ImportBatch): number {
  return (batch.rowCounts.VALID ?? 0) + (batch.rowCounts.CREATED ?? 0)
}
