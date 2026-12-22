// Phần phiếu lô của trang chi tiết phiếu (CN-15, spec import mục 10.3), thay cho Nội dung yêu cầu và Giấy tờ của
// phiếu lẻ: Nội dung lô (số khách, file gốc, đơn vị đề nghị, số khách theo loại tài khoản) và Danh sách khách trong
// lô (tìm theo họ tên hoặc 4 số cuối CCCD, phân trang ở backend, CCCD đã che). Người tạo, phiếu Bị từ chối: chọn dòng
// để bỏ rồi gửi lại (I6). File gốc tải qua backend (QT-10).
import { useState } from 'react'
import { Link } from 'react-router'
import { Alert, App, Badge, Button, Card, Descriptions, Flex, Input, Modal, Skeleton, Table, Typography } from 'antd'
import type { TableColumnsType } from 'antd'
import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query'
import { readApiError, showApiError } from '../../api/apiError.ts'
import { useSendOnce } from '../../api/useSendOnce.ts'
import AccountStatusTag from '../../components/AccountStatusTag.tsx'
import CodeText from '../../components/CodeText.tsx'
import { saveFile } from '../../components/fileSave.ts'
import LoadErrorAlert from '../../components/LoadErrorAlert.tsx'
import { ticketTypeLabel } from '../../components/ticketType.ts'
import { formatDateTime, formatLocalDate, formatNumber } from '../catalog/format.ts'
import { TICKET_QUERY_KEY, TICKETS_QUERY_KEY, type TicketDetail } from '../ticket/ticketApi.ts'
import {
  fetchImportRows,
  fetchOriginalFile,
  IMPORT_ROWS_QUERY_KEY,
  resubmitImportBatch,
  type ImportBatch,
  type ImportRow,
} from './importApi.ts'
import { ROW_RESULT_BADGES, ticketRowCount } from './importFormat.ts'
import { useTicketBatch } from './useTicketBatch.ts'

const PAGE_SIZE = 10

function BatchTicketSection({ ticket }: { ticket: TicketDetail }) {
  const batchQuery = useTicketBatch(ticket)
  if (batchQuery.isError) {
    return <LoadErrorAlert onRetry={() => void batchQuery.refetch()} />
  }
  if (batchQuery.isPending) {
    return (
      <Card>
        <Skeleton active />
      </Card>
    )
  }
  return (
    <>
      <BatchContent ticket={ticket} batch={batchQuery.data} />
      <BatchCustomers ticket={ticket} batch={batchQuery.data} />
    </>
  )
}

interface BatchProps {
  ticket: TicketDetail
  batch: ImportBatch
}

/** Card "Nội dung lô"; phiếu Chờ duyệt có Alert nói trước việc duyệt sẽ tạo gì. Không có dòng Lý do (I7). */
function BatchContent({ ticket, batch }: BatchProps) {
  const { message } = App.useApp()
  const [downloading, setDownloading] = useState(false)
  const customerCount = formatNumber(ticketRowCount(batch))

  async function downloadOriginal() {
    setDownloading(true)
    try {
      const downloaded = await fetchOriginalFile(batch.id, batch.fileName)
      saveFile(downloaded.file, downloaded.fileName)
    } catch (error) {
      showApiError(error, message)
    } finally {
      setDownloading(false)
    }
  }

  const items = [
    { key: 'type', label: 'Loại phiếu', children: ticketTypeLabel(ticket.type) },
    {
      key: 'file',
      label: 'File gốc',
      children: (
        <Button type="link" loading={downloading} onClick={() => void downloadOriginal()} style={{ padding: 0 }}>
          {batch.fileName}
        </Button>
      ),
    },
    { key: 'count', label: 'Số khách', children: <CustomerCountText batch={batch} /> },
    { key: 'branch', label: 'Chi nhánh mở', children: ticket.branchName },
    { key: 'unit', label: 'Đơn vị đề nghị', span: 'filled' as const, children: batch.requestingUnit ?? '—' },
    {
      key: 'accountTypes',
      label: 'Theo loại tài khoản',
      span: 'filled' as const,
      children: batch.accountTypes.map((type) => `${type.name} ${formatNumber(type.count)}`).join(' · ') || '—',
    },
    { key: 'creator', label: 'Người tạo', children: ticket.createdByName },
    { key: 'createdAt', label: 'Ngày tạo', children: formatDateTime(ticket.createdAt) },
  ]
  if (ticket.status === 'REJECTED' && ticket.rejectReason) {
    items.push({ key: 'rejectReason', label: 'Lý do từ chối', span: 'filled' as const, children: ticket.rejectReason })
  }
  return (
    <Card title="Nội dung lô">
      <Flex vertical gap={16}>
        {ticket.status === 'PENDING_APPROVAL' && (
          <Alert
            type="info"
            title={
              <>
                Duyệt phiếu này sẽ tạo{' '}
                <Typography.Text strong>
                  {customerCount} khách hàng và {customerCount} tài khoản
                </Typography.Text>{' '}
                ở trạng thái <AccountStatusTag status="ACTIVE" />
              </>
            }
            description="Tạo hết hoặc không tạo gì. Có dòng hỏng thì phiếu quay về người tạo kèm danh sách dòng hỏng."
          />
        )}
        <Descriptions bordered size="small" column={{ xs: 1, md: 2 }} items={items} />
      </Flex>
    </Card>
  )
}

