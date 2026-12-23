// Màn Xuất báo cáo (CN-19, màn 3.12, spec báo cáo mục 8): chọn 1 trong 3 báo cáo, lọc, xem trước 5 dòng đầu, xuất file
// Excel hoặc PDF tải thẳng về máy. Xem trước tự tải lại 0,4 giây sau lần đổi bộ lọc cuối (R6), để gõ, chọn liên tục
// không gọi API mỗi lần. Số dòng của phần xem trước chỉ để khóa nút sớm; lúc xuất backend đếm lại.
import { useEffect, useMemo, useState } from 'react'
import { Alert, App, Button, Card, DatePicker, Flex, Form, Radio, Select, Table, Typography, theme } from 'antd'
import type { TableColumnsType } from 'antd'
import { DownloadOutlined, FileExcelOutlined, FilePdfOutlined } from '@ant-design/icons'
import { useQuery } from '@tanstack/react-query'
import { showApiError } from '../../api/apiError.ts'
import { useSendOnce } from '../../api/useSendOnce.ts'
import { ACCOUNT_STATUS_LABELS, ACCOUNT_STATUSES, type AccountStatus } from '../../components/accountStatus.ts'
import CodeText from '../../components/CodeText.tsx'
import { DATE_FILTER_LIMITS } from '../../components/dateFilterLimits.ts'
import { saveFile } from '../../components/fileSave.ts'
import LoadErrorAlert from '../../components/LoadErrorAlert.tsx'
import PageHeading from '../../components/PageHeading.tsx'
import { SINGLE_TICKET_TYPES, ticketTypeLabel, type TicketType } from '../../components/ticketType.ts'
import { useCurrentUser } from '../auth/useCurrentUser.ts'
import { ACCOUNT_TYPES_QUERY_KEY, fetchAccountTypes } from '../catalog/accountTypeApi.ts'
import { BRANCHES_QUERY_KEY, fetchBranches } from '../catalog/branchApi.ts'
import { formatDateTime, formatLocalDate } from '../catalog/format.ts'
import {
  exportReport,
  fetchReportPreview,
  fetchReportReviewers,
  REPORT_PREVIEW_QUERY_KEY,
  REPORT_REVIEWERS_QUERY_KEY,
  type ReportFilters,
  type ReportFormat,
  type ReportRequest,
  type ReportRow,
  type ReportType,
} from './reportApi.ts'
import {
  exportBlockReason,
  initialReportFilters,
  isRequestReady,
  previewCaption,
  REPORT_TYPE_OPTIONS,
  reviewerLabel,
  toIsoRange,
  toPickerRange,
} from './reportFormat.ts'

const PREVIEW_DELAY_MS = 400

// Chi nhánh "Tất cả chi nhánh" trong ô chọn; gửi lên API là null.
const ALL_BRANCHES = 0

const STATUS_OPTIONS = ACCOUNT_STATUSES.map((status) => ({ value: status, label: ACCOUNT_STATUS_LABELS[status] }))

const TICKET_TYPE_OPTIONS = [...SINGLE_TICKET_TYPES, 'MO_TK_THEO_LO' as const].map((type) => ({
  value: type,
  label: ticketTypeLabel(type),
}))

const FORMAT_OPTIONS = [
  {
    value: 'XLSX',
    label: (
      <>
        <FileExcelOutlined /> Excel (.xlsx)
      </>
    ),
  },
  {
    value: 'PDF',
    label: (
      <>
        <FilePdfOutlined /> PDF
      </>
    ),
  },
]

const GROUP_BY_OPTIONS = [
  { value: 'STATUS', label: 'Trạng thái' },
  { value: 'BRANCH', label: 'Chi nhánh' },
]

