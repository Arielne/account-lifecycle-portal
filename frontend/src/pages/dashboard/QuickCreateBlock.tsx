// Khối 3 của Tổng quan (CN-06, spec Tổng quan mục 6.5): Tạo phiếu nhanh của Giao dịch viên. Mỗi ô một loại phiếu lẻ, bấm
// vào thì mở màn Tạo phiếu với ?loai= nên bỏ qua bước chọn loại (CN-11). Ô "Mở theo lô từ Excel" thêm cùng màn Import (E4).
import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { Card, Col, Flex, Row, Space, Typography } from 'antd'
import { CloseCircleOutlined, LockOutlined, PlusOutlined, UnlockOutlined } from '@ant-design/icons'
import type { TicketType } from '../../components/ticketType.ts'

interface QuickCreateItem {
  type: TicketType
  title: string
  description: string
  icon: ReactNode
}

const QUICK_CREATE_ITEMS: QuickCreateItem[] = [
  {
    type: 'MO_TAI_KHOAN',
    title: 'Mở tài khoản',
    description: 'Khách mới hoặc khách đã có hồ sơ',
    icon: <PlusOutlined />,
  },
  { type: 'PHONG_TOA', title: 'Phong tỏa', description: '1 tài khoản Hoạt động', icon: <LockOutlined /> },
  {
    type: 'GO_PHONG_TOA',
    title: 'Gỡ phong tỏa, Kích hoạt lại',
    description: 'Tài khoản Phong tỏa hoặc Ngủ đông',
    icon: <UnlockOutlined />,
  },
  {
    type: 'DONG_TAI_KHOAN',
    title: 'Đóng tài khoản',
    description: 'Hoạt động, Phong tỏa hoặc Ngủ đông',
    icon: <CloseCircleOutlined />,
  },
]

function QuickCreateBlock() {
  return (
    <Flex vertical gap={8}>
      <div>
        <Typography.Title level={5} style={{ margin: 0 }}>
          Tạo phiếu nhanh
        </Typography.Title>
        <Typography.Text type="secondary">Bấm là vào thẳng bước điền thông tin</Typography.Text>
      </div>
      <Row gutter={[16, 16]}>
        {QUICK_CREATE_ITEMS.map((item) => (
          <Col key={item.type} xs={24} sm={12} lg={6}>
            <Link to={`/phieu/tao-moi?loai=${item.type}`}>
              <Card hoverable size="small">
                <Space align="start">
                  {item.icon}
                  <Flex vertical>
                    <Typography.Text strong>{item.title}</Typography.Text>
                    <Typography.Text type="secondary">{item.description}</Typography.Text>
                  </Flex>
                </Space>
              </Card>
            </Link>
          </Col>
        ))}
      </Row>
    </Flex>
  )
}

export default QuickCreateBlock