/** "186 (14 dòng lỗi đã loại khi kiểm tra) · 2 dòng đã bỏ"; không có dòng lỗi, dòng đã bỏ thì chỉ có số khách. */
function CustomerCountText({ batch }: { batch: ImportBatch }) {
  const errorRows = batch.rowCounts.ERROR ?? 0
  const excludedRows = batch.rowCounts.EXCLUDED ?? 0
  return (
    <>
      {formatNumber(ticketRowCount(batch))}
      {errorRows > 0 && (
        <Typography.Text type="secondary"> ({formatNumber(errorRows)} dòng lỗi đã loại khi kiểm tra)</Typography.Text>
      )}
      {excludedRows > 0 && ` · ${formatNumber(excludedRows)} dòng đã bỏ`}
    </>
  )
}

/** Card "Danh sách khách trong lô"; phiếu không còn Chờ duyệt thì có cột Kết quả của từng dòng. */
function BatchCustomers({ ticket, batch }: BatchProps) {
  const { message } = App.useApp()
  const queryClient = useQueryClient()
  const [keyword, setKeyword] = useState('')
  const [page, setPage] = useState(1)
  const [excludedIds, setExcludedIds] = useState<number[]>([])
  const [confirmOpen, setConfirmOpen] = useState(false)
  const customerCount = ticketRowCount(batch)

  const rowsQuery = useQuery({
    // Có trạng thái, số lần gửi của phiếu như khóa của lô: phiếu đổi thì bảng tự tải lại.
    queryKey: [IMPORT_ROWS_QUERY_KEY, batch.id, 'TICKET', keyword, page, ticket.status, ticket.submitCount],
    queryFn: () => fetchImportRows(batch.id, 'TICKET', keyword, page),
    placeholderData: keepPreviousData,
  })

  const resubmitMutation = useSendOnce({
    mutationFn: () => resubmitImportBatch(batch.id, excludedIds),
    onSuccess: () => {
      setConfirmOpen(false)
      setExcludedIds([])
      message.success(`Đã gửi lại phiếu ${ticket.code}`)
      void queryClient.invalidateQueries({ queryKey: [TICKETS_QUERY_KEY] })
      void queryClient.invalidateQueries({ queryKey: [TICKET_QUERY_KEY, ticket.id] })
    },
    onError: (error) => {
      setConfirmOpen(false)
      const apiError = readApiError(error)
      if (apiError?.status === 409) {
        // Phiếu vừa đổi trạng thái, hoặc bỏ hết dòng: báo câu của backend rồi tải lại phiếu.
        message.warning(apiError.message)
        void queryClient.invalidateQueries({ queryKey: [TICKET_QUERY_KEY, ticket.id] })
        return
      }
      showApiError(error, message)
    },
  })

  const columns = customerColumns(page, ticket.status !== 'PENDING_APPROVAL')
  return (
    <Card
      title="Danh sách khách trong lô"
      extra={<Typography.Text type="secondary">{formatNumber(customerCount)} khách</Typography.Text>}
    >
      <Flex vertical gap={12}>
        <Flex wrap justify="space-between" align="center" gap={12}>
          <Input.Search
            allowClear
            placeholder="Tìm họ tên hoặc 4 số cuối CCCD"
            maxLength={100}
            style={{ width: 300 }}
            onSearch={(value) => {
              setKeyword(value.trim())
              setPage(1)
            }}
          />
          {ticket.canResubmitBatch && (
            <Button type="primary" onClick={() => setConfirmOpen(true)}>
              {excludedIds.length > 0 ? `Bỏ ${excludedIds.length} dòng đã chọn và gửi lại` : 'Gửi lại'}
            </Button>
          )}
        </Flex>
        {rowsQuery.isError && <LoadErrorAlert onRetry={() => void rowsQuery.refetch()} />}
        <Table
          rowKey="id"
          size="small"
          loading={rowsQuery.isPending}
          columns={columns}
          dataSource={rowsQuery.data?.items ?? []}
          rowSelection={
            ticket.canResubmitBatch
              ? {
                  selectedRowKeys: excludedIds,
                  // Giữ các dòng đã chọn ở trang khác khi chuyển trang.
                  preserveSelectedRowKeys: true,
                  onChange: (keys) => setExcludedIds(keys.map(Number)),
                  // Chỉ chọn được dòng còn trong phiếu; dòng đã bỏ ở lần gửi trước thì không.
                  getCheckboxProps: (row: ImportRow) => ({ disabled: row.result !== 'VALID' }),
                }
              : undefined
          }
          pagination={{
            current: page,
            pageSize: PAGE_SIZE,
            total: rowsQuery.data?.total ?? 0,
            showSizeChanger: false,
            hideOnSinglePage: true,
            showTotal: (total, range) => `${range[0]}–${range[1]} trên ${formatNumber(total)}`,
            onChange: setPage,
          }}
        />
      </Flex>
      <Modal
        open={confirmOpen}
        title={`Gửi lại phiếu ${ticket.code}?`}
        okText="Gửi lại"
        cancelText="Đóng"
        confirmLoading={resubmitMutation.isPending}
        onOk={() => resubmitMutation.mutate()}
        onCancel={() => setConfirmOpen(false)}
      >
        <Typography.Paragraph>{resubmitText(excludedIds.length, customerCount)}</Typography.Paragraph>
      </Modal>
    </Card>
  )
}

