// Lưu file tải qua httpClient (Blob) về máy, dùng chung cho giấy tờ của phiếu và các file của màn Import.
// Blob: nội dung file nằm trong bộ nhớ của trình duyệt. URL.createObjectURL tạo một đường dẫn tạm (blob:...) trỏ tới
// Blob đó, để hiện trong tab mới hoặc lưu thành file.

// Đường dẫn tạm giữ file trong bộ nhớ; xóa sau 1 phút, khi trình duyệt chắc chắn đã đọc xong file.
const TEMPORARY_URL_LIFETIME_MS = 60_000

/** Đường dẫn tạm (blob:...) tới file trong bộ nhớ; tự xóa sau 1 phút để không giữ file mãi. */
export function temporaryUrl(file: Blob): string {
  const url = URL.createObjectURL(file)
  window.setTimeout(() => URL.revokeObjectURL(url), TEMPORARY_URL_LIFETIME_MS)
  return url
}

/** Lưu file về máy: tạo một link tạm có thuộc tính download (tên file khi lưu), bấm vào link rồi gỡ đi. */
export function saveFile(file: Blob, fileName: string) {
  const link = document.createElement('a')
  link.href = temporaryUrl(file)
  link.download = fileName
  document.body.appendChild(link)
  link.click()
  link.remove()
}
