// Gọi 3 API của màn Tổng quan (CN-06, spec Tổng quan mục 5). Mỗi khối một API; backend vẫn tự kiểm quyền (QT-07).
import { httpClient } from '../../api/httpClient.ts'
import type { AccountStatus } from '../../components/accountStatus.ts'
import type { TicketStatus } from '../../components/ticketStatus.ts'
import type { TicketType } from '../../components/ticketType.ts'

/**
 * Phần chung của mọi dòng phiếu trên Tổng quan. accountNumber, customerName rỗng với phiếu lô; batchFileName,
 * batchRowCount (tên file, số khách còn trong phiếu) chỉ có với phiếu lô.
 */
export interface DashboardTicket {
  id: number
  code: string
  type: TicketType
  fromStatus: AccountStatus | null
  newCustomer: boolean
  accountNumber: string | null
  customerName: string | null
  batchFileName: string | null
  batchRowCount: number | null
}

/** Phiếu chờ người xem duyệt (khối 2). */
export interface ReviewTicket extends DashboardTicket {
  createdByName: string
  lastSubmittedAt: string
  waitingMinutes: number
}

/** Phiếu Bị từ chối do người xem tạo (khối 1). */
export interface RejectedTicket extends DashboardTicket {
  lastSubmittedAt: string
  rejectReason: string | null
  reviewedByName: string | null
  reviewedAt: string | null
}

/** Phiếu Chờ duyệt do người xem tạo (khối 4); overdue do backend tính, React không tự so 24 giờ. */
export interface WaitingTicket extends DashboardTicket {
  submitCount: number
  waitingMinutes: number
  overdue: boolean
}

/** Phiếu Đã duyệt hoặc Hoàn tất do người xem tạo (khối 4, "Xong gần đây"). */
export interface DoneTicket extends DashboardTicket {
  status: TicketStatus
  reviewedAt: string | null
}

export interface PendingReviewData {
  pendingCount: number
  overdueCount: number
  overdueTickets: ReviewTicket[]
  otherTickets: ReviewTicket[]
}

export interface MyTicketsData {
  rejectedCount: number
  rejectedTickets: RejectedTicket[]
  waitingCount: number
  waitingTickets: WaitingTicket[]
  recentDoneTickets: DoneTicket[]
}

export interface AccountStatusData {
  total: number
  /** Luôn đủ 5 trạng thái theo thứ tự mục 2.1 của file chức năng. */
  counts: { status: AccountStatus; count: number }[]
}

// Khối 1 và 4 dùng chung một khóa nên TanStack Query chỉ gọi my-tickets một lần.
export const DASHBOARD_PENDING_REVIEW_QUERY_KEY = ['dashboard', 'pending-review']
export const DASHBOARD_MY_TICKETS_QUERY_KEY = ['dashboard', 'my-tickets']
export const DASHBOARD_ACCOUNT_STATUS_QUERY_KEY = ['dashboard', 'account-status']

export async function fetchDashboardPendingReview(): Promise<PendingReviewData> {
  const response = await httpClient.get<PendingReviewData>('/api/dashboard/pending-review')
  return response.data
}

export async function fetchDashboardMyTickets(): Promise<MyTicketsData> {
  const response = await httpClient.get<MyTicketsData>('/api/dashboard/my-tickets')
  return response.data
}

export async function fetchDashboardAccountStatus(): Promise<AccountStatusData> {
  const response = await httpClient.get<AccountStatusData>('/api/dashboard/account-status')
  return response.data
}