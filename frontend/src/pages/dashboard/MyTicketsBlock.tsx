// Khối 4 của Tổng quan (CN-06, spec Tổng quan mục 6.6): Phiếu của tôi, gồm phiếu đang chờ duyệt (gửi sớm nhất ở trên)
// và phiếu xong gần đây (Đã duyệt hoặc Hoàn tất, duyệt gần nhất ở trên). Phiếu Bị từ chối đã ở khối 1; phiếu Đã hủy
// không hiện; không có link "Xem tất cả" vì màn Tất cả phiếu không lọc được theo người tạo (E5).
import { Card, Divider, Flex, Tag, Typography, theme } from 'antd'
import TicketStatusTag from '../../components/TicketStatusTag.tsx'
import { ticketTypeLabel } from '../../components/ticketType.ts'
import { resubmitLabel } from '../ticket/ticketFormat.ts'
import type { DashboardTicket, DoneTicket, MyTicketsData, WaitingTicket } from './dashboardApi.ts'
import { shortTicketTarget } from './dashboardFormat.ts'
import { TicketCodeLink, WaitingTimeTag } from './DashboardTicketParts.tsx'

function MyTicketsBlock({ data }: { data: MyTicketsData }) {
  const moreWaiting = data.waitingCount - data.waitingTickets.length
  return (
    <Card title="Phiếu của tôi">
      <Flex vertical gap={12}>
        <Typography.Text strong>Đang chờ duyệt ({data.waitingCount})</Typography.Text>
        {data.waitingTickets.length === 0 && (
          <Typography.Text type="secondary">Không có phiếu nào đang chờ duyệt.</Typography.Text>
        )}
        {data.waitingTickets.map((ticket) => (
          <WaitingTicketRow key={ticket.id} ticket={ticket} />
        ))}
        {moreWaiting > 0 && (
          <Typography.Text type="secondary">Còn {moreWaiting} phiếu đang chờ duyệt khác</Typography.Text>
        )}
        <Divider style={{ margin: 0 }} />
        <Typography.Text strong>Xong gần đây</Typography.Text>
        {data.recentDoneTickets.length === 0 && (
          <Typography.Text type="secondary">Chưa có phiếu nào được duyệt.</Typography.Text>
        )}
        {data.recentDoneTickets.map((ticket) => (
          <DoneTicketRow key={ticket.id} ticket={ticket} />
        ))}
      </Flex>
    </Card>
  )
}

/** Mã phiếu (link), loại phiếu · họ tên khách; phiếu lô là số khách và tên file. */
function TicketSummary({ ticket }: { ticket: DashboardTicket }) {
  const target = shortTicketTarget(ticket)
  return (
    <Typography.Text>
      <TicketCodeLink ticket={ticket} /> {ticketTypeLabel(ticket.type, ticket.fromStatus)}
      {target === null ? '' : ` · ${target}`}
    </Typography.Text>
  )
}

function WaitingTicketRow({ ticket }: { ticket: WaitingTicket }) {
  const label = resubmitLabel(ticket.submitCount)
  return (
    <Flex wrap justify="space-between" align="center" gap={8}>
      <Flex wrap align="center" gap={8}>
        <TicketSummary ticket={ticket} />
        {label !== null && <Tag>{label}</Tag>}
      </Flex>
      <WaitingTimeTag minutes={ticket.waitingMinutes} overdue={ticket.overdue} />
    </Flex>
  )
}

function DoneTicketRow({ ticket }: { ticket: DoneTicket }) {
  const { token } = theme.useToken()
  return (
    <Flex wrap justify="space-between" align="center" gap={8}>
      <TicketSummary ticket={ticket} />
      <Flex align="center" gap={8}>
        {/* Đã duyệt nghĩa là hệ thống đang gửi mail; gửi xong phiếu sang Hoàn tất. */}
        {ticket.status === 'APPROVED' && (
          <Typography.Text type="secondary" style={{ fontSize: token.fontSizeSM }}>
            đang gửi mail
          </Typography.Text>
        )}
        <TicketStatusTag status={ticket.status} />
      </Flex>
    </Flex>
  )
}

export default MyTicketsBlock