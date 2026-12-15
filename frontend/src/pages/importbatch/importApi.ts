// Gọi API import theo lô (CN-18, spec import mục 5). Backend tự kiểm quyền (QT-07), lấy người tải lên và chi nhánh
// từ hồ sơ người đang đăng nhập (QT-04), che CCCD trước khi trả về (QT-06).
import { httpClient } from '../../api/httpClient.ts'
import type { TicketStatus } from '../../components/ticketStatus.ts'
import { readJsonErrorBody } from '../ticket/ticketApi.ts'

/** CHECKING: đang kiểm tra nền; CHECKED: xong, chưa gửi; SUBMITTED: đã gửi thành phiếu lô; FAILED: dừng giữa chừng. */
export type ImportBatchStatus = 'CHECKING' | 'CHECKED' | 'SUBMITTED' | 'FAILED'

/** Kết quả một dòng: hợp lệ, lỗi, đã bỏ khỏi phiếu lô, đã tạo khách và tài khoản. */
export type ImportRowResult = 'VALID' | 'ERROR' | 'EXCLUDED' | 'CREATED'

/** Lọc dòng: VALID, ERROR ở màn Import; TICKET là các dòng thuộc phiếu lô (hợp lệ, đã bỏ, đã tạo) ở trang 2.4. */
export type ImportRowScope = 'VALID' | 'ERROR' | 'TICKET'

export interface ImportAccountTypeCount {
  name: string
  count: number
}

/** Một lô (GET /api/imports/{id}); lô chưa gửi thì ticketId, ticketCode rỗng, rowCounts, accountTypes trống. */
export interface ImportBatch {
  id: number
  status: ImportBatchStatus
  fileName: string
  totalRows: number
  checkedRows: number
  validRows: number
  errorRows: number
  creatorName: string
  createdAt: string
  checkedAt: string | null
  /** Lý do lô FAILED, ví dụ backend khởi động lại giữa chừng. */
  failureReason: string | null
  ticketId: number | null
  ticketCode: string | null
  ticketStatus: TicketStatus | null
  requestingUnit: string | null
  /** Số dòng theo kết quả; kết quả không có dòng nào thì không có khóa đó. */
  rowCounts: Partial<Record<ImportRowResult, number>>
  /** Số khách theo loại tài khoản, nhiều ở trên (Nội dung lô ở trang 2.4). */
  accountTypes: ImportAccountTypeCount[]
}

/** Một dòng của lô; ô sai lưu rỗng kèm lý do; CCCD đã che, không có điện thoại, email. */
export interface ImportRow {
  id: number
  rowNumber: number
  fullName: string | null
  cccd: string | null
  dateOfBirth: string | null
  accountTypeCode: string | null
  accountTypeName: string | null
  result: ImportRowResult
  errorReason: string | null
  /** Có khi dòng đã tạo tài khoản. */
  accountId: number | null
  accountNumber: string | null
}

/** Một trang 10 dòng; total đếm theo bộ lọc, counts là số dòng cả lô theo kết quả. */
export interface ImportRowPage {
  items: ImportRow[]
  total: number
  counts: Partial<Record<ImportRowResult, number>>
}

export interface ImportSubmitted {
  ticketId: number
  ticketCode: string
  rowCount: number
}

/** File tải về: nội dung và tên file backend đặt. */
export interface DownloadedFile {
  file: Blob
  fileName: string
}

export const IMPORT_BATCH_QUERY_KEY = 'importBatch'
export const IMPORT_ROWS_QUERY_KEY = 'importRows'

/** Tải file lên (multipart, phần "file"); trả mã lô, việc kiểm tra từng dòng chạy nền. */
export async function uploadImportFile(file: File): Promise<number> {
  const formData = new FormData()
  formData.append('file', file)
  const response = await httpClient.post<{ id: number }>('/api/imports', formData)
  return response.data.id
}

export async function fetchImportBatch(id: number): Promise<ImportBatch> {
  const response = await httpClient.get<ImportBatch>(`/api/imports/${id}`)
  return response.data
}

/** Một trang dòng của lô; scope bỏ trống là mọi dòng, ô tìm rỗng thì không gửi q. */
export async function fetchImportRows(id: number, scope: ImportRowScope | undefined, q: string, page: number):
  Promise<ImportRowPage> {
  const keyword = q.trim()
  const response = await httpClient.get<ImportRowPage>(`/api/imports/${id}/rows`, {
    params: { result: scope, q: keyword === '' ? undefined : keyword, page },
  })
  return response.data
}

/** Gộp các dòng hợp lệ thành 1 phiếu lô; đơn vị đề nghị rỗng thì không ghi. */
export async function submitImportBatch(id: number, requestingUnit: string): Promise<ImportSubmitted> {
  const unit = requestingUnit.trim()
  const response = await httpClient.post<ImportSubmitted>(`/api/imports/${id}/submit`, {
    requestingUnit: unit === '' ? null : unit,
  })
  return response.data
}

/** Bỏ các dòng đã chọn (có thể không bỏ dòng nào) rồi gửi lại phiếu lô Bị từ chối. */
export async function resubmitImportBatch(id: number, excludedRowIds: number[]): Promise<void> {
  await httpClient.post(`/api/imports/${id}/resubmit`, { excludedRowIds })
}

export function fetchTemplateFile(): Promise<DownloadedFile> {
  return fetchFile('/api/imports/template', 'mau-import-mo-tai-khoan.xlsx')
}

export function fetchErrorFile(id: number, fileName: string): Promise<DownloadedFile> {
  return fetchFile(`/api/imports/${id}/error-file`, fileName)
}

export function fetchOriginalFile(id: number, fileName: string): Promise<DownloadedFile> {
  return fetchFile(`/api/imports/${id}/file`, fileName)
}

/**
 * Tải file qua httpClient như giấy tờ của phiếu (QT-10): hết phiên thì hiện hộp thoại đăng nhập lại; lỗi thì đổi thân
 * lỗi Blob thành JSON để readApiError đọc được câu báo lỗi. Tên file lấy từ header Content-Disposition, không có thì
 * dùng tên dự phòng.
 */
async function fetchFile(url: string, fallbackName: string): Promise<DownloadedFile> {
  try {
    const response = await httpClient.get<Blob>(url, { responseType: 'blob' })
    return { file: response.data, fileName: fileNameOf(response.headers['content-disposition'], fallbackName) }
  } catch (error) {
    await readJsonErrorBody(error)
    throw error
  }
}

/** Tên file trong header dạng filename*=UTF-8''danh-sach_loi.xlsx (tên có dấu được mã hóa %XX). */
export function fileNameOf(header: unknown, fallbackName: string): string {
  if (typeof header !== 'string') {
    return fallbackName
  }
  const match = /filename\*=UTF-8''([^;]+)/i.exec(header)
  if (match === null) {
    return fallbackName
  }
  try {
    return decodeURIComponent(match[1])
  } catch {
    return fallbackName
  }
}
