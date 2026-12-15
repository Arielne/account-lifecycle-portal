// Khối 2 của Tổng quan (CN-06, spec Tổng quan mục 6.4): phiếu chờ Kiểm soát viên duyệt. Thẻ số ở trên, danh sách ở dưới
// chia phần quá 24 giờ và phần còn lại, mỗi phần tối đa 5 dòng (E6). Chỉ phiếu của chi nhánh người xem, không gồm phiếu
// người xem tự tạo (QT-01, QT-04): backend lọc sẵn.
import { Link, useNavigate } from 'react-router'
import { Button, Card, Flex, Skeleton, Space, Tag, Typography } from 'antd'
import { useQuery } from '@tanstack/react-query'
import CodeText from '../../components/CodeText.tsx'
import LoadErrorAlert from '../../components/LoadErrorAlert.tsx'
import { ticketTypeLabel } from '../../components/ticketType.ts'
import { formatDateTime } from '../catalog/format.ts'
import {
  DASHBOARD_PENDING_REVIEW_QUERY_KEY,
  fetchDashboardPendingReview,
  type PendingReviewData,
  type ReviewTicket,
} from './dashboardApi.ts'
import { shortTicketTarget, ticketTarget } from './dashboardFormat.ts'
import { WaitingTimeTag } from './DashboardTicketParts.tsx'

const PENDING_REVIEW_ROUTE = '/phieu/cho-duyet'

function PendingReviewBlock() {
  const query = useQuery({ queryKey: DASHBOARD_PENDING_REVIEW_QUERY_KEY, queryFn: fetchDashboardPendingReview })
  if (query.isPending) {
    return (
      <Card>
        <Skeleton active />
      </Card>
    )
  }
  if (query.isError) {
    return <LoadErrorAlert onRetry={() => void query.refetch()} />
  }
  if (query.data.pendingCount === 0) {
    // Hết việc thì chỉ có câu báo, không có nút, không có thẻ danh sách (E7).
    return (
      <Card>
        <Typography.Title level={4} style={{ margin: 0 }}>
          Không có phiếu nào chờ bạn duyệt
        </Typography.Title>
      </Card>
    )
  }
  return (
    <Flex vertical gap={16}>
      <ReviewSummaryCard data={query.data} />
      <ReviewListCard data={query.data} />
    </Flex>
  )
}

/** Thẻ số: số phiếu chờ, số phiếu quá 24 giờ, nút mở màn Chờ duyệt ở phiếu gửi sớm nhất. */
function ReviewSummaryCard({ data }: { data: PendingReviewData }) {
  const navigate = useNavigate()
  return (
    <Card>
      <Flex wrap justify="space-between" align="center" gap={12}>
        <div>
          <Typography.Title level={4} style={{ margin: 0 }}>
            {data.pendingCount} phiếu đang chờ bạn duyệt
          </Typography.Title>
          <Typography.Text type="secondary">
            {data.overdueCount > 0
              ? `${data.overdueCount} phiếu đã chờ quá 24 giờ, nên duyệt trước.`
              : 'Chưa có phiếu nào chờ quá 24 giờ.'}
          </Typography.Text>
        </div>
        {/* Màn Chờ duyệt tự chọn phiếu đầu danh sách, tức phiếu gửi sớm nhất (spec phiếu mục 10.3). */}
        <Button type="primary" onClick={() => navigate(PENDING_REVIEW_ROUTE)}>
          Duyệt từ phiếu cũ nhất
        </Button>
      </Flex>
    </Card>
  )
}

/** Thẻ danh sách: phần quá 24 giờ (nếu có) rồi phần còn lại. */
function ReviewListCard({ data }: { data: PendingReviewData }) {
  const hasOverdue = data.overdueCount > 0
  const otherCount = data.pendingCount - data.overdueCount
  const title = hasOverdue ? (
    <Space>
      Chờ quá 24 giờ
      <Tag color="warning">{data.overdueCount}</Tag>
    </Space>
  ) : (
    'Phiếu chờ bạn duyệt'
  )
  return (
    <Card title={title} extra={<Link to={PENDING_REVIEW_ROUTE}>Xem tất cả phiếu chờ duyệt</Link>}>
      <Flex vertical gap={12}>
        {data.overdueTickets.map((ticket) => (
          <OverdueTicketRow key={ticket.id} ticket={ticket} />
        ))}
        <MoreTicketsText count={data.overdueCount - data.overdueTickets.length} />
        {hasOverdue && data.otherTickets.length > 0 && (
          <Typography.Text strong>Còn {otherCount} phiếu khác</Typography.Text>
        )}
        {data.otherTickets.map((ticket) => (
          <OtherTicketRow key={ticket.id} ticket={ticket} />
        ))}
        <MoreTicketsText count={otherCount - data.otherTickets.length} />
        <Typography.Text type="secondary">
          Chỉ phiếu thuộc chi nhánh của bạn, không gồm phiếu do chính bạn tạo.
        </Typography.Text>
      </Flex>
    </Card>
  )
}

/** Dòng đầy đủ của phiếu quá 24 giờ, có nút mở đúng phiếu đó ở màn Chờ duyệt. */
function OverdueTicketRow({ ticket }: { ticket: ReviewTicket }) {
  const navigate = useNavigate()
  const target = ticketTarget(ticket)
  return (
    <Flex wrap justify="space-between" align="center" gap={8}>
      <Flex vertical>
        <Typography.Text>
          <CodeText>{ticket.code}</CodeText> · {ticketTypeLabel(ticket.type, ticket.fromStatus)}
        </Typography.Text>
        <Typography.Text type="secondary">
          {target === null ? '' : `${target} · `}gửi bởi {ticket.createdByName} lúc{' '}
          {formatDateTime(ticket.lastSubmittedAt)}
        </Typography.Text>
      </Flex>
      <Space>
        <WaitingTimeTag minutes={ticket.waitingMinutes} overdue />
        <Button
          type="primary"
          size="small"
          onClick={() => navigate(`${PENDING_REVIEW_ROUTE}?phieu=${ticket.id}`)}
        >
          Mở để duyệt
        </Button>
      </Space>
    </Flex>
  )
}

/** Dòng gọn của phiếu chưa quá 24 giờ. */
function OtherTicketRow({ ticket }: { ticket: ReviewTicket }) {
  const target = shortTicketTarget(ticket)
  return (
    <Flex wrap justify="space-between" align="center" gap={8}>
      <Typography.Text>
        <CodeText>{ticket.code}</CodeText> {ticketTypeLabel(ticket.type, ticket.fromStatus)}
        {target === null ? '' : ` · ${target}`}
      </Typography.Text>
      <WaitingTimeTag minutes={ticket.waitingMinutes} overdue={false} />
    </Flex>
  )
}

/** "và <n> phiếu nữa ở màn Chờ duyệt" khi phần đó còn nhiều hơn 5 phiếu. */
function MoreTicketsText({ count }: { count: number }) {
  if (count <= 0) {
    return null
  }
  return (
    <Typography.Text type="secondary">
      và {count} phiếu nữa ở <Link to={PENDING_REVIEW_ROUTE}>màn Chờ duyệt</Link>
    </Typography.Text>
  )
}

export default PendingReviewBlock