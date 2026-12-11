// Phần dùng chung khi hiện một phiếu trên Tổng quan (CN-06, spec Tổng quan mục 6.2): mã phiếu là link sang chi tiết
// phiếu, thời gian chờ trong Tag có đồng hồ.
import { Link } from 'react-router'
import { Tag } from 'antd'
import { ClockCircleOutlined } from '@ant-design/icons'
import CodeText from '../../components/CodeText.tsx'
import { formatWaitingTime } from '../ticket/ticketFormat.ts'
import type { DashboardTicket } from './dashboardApi.ts'

/** Mã phiếu viết bằng font mono, là link sang trang chi tiết phiếu. */
export function TicketCodeLink({ ticket }: { ticket: DashboardTicket }) {
  return (
    <Link to={`/phieu/${ticket.id}`}>
      <CodeText>{ticket.code}</CodeText>
    </Link>
  )
}

/** Thời gian chờ ("2 ngày 20 giờ"); phiếu quá 24 giờ tô màu cảnh báo theo cờ của backend, React không tự so. */
export function WaitingTimeTag({ minutes, overdue }: { minutes: number; overdue: boolean }) {
  return (
    <Tag icon={<ClockCircleOutlined />} color={overdue ? 'warning' : 'default'}>
      {formatWaitingTime(minutes)}
    </Tag>
  )
}