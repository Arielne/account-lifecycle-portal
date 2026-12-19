// QueryClient của app: nơi TanStack Query giữ cache kết quả gọi API. Test cần chạy như app thật thì dùng hàm này.
import { QueryClient } from '@tanstack/react-query'
import { retryUnlessClientError } from './apiError.ts'

/** Lỗi 4xx (không có, không được xem...) báo ngay, không gọi lại; mất mạng hay lỗi 5xx thì thử lại tối đa 3 lần. */
export function createQueryClient(): QueryClient {
  return new QueryClient({ defaultOptions: { queries: { retry: retryUnlessClientError } } })
}
