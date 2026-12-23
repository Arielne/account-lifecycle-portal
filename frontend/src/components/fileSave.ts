// Lưu file tải qua httpClient (Blob) về máy, dùng chung cho giấy tờ của phiếu và các file của màn Import.
// Blob: nội dung file nằm trong bộ nhớ của trình duyệt. URL.createObjectURL tạo một đường dẫn tạm (blob:...) trỏ tới
// Blob đó, để hiện trong tab mới hoặc lưu thành file.

// Đường dẫn tạm giữ file trong bộ nhớ nên dùng xong phải xóa. Lưu file: xóa sau 1 phút, khi trình duyệt chắc chắn đã
// đọc xong. Xem file ở tab khác: xóa khi tab đó đóng, cứ 5 giây xem lại một lần.
const SAVE_LIFETIME_MS = 60_000
const TAB_CHECK_INTERVAL_MS = 5_000

/**
 * Hiện file trong một tab đã mở sẵn. Đường dẫn tạm sống tới khi tab đó đóng (hoặc trang này đóng), để người xem tải lại
 * tab hay bấm lưu trong trình xem PDF vẫn được.
 */
export function showFileInTab(file: Blob, tab: Window) {
  const url = URL.createObjectURL(file)
  tab.location.href = url
  const timer = window.setInterval(() => {
    if (tab.closed) {
      window.clearInterval(timer)
      URL.revokeObjectURL(url)
    }
  }, TAB_CHECK_INTERVAL_MS)
}

/** Lưu file về máy: tạo một link tạm có thuộc tính download (tên file khi lưu), bấm vào link rồi gỡ đi. */
export function saveFile(file: Blob, fileName: string) {
  const url = URL.createObjectURL(file)
  window.setTimeout(() => URL.revokeObjectURL(url), SAVE_LIFETIME_MS)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  document.body.appendChild(link)
  link.click()
  link.remove()
}