/** Cột của bảng xem trước theo bản thiết kế; file xuất có thêm cột (spec mục 5). */
const PREVIEW_COLUMNS: Record<ReportType, TableColumnsType<ReportRow>> = {
  ACCOUNTS: [
    { title: 'Số tài khoản', dataIndex: 'accountNumber', render: (value: string) => <CodeText>{value}</CodeText> },
    { title: 'Chủ tài khoản', dataIndex: 'customerName' },
    { title: 'Loại', dataIndex: 'accountTypeName' },
    { title: 'Trạng thái', dataIndex: 'status', render: (status: AccountStatus) => ACCOUNT_STATUS_LABELS[status] },
    { title: 'Ngày mở', dataIndex: 'openedAt', render: (value: string | null) => formatLocalDate(value) },
  ],
  DORMANT_ACCOUNTS: [
    { title: 'Số tài khoản', dataIndex: 'accountNumber', render: (value: string) => <CodeText>{value}</CodeText> },
    { title: 'Chủ tài khoản', dataIndex: 'customerName' },
    { title: 'Loại', dataIndex: 'accountTypeName' },
    { title: 'Giao dịch gần nhất', dataIndex: 'lastTransactionAt', render: (value: string) => formatLocalDate(value) },
    { title: 'Ngủ đông từ', dataIndex: 'dormantSince', render: (value: string | null) => formatLocalDate(value) },
  ],
  APPROVED_TICKETS: [
    { title: 'Mã phiếu', dataIndex: 'code', render: (value: string) => <CodeText>{value}</CodeText> },
    { title: 'Loại phiếu', dataIndex: 'typeLabel' },
    { title: 'Tài khoản', dataIndex: 'accountText' },
    { title: 'Người tạo', dataIndex: 'creatorName' },
    { title: 'Người duyệt', dataIndex: 'reviewerName' },
    { title: 'Duyệt lúc', dataIndex: 'reviewedAt', render: (value: string) => formatDateTime(value) },
  ],
}

