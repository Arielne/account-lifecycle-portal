// Chữ hiển thị riêng của màn Tổng quan (CN-06, spec Tổng quan mục 3 và 6.2): dòng chào và "đối tượng" của một phiếu.
import type { Dayjs } from 'dayjs'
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
 * khoản, như màn Chờ duyệt. Phiếu lô không có họ tên, số tài khoản nên trả null.
 */
export function ticketTarget(ticket: DashboardTicket): string | null {
  if (ticket.customerName === null) {
    return null
  }
  const accountText = ticket.newCustomer ? 'Khách hàng mới' : ticket.accountNumber
  return `${ticket.customerName} · ${accountText}`
}