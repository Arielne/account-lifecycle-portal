// Test 29 của spec phiếu: đổi số phút chờ sang chữ; nhãn "Gửi lại lần N" theo D1.
import { describe, expect, it } from 'vitest'
import {
  batchSummary,
  formatWaitingTime,
  historyActionText,
  historyNoteText,
  resubmitLabel,
} from './ticketFormat.ts'

describe('formatWaitingTime', () => {
  it('Dưới 1 phút là "Vừa gửi"; dưới 1 giờ ghi phút; dưới 1 ngày ghi giờ; từ 1 ngày ghi ngày và giờ', () => {
    // Chuẩn bị, chạy, kiểm tra kết quả
    expect(formatWaitingTime(0)).toBe('Vừa gửi')
    expect(formatWaitingTime(20)).toBe('20 phút')
    expect(formatWaitingTime(1200)).toBe('20 giờ')
    expect(formatWaitingTime(4080)).toBe('2 ngày 20 giờ')
    expect(formatWaitingTime(2880)).toBe('2 ngày')
  })
})

describe('historyNoteText', () => {
  it('Từ chối, hủy ghi "Lý do:"; ghi chú giấy tờ khi gửi lại để nguyên (không phải lý do)', () => {
    // Chuẩn bị, chạy, kiểm tra kết quả
    expect(historyNoteText('REJECTED', 'Thiếu chữ ký')).toBe('Lý do: Thiếu chữ ký')
    expect(historyNoteText('CANCELLED', 'Khách đổi ý')).toBe('Lý do: Khách đổi ý')
    expect(historyNoteText('RESUBMITTED', 'Bỏ giấy tờ: a.pdf')).toBe('Bỏ giấy tờ: a.pdf')
  })
})

describe('historyActionText', () => {
  it('Từ chối không có người làm là Hệ thống trả về phiếu lô; các bước khác giữ chữ thường', () => {
    // Chuẩn bị, chạy, kiểm tra kết quả
    expect(historyActionText('REJECTED', null)).toBe('trả về phiếu')
    expect(historyActionText('REJECTED', 'Trần Minh Khoa')).toBe('từ chối phiếu')
    expect(historyActionText('COMPLETED', null)).toBe('gửi mail kết quả, phiếu hoàn tất')
  })
})

describe('resubmitLabel', () => {
  it('D1: gửi lần đầu không có nhãn; gửi lần 2 là "Gửi lại lần 1"', () => {
    // Chuẩn bị, chạy, kiểm tra kết quả
    expect(resubmitLabel(1)).toBeNull()
    expect(resubmitLabel(2)).toBe('Gửi lại lần 1')
    expect(resubmitLabel(3)).toBe('Gửi lại lần 2')
  })
})

describe('batchSummary', () => {
  it('Phiếu lô ghi số khách (dấu chấm ngăn hàng nghìn) và tên file', () => {
    expect(batchSummary(1186, 'danh-sach.xlsx')).toBe('1.186 khách · danh-sach.xlsx')
    expect(batchSummary(null, null)).toBe('0 khách · ')
  })
})