function ExportPage() {
  const currentUser = useCurrentUser()
  const { message } = App.useApp()
  const { token } = theme.useToken()
  const [type, setType] = useState<ReportType>('ACCOUNTS')
  const [format, setFormat] = useState<ReportFormat>('XLSX')
  const [filters, setFilters] = useState<ReportFilters>(() => initialReportFilters(currentUser.branch?.id ?? null))

  // Giữ nguyên đối tượng khi bộ lọc không đổi, để hẹn giờ 0,4 giây chỉ đặt lại khi người dùng đổi bộ lọc thật.
  const request = useMemo(() => toRequest(type, filters), [type, filters])
  const previewRequest = useDebouncedValue(request, PREVIEW_DELAY_MS)
  const ready = isRequestReady(request)

  const previewQuery = useQuery({
    queryKey: [REPORT_PREVIEW_QUERY_KEY, previewRequest] as const,
    queryFn: () => fetchReportPreview(previewRequest),
    enabled: isRequestReady(previewRequest),
    // Đổi bộ lọc trong cùng báo cáo thì giữ bảng cũ tới khi có kết quả mới; đổi báo cáo thì không, vì khác cột.
    placeholderData: (previous, previousQuery) =>
      previousQuery?.queryKey[1].type === previewRequest.type ? previous : undefined,
  })
  const branchesQuery = useQuery({ queryKey: BRANCHES_QUERY_KEY, queryFn: fetchBranches })
  const accountTypesQuery = useQuery({
    queryKey: ACCOUNT_TYPES_QUERY_KEY,
    queryFn: fetchAccountTypes,
    enabled: type === 'DORMANT_ACCOUNTS',
  })
  const reviewersQuery = useQuery({
    queryKey: REPORT_REVIEWERS_QUERY_KEY,
    queryFn: fetchReportReviewers,
    enabled: type === 'APPROVED_TICKETS',
  })

  const exportMutation = useSendOnce({
    mutationFn: (variables: { request: ReportRequest; format: ReportFormat }) =>
      exportReport(variables.request, variables.format),
    onSuccess: (downloaded) => {
      saveFile(downloaded.file, downloaded.fileName)
      message.success(
        <>
          Đã tải <CodeText>{downloaded.fileName}</CodeText>
        </>,
      )
    },
    onError: (error) => showApiError(error, message),
  })

  // Bảng xem trước chỉ hiện kết quả của đúng báo cáo đang chọn (đổi báo cáo thì hẹn giờ chưa chạy xong).
  const preview = ready && previewRequest.type === type ? previewQuery.data : undefined
  const previewLoading = ready && (request !== previewRequest || previewQuery.isFetching)
  const blockReason = preview === undefined ? null : exportBlockReason(format, preview.total)

  const branchOptions = [
    { value: ALL_BRANCHES, label: 'Tất cả chi nhánh' },
    ...(branchesQuery.data ?? (currentUser.branch === null ? [] : [currentUser.branch])).map((branch) => ({
      value: branch.id,
      label: branch.name,
    })),
  ]

  function changeFilter<T extends ReportType>(reportType: T, changes: Partial<ReportFilters[T]>) {
    setFilters((current) => ({ ...current, [reportType]: { ...current[reportType], ...changes } }))
  }

  return (
    <Flex vertical gap={16}>
      <PageHeading
        breadcrumb={['Báo cáo & Import', 'Xuất báo cáo']}
        title="Xuất báo cáo"
        description="Tạo file Excel hoặc PDF từ dữ liệu tài khoản và phiếu"
      />
      <Card title="Xuất báo cáo">
        <Form layout="vertical">
          <Flex vertical gap={24}>
            <Form.Item label="Loại báo cáo" required style={{ margin: 0 }}>
              <ReportTypeCards value={type} onChange={setType} />
            </Form.Item>

            <div
              style={{
                display: 'grid',
                gridTemplateColumns: 'repeat(auto-fit, minmax(min(260px, 100%), 1fr))',
                gap: '0 24px',
              }}
            >
              {type === 'ACCOUNTS' && (
                <>
                  <Form.Item label="Trạng thái" htmlFor="report-statuses">
                    <Select
                      id="report-statuses"
                      mode="multiple"
                      allowClear
                      placeholder="Tất cả"
                      options={STATUS_OPTIONS}
                      value={filters.ACCOUNTS.statuses}
                      onChange={(statuses: AccountStatus[]) => changeFilter('ACCOUNTS', { statuses })}
                    />
                  </Form.Item>
                  <Form.Item label="Chi nhánh" htmlFor="report-branch">
                    <Select
                      id="report-branch"
                      showSearch
                      optionFilterProp="label"
                      options={branchOptions}
                      value={filters.ACCOUNTS.branchId ?? ALL_BRANCHES}
                      onChange={(branchId: number) =>
                        changeFilter('ACCOUNTS', { branchId: branchId === ALL_BRANCHES ? null : branchId })
                      }
                    />
                  </Form.Item>
                  <Form.Item label="Ngày mở" htmlFor="report-opened">
                    <DatePicker.RangePicker
                      {...DATE_FILTER_LIMITS}
                      id="report-opened"
                      format="DD/MM/YYYY"
                      placeholder={['Từ ngày', 'Đến ngày']}
                      style={{ width: '100%' }}
                      value={toPickerRange(filters.ACCOUNTS.openedFrom, filters.ACCOUNTS.openedTo)}
                      onChange={(range) => {
                        const [openedFrom, openedTo] = toIsoRange(range)
                        changeFilter('ACCOUNTS', { openedFrom, openedTo })
                      }}
                    />
                  </Form.Item>
                  <Form.Item label="Nhóm theo">
                    <Radio.Group
                      optionType="button"
                      options={GROUP_BY_OPTIONS}
                      value={filters.ACCOUNTS.groupBy}
                      onChange={(event) => changeFilter('ACCOUNTS', { groupBy: event.target.value })}
                    />
                  </Form.Item>
                </>
              )}
              {type === 'DORMANT_ACCOUNTS' && (
                <>
                  <Form.Item label="Chi nhánh" htmlFor="report-branch">
                    <Select
                      id="report-branch"
                      showSearch
                      optionFilterProp="label"
                      options={branchOptions}
                      value={filters.DORMANT_ACCOUNTS.branchId ?? ALL_BRANCHES}
                      onChange={(branchId: number) =>
                        changeFilter('DORMANT_ACCOUNTS', { branchId: branchId === ALL_BRANCHES ? null : branchId })
                      }
                    />
                  </Form.Item>
                  <Form.Item label="Loại tài khoản" htmlFor="report-account-type">
                    <Select
                      id="report-account-type"
                      allowClear
                      placeholder="Tất cả"
                      options={(accountTypesQuery.data ?? []).map((accountType) => ({
                        value: accountType.id,
                        label: accountType.name,
                      }))}
                      value={filters.DORMANT_ACCOUNTS.accountTypeId}
                      onChange={(accountTypeId?: number) =>
                        changeFilter('DORMANT_ACCOUNTS', { accountTypeId: accountTypeId ?? null })
                      }
                    />
                  </Form.Item>
                  <Form.Item label="Chuyển ngủ đông trong khoảng" htmlFor="report-dormant">
                    <DatePicker.RangePicker
                      {...DATE_FILTER_LIMITS}
                      id="report-dormant"
                      format="DD/MM/YYYY"
                      placeholder={['Từ ngày', 'Đến ngày']}
                      style={{ width: '100%' }}
                      value={toPickerRange(filters.DORMANT_ACCOUNTS.dormantFrom, filters.DORMANT_ACCOUNTS.dormantTo)}
                      onChange={(range) => {
                        const [dormantFrom, dormantTo] = toIsoRange(range)
                        changeFilter('DORMANT_ACCOUNTS', { dormantFrom, dormantTo })
                      }}
                    />
                  </Form.Item>
                </>
              )}
              {type === 'APPROVED_TICKETS' && (
                <>
                  <Form.Item
                    label="Duyệt trong khoảng"
                    htmlFor="report-reviewed"
                    required
                    validateStatus={ready ? undefined : 'error'}
                    help={ready ? undefined : 'Chọn khoảng ngày duyệt'}
                  >
                    <DatePicker.RangePicker
                      {...DATE_FILTER_LIMITS}
                      id="report-reviewed"
                      format="DD/MM/YYYY"
                      placeholder={['Từ ngày', 'Đến ngày']}
                      style={{ width: '100%' }}
                      value={toPickerRange(filters.APPROVED_TICKETS.reviewedFrom, filters.APPROVED_TICKETS.reviewedTo)}
                      onChange={(range) => {
                        const [reviewedFrom, reviewedTo] = toIsoRange(range)
                        changeFilter('APPROVED_TICKETS', { reviewedFrom, reviewedTo })
                      }}
                    />
                  </Form.Item>
                  <Form.Item label="Loại phiếu" htmlFor="report-ticket-type">
                    <Select
                      id="report-ticket-type"
                      allowClear
                      placeholder="Tất cả"
                      options={TICKET_TYPE_OPTIONS}
                      value={filters.APPROVED_TICKETS.type}
                      onChange={(ticketType?: TicketType) =>
                        changeFilter('APPROVED_TICKETS', { type: ticketType ?? null })
                      }
                    />
                  </Form.Item>
                  <Form.Item label="Người duyệt" htmlFor="report-reviewer">
                    <Select
                      id="report-reviewer"
                      allowClear
                      showSearch
                      optionFilterProp="label"
                      placeholder="Tất cả"
                      options={(reviewersQuery.data ?? []).map((reviewer) => ({
                        value: reviewer.id,
                        label: reviewerLabel(reviewer),
                      }))}
                      value={filters.APPROVED_TICKETS.reviewerId}
                      onChange={(reviewerId?: number) =>
                        changeFilter('APPROVED_TICKETS', { reviewerId: reviewerId ?? null })
                      }
                    />
                  </Form.Item>
                </>
              )}
            </div>

            <Form.Item
              label="Định dạng"
              required
              extra="PDF tối đa 2.000 dòng; nhiều hơn thì chọn Excel."
              style={{ margin: 0 }}
            >
              <Radio.Group
                optionType="button"
                options={FORMAT_OPTIONS}
                value={format}
                onChange={(event) => setFormat(event.target.value)}
              />
            </Form.Item>

            {blockReason !== null && <Alert type="warning" showIcon title={blockReason} />}

            <Flex vertical gap={8}>
              <Flex wrap justify="space-between" align="baseline" gap={12}>
                <Typography.Text strong>Xem trước</Typography.Text>
                <Typography.Text type="secondary">{previewCaption(preview?.total)}</Typography.Text>
              </Flex>
              {ready && previewQuery.isError && <LoadErrorAlert onRetry={() => void previewQuery.refetch()} />}
              <Table
                size="small"
                bordered
                pagination={false}
                scroll={{ x: 'max-content' }}
                rowKey={(row) => ('code' in row ? row.code : row.accountNumber)}
                loading={previewLoading}
                columns={PREVIEW_COLUMNS[type]}
                dataSource={preview?.rows ?? []}
              />
            </Flex>
          </Flex>
        </Form>
        <Flex
          wrap
          justify="space-between"
          align="center"
          gap={12}
          style={{
            margin: '24px -24px -24px',
            padding: '12px 24px',
            borderTop: `1px solid ${token.colorBorderSecondary}`,
          }}
        >
          <Typography.Text type="secondary">
            Tạo file và tải về máy ngay, thường chỉ vài giây. Mỗi lần xuất ghi 1 dòng vào Audit log.
          </Typography.Text>
          <Button
            type="primary"
            icon={<DownloadOutlined />}
            loading={exportMutation.isPending}
            disabled={!ready || blockReason !== null}
            onClick={() => exportMutation.mutate({ request, format })}
          >
            {exportMutation.isPending ? 'Đang tạo file…' : 'Xuất báo cáo'}
          </Button>
        </Flex>
      </Card>
    </Flex>
  )
}

