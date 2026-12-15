// Lô import của một phiếu lô ở trang chi tiết phiếu (spec import mục 10.3). Phần Nội dung lô và nút Duyệt dùng chung
// một khóa nên chỉ gọi API một lần.
import { useQuery } from '@tanstack/react-query'
import type { TicketDetail } from '../ticket/ticketApi.ts'
import { fetchImportBatch, IMPORT_BATCH_QUERY_KEY } from './importApi.ts'

/**
 * Khóa có trạng thái và số lần gửi của phiếu: duyệt, từ chối, gửi lại, hủy xong thì trang tải lại phiếu, khóa đổi
 * nên lô cũng tự tải lại (số dòng đã tạo, đã bỏ).
 */
export function ticketBatchKey(ticket: TicketDetail) {
  return [IMPORT_BATCH_QUERY_KEY, ticket.importBatchId, ticket.status, ticket.submitCount]
}

export function useTicketBatch(ticket: TicketDetail) {
  return useQuery({
    queryKey: ticketBatchKey(ticket),
    queryFn: () => fetchImportBatch(ticket.importBatchId as number),
    enabled: ticket.importBatchId !== null,
  })
}