/** Câu trong hộp xác nhận gửi lại: số dòng bị bỏ, số khách còn lại, nhắc đưa người bị bỏ vào file mới (I6). */
function resubmitText(excludedCount: number, customerCount: number): string {
  const remaining = formatNumber(customerCount - excludedCount)
  if (excludedCount === 0) {
    return `Gửi lại đủ ${remaining} khách cho kiểm soát viên duyệt.`
  }
  return `Bỏ ${formatNumber(excludedCount)} dòng khỏi phiếu, gửi lại ${remaining} khách cho kiểm soát viên duyệt. `
    + 'Người bị bỏ đưa vào file mới.'
}

/** Cột của bảng khách; STT đếm tiếp theo trang. */
function customerColumns(page: number, showResult: boolean): TableColumnsType<ImportRow> {
  const columns: TableColumnsType<ImportRow> = [
    { title: 'STT', key: 'index', width: 64, render: (_value, _row, index) => (page - 1) * PAGE_SIZE + index + 1 },
    { title: 'Dòng file', key: 'rowNumber', width: 96, render: (_value, row) => <CodeText>{row.rowNumber}</CodeText> },
    { title: 'Họ tên', key: 'fullName', render: (_value, row) => row.fullName ?? '—' },
    { title: 'Số CCCD', key: 'cccd', render: (_value, row) => <CodeText>{row.cccd ?? '—'}</CodeText> },
    { title: 'Ngày sinh', key: 'dateOfBirth', render: (_value, row) => formatLocalDate(row.dateOfBirth) },
    {
      title: 'Loại tài khoản',
      key: 'accountType',
      render: (_value, row) => row.accountTypeName ?? row.accountTypeCode ?? '—',
    },
  ]
  if (showResult) {
    columns.push({ title: 'Kết quả', key: 'result', render: (_value, row) => <RowResult row={row} /> })
  }
  return columns
}

/** "Đã tạo · <số tài khoản>" (link tới tài khoản), "Đã bỏ" kèm lý do, hoặc "Hợp lệ" khi lô chưa được duyệt. */
function RowResult({ row }: { row: ImportRow }) {
  if (row.result === 'CREATED' && row.accountId !== null) {
    return (
      <span>
        Đã tạo ·{' '}
        <Link to={`/tai-khoan/${row.accountId}`}>
          <CodeText>{row.accountNumber}</CodeText>
        </Link>
      </span>
    )
  }
  const badge = ROW_RESULT_BADGES[row.result]
  return (
    <Flex vertical>
      <Badge status={badge.status} text={badge.text} />
      {row.result === 'EXCLUDED' && row.errorReason && (
        <Typography.Text type="secondary">{row.errorReason}</Typography.Text>
      )}
    </Flex>
  )
}

export default BatchTicketSection
