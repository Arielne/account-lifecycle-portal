// Đọc lỗi dạng chung của backend (spec admin mục 3) và hiện cho người dùng (module common).
// Lỗi có fieldErrors thì đưa vào đúng ô của Form; lỗi khác hiện message.error với câu của backend.
import axios from 'axios'
import type { FormInstance } from 'antd'
import type { MessageInstance } from 'antd/es/message/interface'
import { isUnauthorizedError } from './httpClient.ts'

/** Lỗi của một ô: tên trường trùng tên ô trong Form (cũng là tên trong JSON gửi lên). */
export interface ApiFieldError {
  field: string
  message: string
}

/** Thân lỗi mọi API trả về: mã HTTP, câu thông báo tiếng Việt, lỗi từng ô (rỗng nếu không có). */
export interface ApiErrorResponse {
  status: number
  message: string
  fieldErrors: ApiFieldError[]
}

const SYSTEM_ERROR_MESSAGE = 'Lỗi hệ thống. Vui lòng thử lại sau.'

/**
 * Hàm retry cho useQuery: lỗi 4xx (không có, không được xem...) gọi lại vẫn lỗi nên báo ngay; mất mạng hay lỗi 5xx
 * thì thử lại tối đa 3 lần như mặc định của TanStack Query.
 */
export function retryUnlessClientError(failureCount: number, error: Error): boolean {
  const status = axios.isAxiosError(error) ? error.response?.status : undefined
  return failureCount < 3 && (status === undefined || status >= 500)
}

/** Thân lỗi dạng chung; null khi lỗi không đến từ backend (mất mạng, backend tắt...). */
export function readApiError(error: unknown): ApiErrorResponse | null {
  if (axios.isAxiosError<ApiErrorResponse>(error) && error.response?.data?.message) {
    return error.response.data
  }
  return null
}

/**
 * Hiện lỗi của một lần gọi API ghi. Có form và lỗi có fieldErrors thì gắn lỗi vào từng ô; ô không có trên màn (form
 * nhiều bước, ô nằm ở bước trước) thì câu lỗi hiện bằng message.error. Còn lại hiện message.error với câu của backend.
 * Lỗi 401 bỏ qua vì httpClient đã mở hộp thoại phiên hết hạn.
 */
export function showApiError(error: unknown, messageApi: MessageInstance, form?: FormInstance) {
  if (isUnauthorizedError(error)) {
    return
  }
  const apiError = readApiError(error)
  if (form && apiError && apiError.fieldErrors.length > 0) {
    // getFieldsError trả mọi ô đang có trên màn, kể cả ô không lỗi.
    const shownFields = new Set(form.getFieldsError().map((field) => field.name.join('.')))
    const hiddenErrors = apiError.fieldErrors.filter((fieldError) => !shownFields.has(fieldError.field))
    form.setFields(toFormFieldErrors(apiError.fieldErrors))
    if (hiddenErrors.length > 0) {
      messageApi.error(hiddenErrors.map((fieldError) => fieldError.message).join('. '))
    }
    return
  }
  messageApi.error(apiError?.message ?? SYSTEM_ERROR_MESSAGE)
}

/**
 * Gom lỗi theo ô (một ô có thể có nhiều lỗi) thành dạng form.setFields cần: { name, errors }. Ô nằm trong nhóm được
 * backend ghi có dấu chấm ("newCustomer.cccd"), còn Form gọi bằng mảng (['newCustomer', 'cccd']).
 */
function toFormFieldErrors(fieldErrors: ApiFieldError[]) {
  const errorsByField = new Map<string, string[]>()
  for (const fieldError of fieldErrors) {
    const errors = errorsByField.get(fieldError.field) ?? []
    errors.push(fieldError.message)
    errorsByField.set(fieldError.field, errors)
  }
  return Array.from(errorsByField, ([field, errors]) => ({ name: field.split('.'), errors }))
}