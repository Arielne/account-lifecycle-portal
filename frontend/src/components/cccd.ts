// Che số CCCD trên ô nhập (QT-05), dùng chung cho CccdInput và ô tìm khách hàng.

/** Đủ 12 số thì giữ 4 số đầu, 4 số cuối; chưa đủ thì để nguyên (người dùng cần thấy mình đang gõ dở). */
export function maskCccd(cccd: string): string {
  if (cccd.length !== 12) {
    return cccd
  }
  return `${cccd.slice(0, 4)}****${cccd.slice(8)}`
}
