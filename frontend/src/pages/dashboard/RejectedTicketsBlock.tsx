// Khối 1 của Tổng quan (CN-06, spec Tổng quan mục 6.3): phiếu bị trả lại, cần sửa, của Giao dịch viên. Chỉ hiện khi
// có phiếu Bị từ chối (DashboardPage quyết định). Không có nút Hủy phiếu (E3): muốn hủy thì bấm mã phiếu, trang chi
// tiết phiếu có hộp Hủy phiếu bắt nhập lý do và nói rõ hậu quả.
import { useNavigate } from 'react-router'
import { Alert, Button, Card, Flex, Typography, theme } from 'antd'
import { ticketTypeLabel } from '../../components/ticketType.ts'
import { formatDateTime } from '../catalog/format.ts'
import { batchSummary } from '../ticket/ticketFormat.ts'
import type { MyTicketsData, RejectedTicket } from './dashboardApi.ts'
import { TicketCodeLink } from './DashboardTicketParts.tsx'

function RejectedTicketsBlock({ data }: { data: MyTicketsData }) {
  const { token } = theme.useToken()
  const moreCount = data.rejectedCount - data.rejectedTickets.length
  return (
    <Card
      style={{ borderColor: token.colorError }}
      title={
        <Typography.Text type="danger" strong>
          Phiếu bị trả lại, cần sửa
        </Typography.Text>
      }
      extra={<Typography.Text type="danger">{data.rejectedCount} phiếu</Typography.Text>}
    >
      <Flex vertical gap={20}>
        {data.rejectedTickets.map((ticket) => (
          <RejectedTicketItem key={ticket.id} ticket={ticket} />
        ))}
        {moreCount > 0 && (
          <Typography.Text type="secondary">
            Còn {moreCount} phiếu bị trả lại khác, sẽ hiện ở đây khi bạn xử lý xong các phiếu trên.
          </Typography.Text>
        )}
      </Flex>
    </Card>
  )
}

/** Một phiếu bị trả lại: dòng tóm tắt, hộp lý do từ chối, nút Sửa và gửi lại (phiếu lô thì Mở phiếu). */
function RejectedTicketItem({ ticket }: { ticket: RejectedTicket }) {
  const navigate = useNavigate()
  const reviewedAt = ticket.reviewedAt === null ? '—' : formatDateTime(ticket.reviewedAt)
  return (
    <Flex vertical gap={8}>
      <Typography.Text>
        <TicketCodeLink ticket={ticket} /> · {ticketTypeLabel(ticket.type, ticket.fromStatus)}
        {customerText(ticket)}, gửi {formatDateTime(ticket.lastSubmittedAt)}
      </Typography.Text>
      <Alert
        type="error"
        title={`“${ticket.rejectReason ?? ''}”`}
        description={
          // Không có người duyệt: phiếu lô bị Hệ thống trả về vì có dòng không còn hợp lệ lúc duyệt.
          ticket.reviewedByName === null
            ? `Hệ thống trả về lúc ${reviewedAt}`
            : `${ticket.reviewedByName} từ chối lúc ${reviewedAt}`
        }
      />
      <div>
        {ticket.type === 'MO_TK_THEO_LO' ? (
          // Phiếu lô chỉ được bỏ dòng hỏng ở trang chi tiết, không sửa ở màn Tạo phiếu (CN-12).
          <Button onClick={() => navigate(`/phieu/${ticket.id}`)}>Mở phiếu</Button>
        ) : (
          <Button type="primary" onClick={() => navigate(`/phieu/${ticket.id}/sua`)}>
            Sửa và gửi lại
          </Button>
        )}
      </div>
    </Flex>
  )
}

/** " · <họ tên> (khách hàng mới)" hoặc " · <họ tên> (TK <số>)"; phiếu lô là " · 186 khách · danh-sach.xlsx". */
function customerText(ticket: RejectedTicket): string {
  if (ticket.batchFileName !== null) {
    return ` · ${batchSummary(ticket.batchRowCount, ticket.batchFileName)}`
  }
  if (ticket.customerName === null) {
    return ''
  }
  const accountText = ticket.newCustomer ? 'khách hàng mới' : `TK ${ticket.accountNumber}`
  return ` · ${ticket.customerName} (${accountText})`
}

export default RejectedTicketsBlock