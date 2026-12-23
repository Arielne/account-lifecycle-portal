// Bảng danh sách có bề rộng tối thiểu để khung hẹp thì cuộn ngang; cột Thao tác đứng yên ở mép phải, trừ điện thoại.
// jsdom không tính bề rộng thật, nên test chỉ kiểm style và class AntD gắn vào bảng.
import { render, screen } from '@testing-library/react'
import type { TableColumnsType } from 'antd'
import { describe, expect, it, onTestFinished, vi } from 'vitest'
import ListTable from './ListTable.tsx'

const COLUMNS: TableColumnsType<{ name: string }> = [
  { title: 'Họ tên', dataIndex: 'name' },
  { title: 'Thao tác', key: 'actions', fixed: 'end', render: () => 'Xem' },
]

/** Hiện bảng khi mọi câu hỏi bề rộng cửa sổ đều khớp (máy tính) hoặc đều không khớp (điện thoại). */
function renderTable(matches: boolean) {
  const originalMatchMedia = window.matchMedia
  onTestFinished(() => {
    vi.stubGlobal('matchMedia', originalMatchMedia)
  })
  vi.stubGlobal('matchMedia', (query: string) => ({ ...originalMatchMedia(query), matches }))
  render(<ListTable rowKey="name" columns={COLUMNS} dataSource={[{ name: 'Đỗ Thị Bình' }]} />)
}

describe('ListTable', () => {
  it('Máy tính: bảng rộng ít nhất 930px, chia cột theo nội dung, cột Thao tác đứng yên ở mép phải', () => {
    // Chuẩn bị, chạy
    renderTable(true)

    // Kiểm tra kết quả
    expect(screen.getByRole('table')).toHaveStyle({ width: '930px', tableLayout: 'auto' })
    expect(screen.getByRole('cell', { name: 'Xem' })).toHaveClass('ant-table-cell-fix-end')
  })

  it('Điện thoại: bảng vẫn cuộn ngang nhưng cột Thao tác cuộn cùng, không che các cột khác', () => {
    // Chuẩn bị, chạy
    renderTable(false)

    // Kiểm tra kết quả
    expect(screen.getByRole('table')).toHaveStyle({ width: '930px' })
    expect(screen.getByRole('cell', { name: 'Xem' })).not.toHaveClass('ant-table-cell-fix-end')
  })
})
