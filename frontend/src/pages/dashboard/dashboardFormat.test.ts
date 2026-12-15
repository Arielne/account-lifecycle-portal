// Test cho chữ của màn Tổng quan (spec Tổng quan mục 8, test 18): dòng chào và đối tượng của phiếu.
import dayjs from 'dayjs'
import { describe, expect, it } from 'vitest'
import type { DashboardTicket } from './dashboardApi.ts'
import { formatGreetingDate, shortTicketTarget, ticketTarget } from './dashboardFormat.ts'

const TICKET: DashboardTicket = {
  id: 1,
  code: 'PYC-2026-0001',
  type: 'PHONG_TOA',
  fromStatus: 'ACTIVE',
  newCustomer: false,
  accountNumber: '1020000005',
  customerName: 'Đỗ Thị Bình',
  batchFileName: null,
  batchRowCount: null,
}

describe('dashboardFormat', () => {
  it('Ngày 19/10/2026 đổi sang "Thứ Hai, 19/10/2026"; Chủ Nhật có chữ hoa đầu', () => {
    // Chuẩn bị, chạy, kiểm tra kết quả
    expect(formatGreetingDate(dayjs('2026-10-19'))).toBe('Thứ Hai, 19/10/2026')
    expect(formatGreetingDate(dayjs('2026-10-25'))).toBe('Chủ Nhật, 25/10/2026')
  })

  it('Đối tượng phiếu: họ tên, số tài khoản; khách mới ghi "Khách hàng mới"; phiếu lô ghi số khách, tên file', () => {
    // Chuẩn bị
    const newCustomerTicket = { ...TICKET, newCustomer: true, accountNumber: '1030000001' }
    const batchTicket = {
      ...TICKET,
      type: 'MO_TK_THEO_LO' as const,
      accountNumber: null,
      customerName: null,
      batchFileName: 'danh-sach.xlsx',
      batchRowCount: 1186,
    }

    // Chạy, kiểm tra kết quả
    expect(ticketTarget(TICKET)).toBe('Đỗ Thị Bình · 1020000005')
    expect(ticketTarget(newCustomerTicket)).toBe('Đỗ Thị Bình · Khách hàng mới')
    expect(ticketTarget(batchTicket)).toBe('1.186 khách · danh-sach.xlsx')
    expect(shortTicketTarget(TICKET)).toBe('Đỗ Thị Bình')
    expect(shortTicketTarget(batchTicket)).toBe('1.186 khách · danh-sach.xlsx')
  })
})