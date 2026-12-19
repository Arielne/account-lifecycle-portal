// Chữ hiển thị và luật nhỏ của màn Xuất báo cáo (spec báo cáo mục 8): tên 3 báo cáo, bộ lọc mặc định, giới hạn số dòng
// của từng định dạng, dòng chữ của phần Xem trước. Để riêng file .ts để test không cần dựng màn.
import dayjs, { type Dayjs } from 'dayjs'
import { formatNumber } from '../catalog/format.ts'
import type { ReportFilters, ReportFormat, ReportRequest, ReportReviewer, ReportType } from './reportApi.ts'

/** CN-19: PDF tối đa 2.000 dòng; R1: Excel tối đa 50.000 dòng. Backend kiểm lại khi xuất. */
const MAX_ROWS: Record<ReportFormat, number> = { XLSX: 50_000, PDF: 2_000 }

/** Thẻ chọn báo cáo: tên và dòng mô tả theo bản thiết kế 3.12. */
export const REPORT_TYPE_OPTIONS: { value: ReportType; title: string; caption: string }[] = [
  { value: 'ACCOUNTS', title: 'Danh sách tài khoản', caption: 'Theo trạng thái và chi nhánh' },
  { value: 'DORMANT_ACCOUNTS', title: 'Tài khoản ngủ đông', caption: 'Kèm ngày giao dịch gần nhất' },
  { value: 'APPROVED_TICKETS', title: 'Phiếu đã duyệt', caption: 'Theo khoảng thời gian duyệt' },
]

/**
 * Bộ lọc lúc mở màn: chi nhánh là chi nhánh của người dùng (null là Tất cả chi nhánh), Phiếu đã duyệt lấy 30 ngày gần
 * nhất tính cả hôm nay.
 */
export function initialReportFilters(branchId: number | null, today: Dayjs = dayjs()): ReportFilters {
  return {
    ACCOUNTS: { statuses: [], branchId, openedFrom: null, openedTo: null, groupBy: 'STATUS' },
    DORMANT_ACCOUNTS: { branchId, accountTypeId: null, dormantFrom: null, dormantTo: null },
    APPROVED_TICKETS: {
      reviewedFrom: toIsoDate(today.subtract(29, 'day')),
      reviewedTo: toIsoDate(today),
      type: null,
      reviewerId: null,
    },
  }
}

/** Bộ lọc đủ để gọi API chưa: Phiếu đã duyệt cần đủ 2 đầu khoảng ngày duyệt. */
export function isRequestReady(request: ReportRequest): boolean {
  if (request.type !== 'APPROVED_TICKETS') {
    return true
  }
  return request.filter.reviewedFrom !== null && request.filter.reviewedTo !== null
}

/** Lý do khóa nút Xuất, cùng câu với backend; null khi xuất được. */
export function exportBlockReason(format: ReportFormat, total: number): string | null {
  const maxRows = MAX_ROWS[format]
  if (total <= maxRows) {
    return null
  }
  const advice = format === 'PDF' ? 'hãy chọn Excel hoặc thu hẹp bộ lọc' : 'hãy thu hẹp bộ lọc'
  const formatLabel = format === 'PDF' ? 'PDF' : 'Excel'
  return `Báo cáo có ${formatNumber(total)} dòng. ${formatLabel} tối đa ${formatNumber(maxRows)} dòng, ${advice}`
}

/** Lựa chọn của ô Người duyệt: "Trần Minh Khoa · Chi nhánh Tân Phú"; không có chi nhánh thì chỉ họ tên. */
export function reviewerLabel(reviewer: ReportReviewer): string {
  return reviewer.branchName === null ? reviewer.fullName : `${reviewer.fullName} · ${reviewer.branchName}`
}

/**
 * "5 dòng đầu · ước tính 724 dòng"; chưa có số đếm thì chỉ "5 dòng đầu". Từ 5 dòng trở xuống thì bảng đã đủ mọi dòng
 * nên chỉ "Ước tính 4 dòng"; không có dòng nào thì "Không có dòng nào".
 */
export function previewCaption(total: number | undefined): string {
  if (total === undefined) {
    return '5 dòng đầu'
  }
  if (total === 0) {
    return 'Không có dòng nào'
  }
  return total <= 5 ? `Ước tính ${formatNumber(total)} dòng` : `5 dòng đầu · ước tính ${formatNumber(total)} dòng`
}

/** Ngày của DatePicker → "2026-10-19", dạng backend nhận. */
export function toIsoDate(date: Dayjs): string {
  return date.format('YYYY-MM-DD')
}

/** Khoảng ngày của RangePicker → 2 đầu dạng "2026-10-19"; xóa khoảng ngày thì cả 2 đầu là null. */
export function toIsoRange(range: [Dayjs | null, Dayjs | null] | null): [string | null, string | null] {
  const [from, to] = range ?? [null, null]
  return [from === null ? null : toIsoDate(from), to === null ? null : toIsoDate(to)]
}

/** 2 đầu "2026-10-19" → giá trị của RangePicker; thiếu một đầu thì ô trống. */
export function toPickerRange(from: string | null, to: string | null): [Dayjs, Dayjs] | null {
  return from === null || to === null ? null : [dayjs(from), dayjs(to)]
}
