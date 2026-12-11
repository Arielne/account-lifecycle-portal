// Màn 2.2 Tổng quan (CN-06, spec Tổng quan mục 3 và 6): màn đầu tiên sau khi đăng nhập, việc đang chờ người dùng nằm
// trên cùng. 6 khối luôn xếp theo thứ tự 1 → 6, khối nào người dùng không có role thì bỏ qua; mỗi khối chỉ gọi API khi
// người dùng có role của khối (backend vẫn kiểm quyền, QT-07). Không tự tải lại theo chu kỳ (E11): TanStack Query gọi
// lại khi mở lại màn và khi quay lại tab trình duyệt.
import dayjs from 'dayjs'
import { Card, Flex, Skeleton } from 'antd'
import { useQuery, type UseQueryResult } from '@tanstack/react-query'
import LoadErrorAlert from '../../components/LoadErrorAlert.tsx'
import PageHeading from '../../components/PageHeading.tsx'
import { useCurrentUser } from '../auth/useCurrentUser.ts'
import AccountStatusBlock from './AccountStatusBlock.tsx'
import { DASHBOARD_MY_TICKETS_QUERY_KEY, fetchDashboardMyTickets, type MyTicketsData } from './dashboardApi.ts'
import { formatGreetingDate } from './dashboardFormat.ts'
import MyTicketsBlock from './MyTicketsBlock.tsx'
import PendingEmployeesBlock from './PendingEmployeesBlock.tsx'
import PendingReviewBlock from './PendingReviewBlock.tsx'
import QuickCreateBlock from './QuickCreateBlock.tsx'
import RejectedTicketsBlock from './RejectedTicketsBlock.tsx'

function DashboardPage() {
  const currentUser = useCurrentUser()
  const isMaker = currentUser.roles.includes('MAKER')
  const isChecker = currentUser.roles.includes('CHECKER')
  const isAdmin = currentUser.roles.includes('ADMIN')
  // Khối 1 và 4 dùng chung kết quả của my-tickets; chỉ gọi khi người dùng là Giao dịch viên.
  const myTicketsQuery = useQuery({
    queryKey: DASHBOARD_MY_TICKETS_QUERY_KEY,
    queryFn: fetchDashboardMyTickets,
    enabled: isMaker,
  })
  const myTickets = myTicketsQuery.data
  return (
    <Flex vertical gap={16}>
      <PageHeading
        breadcrumb={['Tổng quan']}
        title="Tổng quan"
        description={`Xin chào, ${currentUser.fullName} · ${formatGreetingDate(dayjs())}`}
      />
      {isMaker && myTickets !== undefined && myTickets.rejectedCount > 0 && <RejectedTicketsBlock data={myTickets} />}
      {isChecker && <PendingReviewBlock />}
      {isMaker && <QuickCreateBlock />}
      {isMaker && <MyTicketsSection query={myTicketsQuery} />}
      {isAdmin && <PendingEmployeesBlock />}
      {(isMaker || isChecker) && <AccountStatusBlock />}
    </Flex>
  )
}

/** Khối 4 kèm trạng thái đang tải, lỗi; lỗi thì không hiện câu "Không có phiếu nào..." để người dùng không tưởng hết việc. */
function MyTicketsSection({ query }: { query: UseQueryResult<MyTicketsData> }) {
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
  return <MyTicketsBlock data={query.data} />
}

export default DashboardPage