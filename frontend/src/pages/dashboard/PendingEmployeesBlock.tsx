// Khối 5 của Tổng quan (CN-06, spec Tổng quan mục 6.7): nhân viên chờ cấp quyền, của Admin. Role chỉ lưu ở KeyCloak nên số
// này không tính bằng Function: dùng lại danh sách GET /api/employees, cùng khóa cache với số ở mục menu Nhân viên, nên
// mở Tổng quan không gọi thêm API (E1). Người Chờ cấp quyền là người chưa có role và không bị khóa (employeeState).
import { Link, useNavigate } from 'react-router'
import { Badge, Button, Card, Flex, Skeleton, Table, Typography } from 'antd'
import type { TableColumnsType } from 'antd'
import { useQuery } from '@tanstack/react-query'
import LoadErrorAlert from '../../components/LoadErrorAlert.tsx'
import { formatDateTime } from '../catalog/format.ts'
import { EMPLOYEES_QUERY_KEY, fetchEmployees, type Employee } from '../employee/employeeApi.ts'
import { employeeState } from '../employee/employeeState.ts'
import { DASHBOARD_LIST_LIMIT } from './dashboardFormat.ts'

const EMPLOYEE_ROUTE = '/nhan-vien'

const COLUMNS: TableColumnsType<Employee> = [
  { title: 'Họ tên', dataIndex: 'fullName' },
  { title: 'Email', dataIndex: 'email' },
  { title: 'Trạng thái', key: 'state', render: () => <Badge status="warning" text="Chờ cấp quyền" /> },
  { title: 'Đăng ký lúc', dataIndex: 'createdAt', render: (createdAt: string) => formatDateTime(createdAt) },
  {
    title: '',
    key: 'assign',
    // Mở thẳng ô gán role của người này ở màn Nhân viên (E8); id nhân viên không phải thông tin cá nhân.
    render: (_value, employee) => <Link to={`${EMPLOYEE_ROUTE}?gan-role=${employee.id}`}>Gán role</Link>,
  },
]

function PendingEmployeesBlock() {
  const query = useQuery({ queryKey: EMPLOYEES_QUERY_KEY, queryFn: fetchEmployees })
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
  const pendingEmployees = newestFirst(query.data.filter((employee) => employeeState(employee) === 'PENDING'))
  return (
    <Flex vertical gap={16}>
      <PendingEmployeesSummaryCard count={pendingEmployees.length} />
      {pendingEmployees.length > 0 && <PendingEmployeesTableCard employees={pendingEmployees} />}
    </Flex>
  )
}

/** Thẻ số và nút sang màn Nhân viên; không có ai chờ thì vẫn có nút, không có bảng (E7). */
function PendingEmployeesSummaryCard({ count }: { count: number }) {
  const navigate = useNavigate()
  return (
    <Card>
      <Flex wrap justify="space-between" align="center" gap={12}>
        <div>
          <Typography.Title level={4} style={{ margin: 0 }}>
            {count === 0 ? 'Không có nhân viên nào chờ cấp quyền' : `${count} nhân viên chờ cấp quyền`}
          </Typography.Title>
          {count > 0 && (
            <Typography.Text type="secondary">Gán chi nhánh và role để họ bắt đầu làm việc.</Typography.Text>
          )}
        </div>
        <Button type="primary" onClick={() => navigate(EMPLOYEE_ROUTE)}>
          Quản lý nhân viên
        </Button>
      </Flex>
    </Card>
  )
}

/** Bảng tối đa 5 người đăng ký mới nhất (E6); còn nữa thì ghi số người còn lại dưới bảng. */
function PendingEmployeesTableCard({ employees }: { employees: Employee[] }) {
  const shownEmployees = employees.slice(0, DASHBOARD_LIST_LIMIT)
  const moreCount = employees.length - shownEmployees.length
  return (
    <Card title="Nhân viên chờ cấp quyền" extra={<Link to={EMPLOYEE_ROUTE}>Quản lý nhân viên</Link>}>
      <Table rowKey="id" size="middle" pagination={false} columns={COLUMNS} dataSource={shownEmployees} />
      {moreCount > 0 && (
        <Typography.Text type="secondary">Còn {moreCount} người, xem ở màn Nhân viên.</Typography.Text>
      )}
    </Card>
  )
}

/** Đăng ký mới nhất ở trên. */
function newestFirst(employees: Employee[]): Employee[] {
  return [...employees].sort((first, second) => Date.parse(second.createdAt) - Date.parse(first.createdAt))
}

export default PendingEmployeesBlock