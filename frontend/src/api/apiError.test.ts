// Hàm thử lại dùng chung cho useQuery: lỗi 4xx gọi lại vẫn lỗi nên báo ngay; mất mạng hay lỗi 5xx thì thử lại tối đa
// 3 lần như mặc định của TanStack Query. Hiện lỗi của API ghi: lỗi từng ô vào đúng ô, ô không có trên màn thì báo bằng
// message.
import type { FormInstance } from 'antd'
import type { MessageInstance } from 'antd/es/message/interface'
import { AxiosError, AxiosHeaders } from 'axios'
import { describe, expect, it, vi } from 'vitest'
import { retryUnlessClientError, showApiError, type ApiFieldError } from './apiError.ts'

/** Lỗi có mã HTTP như axios ném ra khi backend trả lỗi. */
function httpError(status: number, fieldErrors: ApiFieldError[] = []): AxiosError {
  const headers = new AxiosHeaders()
  return new AxiosError('Request failed', 'ERR_BAD_REQUEST', { headers }, null, {
    status,
    statusText: 'Error',
    headers: {},
    config: { headers },
    data: { status, message: 'Lỗi', fieldErrors },
  })
}

/** Form giả đang hiện các ô trong shownFields (tên ô dạng mảng), ghi lại lỗi được gắn vào từng ô. */
function fakeForm(shownFields: string[][]) {
  const setFields = vi.fn()
  const getFieldsError = () => shownFields.map((name) => ({ name, errors: [], warnings: [] }))
  return { form: { setFields, getFieldsError } as unknown as FormInstance, setFields }
}

function fakeMessage() {
  const error = vi.fn()
  return { messageApi: { error } as unknown as MessageInstance, error }
}

describe('retryUnlessClientError', () => {
  it('Lỗi 4xx (403, 404) thì không thử lại', () => {
    expect(retryUnlessClientError(0, httpError(403))).toBe(false)
    expect(retryUnlessClientError(0, httpError(404))).toBe(false)
  })

  it('Lỗi 5xx hay mất mạng thì thử lại, tối đa 3 lần', () => {
    const networkError = new AxiosError('Network Error', 'ERR_NETWORK')

    expect(retryUnlessClientError(0, httpError(500))).toBe(true)
    expect(retryUnlessClientError(2, networkError)).toBe(true)
    expect(retryUnlessClientError(3, httpError(503))).toBe(false)
    expect(retryUnlessClientError(3, networkError)).toBe(false)
  })
})

describe('showApiError', () => {
  it('Ô nằm trong nhóm (newCustomer.cccd) và đang có trên màn: lỗi gắn đúng ô đó, không hiện thêm message', () => {
    // Chuẩn bị
    const { form, setFields } = fakeForm([['newCustomer', 'cccd'], ['reason']])
    const { messageApi, error } = fakeMessage()

    // Chạy
    showApiError(httpError(400, [
      { field: 'newCustomer.cccd', message: 'Số CCCD phải đủ 12 chữ số' },
      { field: 'reason', message: 'Lý do tối đa 500 ký tự' },
    ]), messageApi, form)

    // Kiểm tra kết quả
    expect(setFields).toHaveBeenCalledWith([
      { name: ['newCustomer', 'cccd'], errors: ['Số CCCD phải đủ 12 chữ số'] },
      { name: ['reason'], errors: ['Lý do tối đa 500 ký tự'] },
    ])
    expect(error).not.toHaveBeenCalled()
  })

  it('Ô không có trên màn (form nhiều bước): câu lỗi hiện bằng message để người dùng biết vì sao chưa gửi được', () => {
    // Chuẩn bị: bước cuối chỉ có ô xác nhận
    const { form } = fakeForm([['confirmed']])
    const { messageApi, error } = fakeMessage()

    // Chạy
    showApiError(httpError(400, [
      { field: 'newCustomer.dateOfBirth', message: 'Ngày sinh phải trước hôm nay' },
      { field: 'reason', message: 'Lý do tối đa 500 ký tự' },
    ]), messageApi, form)

    // Kiểm tra kết quả
    expect(error).toHaveBeenCalledWith('Ngày sinh phải trước hôm nay. Lý do tối đa 500 ký tự')
  })
})
