// Hàm thử lại dùng chung cho useQuery: lỗi 4xx gọi lại vẫn lỗi nên báo ngay; mất mạng hay lỗi 5xx thì thử lại tối đa
// 3 lần như mặc định của TanStack Query.
import { AxiosError, AxiosHeaders } from 'axios'
import { describe, expect, it } from 'vitest'
import { retryUnlessClientError } from './apiError.ts'

/** Lỗi có mã HTTP như axios ném ra khi backend trả lỗi. */
function httpError(status: number): AxiosError {
  const headers = new AxiosHeaders()
  return new AxiosError('Request failed', 'ERR_BAD_REQUEST', { headers }, null, {
    status,
    statusText: 'Error',
    headers: {},
    config: { headers },
    data: { status, message: 'Lỗi', fieldErrors: [] },
  })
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