interface ReportTypeCardsProps {
  value: ReportType
  onChange: (type: ReportType) => void
}

/** 3 thẻ chọn báo cáo (Radio dạng thẻ của bản thiết kế): thẻ đang chọn viền đậm màu chính. */
function ReportTypeCards({ value, onChange }: ReportTypeCardsProps) {
  const { token } = theme.useToken()
  return (
    <div
      role="radiogroup"
      aria-label="Loại báo cáo"
      style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(min(200px, 100%), 1fr))', gap: 12 }}
    >
      {REPORT_TYPE_OPTIONS.map((option) => {
        const checked = option.value === value
        return (
          <button
            key={option.value}
            type="button"
            role="radio"
            aria-checked={checked}
            onClick={() => onChange(option.value)}
            style={{
              display: 'flex',
              flexDirection: 'column',
              gap: 4,
              // Viền 2px khi chọn: bớt 1px đệm để thẻ không đổi cỡ.
              padding: checked ? 15 : 16,
              border: checked ? `2px solid ${token.colorPrimary}` : `1px solid ${token.colorBorder}`,
              borderRadius: token.borderRadiusLG,
              background: checked ? token.colorPrimaryBg : token.colorBgContainer,
              color: token.colorText,
              font: 'inherit',
              textAlign: 'left',
              cursor: 'pointer',
            }}
          >
            <Typography.Text strong>{option.title}</Typography.Text>
            <Typography.Text type="secondary" style={{ fontSize: token.fontSizeSM }}>
              {option.caption}
            </Typography.Text>
          </button>
        )
      })}
    </div>
  )
}

/** Báo cáo đang chọn kèm bộ lọc của đúng báo cáo đó. */
function toRequest(type: ReportType, filters: ReportFilters): ReportRequest {
  switch (type) {
    case 'ACCOUNTS':
      return { type, filter: filters.ACCOUNTS }
    case 'DORMANT_ACCOUNTS':
      return { type, filter: filters.DORMANT_ACCOUNTS }
    case 'APPROVED_TICKETS':
      return { type, filter: filters.APPROVED_TICKETS }
  }
}

/** Giá trị đi sau value delayMs mili giây: value đổi liên tục thì chỉ lấy giá trị cuối. */
function useDebouncedValue<T>(value: T, delayMs: number): T {
  const [debounced, setDebounced] = useState(value)
  useEffect(() => {
    const timer = window.setTimeout(() => setDebounced(value), delayMs)
    return () => window.clearTimeout(timer)
  }, [value, delayMs])
  return debounced
}

export default ExportPage
