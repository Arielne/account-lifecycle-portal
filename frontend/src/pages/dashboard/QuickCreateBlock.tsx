// Khối 3 của Tổng quan (CN-06, spec Tổng quan mục 6.5): Tạo phiếu nhanh của Giao dịch viên. Mỗi ô một loại phiếu lẻ, bấm
// vào thì mở màn Tạo phiếu với ?loai= nên bỏ qua bước chọn loại (CN-11). Ô thứ 5 "Mở theo lô từ Excel" mở màn Import
// (E4, spec import mục 10.4). 5 ô xếp theo lưới tự chia cột như bản thiết kế: màn rộng 1 hàng, màn hẹp xuống dòng.
import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { Card, Flex, Space, Typography } from 'antd'
import { CloseCircleOutlined, DownloadOutlined, LockOutlined, PlusOutlined, UnlockOutlined } from '@ant-design/icons'
import type { TicketType } from '../../components/ticketType.ts'

interface QuickCreateItem {
  type: TicketType
  title: string
  description: string
  icon: ReactNode
  /** Màn mở khi bấm; bỏ trống là màn Tạo phiếu đúng loại. */
  to?: string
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
  {
    type: 'MO_TK_THEO_LO',
    title: 'Mở theo lô từ Excel',
    description: 'Nhiều khách mới từ 1 file Excel',
    icon: <DownloadOutlined />,
    to: '/bao-cao/import',
  },
]

// auto-fit: mỗi ô rộng ít nhất 170px, đủ chỗ thì 5 ô một hàng; min(170px, 100%) để màn rất hẹp không tràn ngang.
const GRID_STYLE = {
  display: 'grid',
  gridTemplateColumns: 'repeat(auto-fit, minmax(min(170px, 100%), 1fr))',
  gap: 16,
} as const

function QuickCreateBlock() {
  return (
    <Flex vertical gap={8}>
      <div>
        <Typography.Title level={5} style={{ margin: 0 }}>
          Tạo phiếu nhanh
        </Typography.Title>
        <Typography.Text type="secondary">Bấm là vào thẳng bước điền thông tin</Typography.Text>
      </div>
      <div style={GRID_STYLE}>
        {QUICK_CREATE_ITEMS.map((item) => (
          <Link key={item.type} to={item.to ?? `/phieu/tao-moi?loai=${item.type}`}>
            <Card hoverable size="small" style={{ height: '100%' }}>
              <Space align="start">
                {item.icon}
                <Flex vertical>
                  <Typography.Text strong>{item.title}</Typography.Text>
                  <Typography.Text type="secondary">{item.description}</Typography.Text>
                </Flex>
              </Space>
            </Card>
          </Link>
        ))}
      </div>
    </Flex>
  )
}

export default QuickCreateBlock