// Layout chung cho người đã có role (màn 2.1): Sider rộng 232 với menu theo role, Header, phần nội dung.
// Trang con hiện ở chỗ <Outlet /> (React Router). Khung hẹp dưới 768px (điện thoại) thì menu tự thu lại để nội dung đủ
// chỗ, có nút ở góc trái header để mở; chọn xong một mục thì menu lại thu vào.
import { Suspense, useState } from 'react'
import { Flex, Layout, Menu, Spin } from 'antd'
import { Outlet, useLocation, useNavigate } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { useCurrentUser } from '../pages/auth/useCurrentUser.ts'
import { EMPLOYEES_QUERY_KEY, fetchEmployees } from '../pages/employee/employeeApi.ts'
import { countPendingEmployees } from '../pages/employee/employeeState.ts'
import { fetchPendingReviewSummary, PENDING_REVIEW_SUMMARY_QUERY_KEY } from '../pages/ticket/ticketApi.ts'
import AppHeader from './AppHeader.tsx'
import { buildMenuItems, MENU_GROUPS, selectedMenuKeys } from './menuItems.tsx'
import styles from './AppLayout.module.scss'

function AppLayout() {
  const currentUser = useCurrentUser()
  const location = useLocation()
  const navigate = useNavigate()
  // Badge số phiếu chờ duyệt (D9): chỉ hỏi khi có role CHECKER. Đường dẫn nằm trong queryKey nên mỗi lần đổi trang
  // là một lần gọi lại; duyệt, từ chối xong thì ReviewActions báo TanStack Query gọi lại.
  const pendingSummaryQuery = useQuery({
    queryKey: [PENDING_REVIEW_SUMMARY_QUERY_KEY, location.pathname],
    queryFn: fetchPendingReviewSummary,
    enabled: currentUser.roles.includes('CHECKER'),
  })
  // Badge số nhân viên Chờ cấp quyền (CN-22): chỉ hỏi khi là ADMIN. Dùng chung khóa cache với màn Nhân viên, nên
  // gán role xong màn đó tải lại danh sách thì số ở menu cũng đổi theo, không cần API đếm riêng.
  const employeesQuery = useQuery({
    queryKey: EMPLOYEES_QUERY_KEY,
    queryFn: fetchEmployees,
    enabled: currentUser.roles.includes('ADMIN'),
  })
  const pendingRoleCount = countPendingEmployees(employeesQuery.data ?? [])
  const [isNarrow, setIsNarrow] = useState(false)
  const [menuCollapsed, setMenuCollapsed] = useState(false)

  function openPage(route: string) {
    navigate(route)
    setMenuCollapsed(isNarrow)
  }

  return (
    <Layout className={styles.layout}>
      <Layout.Sider
        className={styles.sider}
        width={232}
        breakpoint="md"
        collapsedWidth={0}
        // Nút mở menu cao 40px, đặt giữa header cao 64px; mặc định nút nằm dưới header và che chữ đầu trang.
        zeroWidthTriggerStyle={{ top: 12 }}
        collapsed={menuCollapsed}
        onCollapse={setMenuCollapsed}
        onBreakpoint={setIsNarrow}
      >
        <div className={styles.brand}>
          <div className={styles.bankName}>Ngân hàng Demo</div>
          <div className={styles.portalName}>Admin Portal</div>
        </div>
        <Menu
          theme="dark"
          mode="inline"
          items={buildMenuItems(currentUser.roles, pendingSummaryQuery.data?.pendingCount, pendingRoleCount)}
          selectedKeys={selectedMenuKeys(location.pathname)}
          defaultOpenKeys={MENU_GROUPS}
          onClick={(item) => openPage(item.key)}
        />
      </Layout.Sider>
      <Layout>
        <Layout.Header className={styles.header}>
          <AppHeader />
        </Layout.Header>
        <Layout.Content className={styles.content}>
          {/* Suspense: trong lúc tải file JS của màn (React.lazy trong router.tsx) thì hiện Spin ở vùng nội dung,
              menu và header vẫn giữ nguyên. */}
          <Suspense
            fallback={
              <Flex justify="center" style={{ padding: 48 }}>
                <Spin />
              </Flex>
            }
          >
            <Outlet />
          </Suspense>
        </Layout.Content>
      </Layout>
    </Layout>
  )
}

export default AppLayout