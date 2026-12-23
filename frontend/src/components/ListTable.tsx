// Bảng dùng chung cho các màn danh sách, dùng y như Table của AntD. Khung hẹp (cửa sổ dưới 1280px, trình duyệt phóng
// to) thì bảng cuộn ngang bên trong Card, không ép chữ xuống dòng gần như từng từ và không tràn ra ngoài trang. Cột đặt
// fixed: 'end' (Thao tác) đứng yên ở mép phải, nên không phải cuộn mới thấy nút.
import { Grid, Table } from 'antd'
import type { TableProps } from 'antd'

interface ListTableProps<Row> extends TableProps<Row> {
  /**
   * Bề rộng tối thiểu của bảng. Cửa sổ rộng 1280px trừ Sider, padding và thanh cuộn dọc còn 935, nên 930 là mức lớn
   * nhất mà cửa sổ đó chưa phải cuộn.
   */
  minWidth?: number
}

function ListTable<Row extends object>({ minWidth = 930, columns, ...tableProps }: ListTableProps<Row>) {
  // Điện thoại (dưới breakpoint md): cột đứng yên chiếm gần hết bảng, nên cho cuộn cùng các cột khác.
  const phone = Grid.useBreakpoint().md === false
  return (
    <Table<Row>
      scroll={{ x: minWidth }}
      // Bảng có cột đứng yên thì AntD chia đều các cột; 'auto' giữ cách chia theo nội dung.
      tableLayout="auto"
      columns={phone ? columns?.map((column) => ({ ...column, fixed: undefined })) : columns}
      {...tableProps}
    />
  )
}

export default ListTable
