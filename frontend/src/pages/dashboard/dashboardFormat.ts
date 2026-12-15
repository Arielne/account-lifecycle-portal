// Chữ hiển thị riêng của màn Tổng quan (CN-06, spec Tổng quan mục 3 và 6.2): dòng chào và "đối tượng" của một phiếu.
import type { Dayjs } from 'dayjs'
import { batchSummary } from '../ticket/ticketFormat.ts'
import type { DashboardTicket } from './dashboardApi.ts'

/** Mỗi danh sách trên Tổng quan tối đa 5 dòng (E6); danh sách phiếu đã được backend cắt sẵn. */
export const DASHBOARD_LIST_LIMIT = 5

// dayjs().day() trả 0 cho Chủ Nhật, 1 cho Thứ Hai... Tự ghi tên thứ để không phụ thuộc locale của dayjs.
const WEEKDAY_NAMES = ['Chủ Nhật', 'Thứ Hai', 'Thứ Ba', 'Thứ Tư', 'Thứ Năm', 'Thứ Sáu', 'Thứ Bảy']

/** Ngày cho dòng chào: 19/10/2026 → "Thứ Hai, 19/10/2026". Chỉ để chào, không dùng để tính gì. */
export function formatGreetingDate(date: Dayjs): string {
  return `${WEEKDAY_NAMES[date.day()]}, ${date.format('DD/MM/YYYY')}`
}

/**
 * Đối tượng của phiếu: "<họ tên khách> · <số tài khoản>"; phiếu mở cho khách mới ghi "Khách hàng mới" thay số tài
 * khoản, như màn Chờ duyệt. Phiếu lô ghi "186 khách · danh-sach.xlsx" (spec import mục 10.4).
 */
export function ticketTarget(ticket: DashboardTicket): string | null {
  if (ticket.batchFileName !== null) {
    return batchSummary(ticket.batchRowCount, ticket.batchFileName)
  }
  if (ticket.customerName === null) {
    return null
  }
  const accountText = ticket.newCustomer ? 'Khách hàng mới' : ticket.accountNumber
  return `${ticket.customerName} · ${accountText}`
}

/** Đối tượng gọn cho các dòng ngắn: họ tên khách; phiếu lô là "186 khách · danh-sach.xlsx". */
export function shortTicketTarget(ticket: DashboardTicket): string | null {
  if (ticket.batchFileName !== null) {
    return batchSummary(ticket.batchRowCount, ticket.batchFileName)
  }
  return ticket.customerName
}