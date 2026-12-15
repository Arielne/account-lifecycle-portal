// Gọi API Xuất báo cáo (CN-19, spec báo cáo mục 4). Backend tự kiểm quyền (QT-07), tự đếm lại số dòng khi xuất, che
// CCCD trong file (QT-06); xem trước không trả CCCD.
import { httpClient } from '../../api/httpClient.ts'
import type { AccountStatus } from '../../components/accountStatus.ts'
import type { TicketType } from '../../components/ticketType.ts'
import { fileNameOf, type DownloadedFile } from '../importbatch/importApi.ts'
import { readJsonErrorBody } from '../ticket/ticketApi.ts'

/** 3 báo cáo của mục 5: Danh sách tài khoản, Tài khoản ngủ đông, Phiếu đã duyệt. */
export type ReportType = 'ACCOUNTS' | 'DORMANT_ACCOUNTS' | 'APPROVED_TICKETS'

export type ReportFormat = 'XLSX' | 'PDF'

export type ReportGroupBy = 'STATUS' | 'BRANCH'

/** Bộ lọc mục 5.1. Ngày dạng "2026-10-19"; null là không lọc; statuses rỗng là mọi trạng thái. */
export interface AccountReportFilter {
  statuses: AccountStatus[]
  branchId: number | null
  openedFrom: string | null
  openedTo: string | null
  groupBy: ReportGroupBy
}

/** Bộ lọc mục 5.2. */
export interface DormantReportFilter {
  branchId: number | null
  accountTypeId: number | null
  dormantFrom: string | null
  dormantTo: string | null
}

/** Bộ lọc mục 5.3. Khoảng ngày duyệt bắt buộc: thiếu một đầu thì màn chưa gọi API. */
export interface ApprovedTicketReportFilter {
  reviewedFrom: string | null
  reviewedTo: string | null
  type: TicketType | null
  reviewerId: number | null
}

/** Bộ lọc của cả 3 báo cáo: đổi qua lại giữa các báo cáo không mất bộ lọc đã chọn. */
export interface ReportFilters {
  ACCOUNTS: AccountReportFilter
  DORMANT_ACCOUNTS: DormantReportFilter
  APPROVED_TICKETS: ApprovedTicketReportFilter
}

/** Một lần xem trước hoặc xuất: báo cáo nào, kèm bộ lọc của đúng báo cáo đó. */
export type ReportRequest =
  | { type: 'ACCOUNTS'; filter: AccountReportFilter }
  | { type: 'DORMANT_ACCOUNTS'; filter: DormantReportFilter }
  | { type: 'APPROVED_TICKETS'; filter: ApprovedTicketReportFilter }

export interface AccountReportRow {
  accountNumber: string
  customerName: string
  accountTypeName: string
  status: AccountStatus
  branchName: string
  openedAt: string | null
}

export interface DormantReportRow {
  accountNumber: string
  customerName: string
  accountTypeName: string
  branchName: string
  lastTransactionAt: string
  /** Rỗng khi tài khoản không có dòng lịch sử chuyển sang Ngủ đông. */
  dormantSince: string | null
}

export interface ApprovedTicketReportRow {
  code: string
  /** Tên loại phiếu; Gỡ phong tỏa từ Ngủ đông là "Kích hoạt lại". */
  typeLabel: string
  /** Số tài khoản, hoặc "Theo lô · N tài khoản" với phiếu lô. */
  accountText: string
  branchName: string
  creatorName: string
  reviewerName: string | null
  reviewedAt: string
}

export type ReportRow = AccountReportRow | DormantReportRow | ApprovedTicketReportRow

/** 5 dòng đầu và tổng số dòng theo bộ lọc lúc xem. */
export interface ReportPreview {
  rows: ReportRow[]
  total: number
}

/** Người đã từng duyệt phiếu, cho bộ lọc Người duyệt. */
export interface ReportReviewer {
  id: number
  fullName: string
  branchName: string | null
}

export const REPORT_PREVIEW_QUERY_KEY = 'reportPreview'
export const REPORT_REVIEWERS_QUERY_KEY = ['reportReviewers']

const REPORT_PATHS: Record<ReportType, string> = {
  ACCOUNTS: 'accounts',
  DORMANT_ACCOUNTS: 'dormant-accounts',
  APPROVED_TICKETS: 'approved-tickets',
}

export async function fetchReportPreview(request: ReportRequest): Promise<ReportPreview> {
  const response = await httpClient.post<ReportPreview>(`/api/reports/${REPORT_PATHS[request.type]}/preview`,
    request.filter)
  return response.data
}

export async function fetchReportReviewers(): Promise<ReportReviewer[]> {
  const response = await httpClient.get<ReportReviewer[]>('/api/reports/reviewers')
  return response.data
}

/**
 * Tạo file và nhận về trong cùng request, dạng Blob như giấy tờ của phiếu (QT-10). Lỗi (ví dụ quá số dòng) thì đổi
 * thân lỗi Blob thành JSON để readApiError đọc được câu của backend. Tên file lấy từ header Content-Disposition.
 */
export async function exportReport(request: ReportRequest, format: ReportFormat): Promise<DownloadedFile> {
  const path = REPORT_PATHS[request.type]
  try {
    const response = await httpClient.post<Blob>(`/api/reports/${path}/export`, request.filter, {
      params: { format },
      responseType: 'blob',
    })
    const fallbackName = `${path}.${format === 'PDF' ? 'pdf' : 'xlsx'}`
    return { file: response.data, fileName: fileNameOf(response.headers['content-disposition'], fallbackName) }
  } catch (error) {
    await readJsonErrorBody(error)
    throw error
  }
}
