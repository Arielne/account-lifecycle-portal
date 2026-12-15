// Tên file khi tải file từ API: đọc từ header Content-Disposition, thiếu hoặc lạ thì dùng tên dự phòng.
import { describe, expect, it } from 'vitest'
import { fileNameOf } from './importApi.ts'

describe('fileNameOf', () => {
  it('Đọc tên tiếng Việt trong filename*=UTF-8\'\'...', () => {
    const header = 'attachment; filename="danh-sach_loi.xlsx"; filename*=UTF-8\'\'danh-s%C3%A1ch_l%E1%BB%97i.xlsx'
    expect(fileNameOf(header, 'du-phong.xlsx')).toBe('danh-sách_lỗi.xlsx')
  })

  it('Không có header, không có filename*, hoặc mã hóa hỏng thì dùng tên dự phòng', () => {
    expect(fileNameOf(undefined, 'du-phong.xlsx')).toBe('du-phong.xlsx')
    expect(fileNameOf('attachment; filename="a.xlsx"', 'du-phong.xlsx')).toBe('du-phong.xlsx')
    expect(fileNameOf('attachment; filename*=UTF-8\'\'%E0%A4%A.xlsx', 'du-phong.xlsx')).toBe('du-phong.xlsx')
  })
})
