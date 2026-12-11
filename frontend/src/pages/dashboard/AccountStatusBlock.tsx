// Khối 6 của Tổng quan (CN-06, spec Tổng quan mục 6.8): số tài khoản theo 5 trạng thái, đếm mọi chi nhánh như màn Tài
// khoản (E2). Bấm một ô thì mở màn Tài khoản đã lọc theo trạng thái đó; ô có số 0 vẫn hiện để vị trí các ô không nhảy.
import { Link } from 'react-router'
import { Card, Skeleton, Space, Typography } from 'antd'
import { useQuery } from '@tanstack/react-query'
import AccountStatusTag from '../../components/AccountStatusTag.tsx'
import LoadErrorAlert from '../../components/LoadErrorAlert.tsx'
import { formatNumber } from '../catalog/format.ts'
import { DASHBOARD_ACCOUNT_STATUS_QUERY_KEY, fetchDashboardAccountStatus } from './dashboardApi.ts'

function AccountStatusBlock() {
  const query = useQuery({ queryKey: DASHBOARD_ACCOUNT_STATUS_QUERY_KEY, queryFn: fetchDashboardAccountStatus })
  if (query.isPending) {
    return (
      <Card>
        <Skeleton active paragraph={{ rows: 1 }} />
      </Card>
    )
  }
  if (query.isError) {
    return <LoadErrorAlert onRetry={() => void query.refetch()} />
  }
  return (
    <Card>
      <Typography.Title level={5} style={{ margin: 0 }}>
        Tài khoản theo trạng thái
      </Typography.Title>
      <Typography.Paragraph type="secondary">
        Tổng {formatNumber(query.data.total)} tài khoản · bấm để mở danh sách đã lọc
      </Typography.Paragraph>
      <Space wrap size={16}>
        {query.data.counts.map((statusCount) => (
          <Link key={statusCount.status} to={`/tai-khoan?trang-thai=${statusCount.status}`}>
            <Space size={4}>
              <AccountStatusTag status={statusCount.status} />
              <Typography.Text strong>{formatNumber(statusCount.count)}</Typography.Text>
            </Space>
          </Link>
        ))}
      </Space>
    </Card>
  )
}

export default AccountStatusBlock