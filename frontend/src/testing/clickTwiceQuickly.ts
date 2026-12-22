// Dùng trong test: bấm nút hai lần cách nhau rất ngắn, như người dùng bấm đúp.
import { fireEvent } from '@testing-library/react'

/**
 * Lần bấm sau rơi vào lúc các ô đã kiểm xong mà nút chưa kịp khóa. Vòng lặp chỉ chạy hết các promise đang chờ (kiểm ô),
 * chưa tới lượt React vẽ lại nút.
 */
export async function clickTwiceQuickly(button: HTMLElement) {
  fireEvent.click(button)
  for (let i = 0; i < 50; i++) {
    await Promise.resolve()
  }
  fireEvent.click(button)
}
