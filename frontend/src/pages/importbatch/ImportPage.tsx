// Màn Import Excel (CN-18, màn 3.11, spec import mục 10.2): tải file mẫu, tải file lên để backend kiểm tra từng dòng
// (chạy nền), xem kết quả, gửi các dòng hợp lệ thành 1 phiếu lô chờ duyệt. Mã lô nằm trên URL (?lo=): tải lại trang
// hay mở lại đường dẫn vẫn thấy lô đó (I11). Trình duyệt chặn trước file sai đuôi, quá 5 MB; backend vẫn kiểm lại.
import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import {
  Alert,
  App,
  Badge,
  Button,
  Card,
  Flex,
  Form,
  Input,
  Progress,
  Segmented,
  Skeleton,
  Spin,
  Statistic,
  Table,
  theme,
  Typography,
  Upload,
} from 'antd'
import type { TableColumnsType } from 'antd'
import { DownloadOutlined, FileExcelOutlined, InboxOutlined } from '@ant-design/icons'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import dayjs from 'dayjs'
import { readApiError, showApiError } from '../../api/apiError.ts'
import { useSendOnce } from '../../api/useSendOnce.ts'
import CodeText from '../../components/CodeText.tsx'
import { saveFile } from '../../components/fileSave.ts'
import LoadErrorAlert from '../../components/LoadErrorAlert.tsx'
import PageHeading from '../../components/PageHeading.tsx'
import { formatLocalDate, formatNumber } from '../catalog/format.ts'
import { TICKETS_QUERY_KEY } from '../ticket/ticketApi.ts'
import { formatFileSize } from '../ticket/ticketFormat.ts'
import {
  fetchErrorFile,
  fetchImportBatch,
  fetchImportRows,
  fetchTemplateFile,
  IMPORT_BATCH_QUERY_KEY,
  IMPORT_ROWS_QUERY_KEY,
  submitImportBatch,
  uploadImportFile,
  type ImportBatch,
  type ImportRow,
  type ImportRowScope,
} from './importApi.ts'
import {
  checkedPercent,
  fileProblem,
  progressText,
  ROW_RESULT_BADGES,
  submitLabel,
  ticketRowCount,
} from './importFormat.ts'

const BATCH_PARAM = 'lo'
const POLL_INTERVAL_MS = 2000
const REQUESTING_UNIT_MAX_LENGTH = 150
const ALL = 'ALL'

/** Ô lọc của bảng kết quả: mọi dòng, dòng hợp lệ, dòng lỗi. */
type RowFilter = typeof ALL | 'VALID' | 'ERROR'

const STEPS = [
  'Tải file mẫu',
  'Điền mỗi dòng một khách hàng, đủ cột bắt buộc',
  'Tải lên để hệ thống kiểm tra',
  'Gửi các dòng hợp lệ thành 1 phiếu lô chờ duyệt',
]

/** File vừa tải lên trong phiên này: chỉ để hiện cỡ file; tải lại trang thì không còn (spec mục 10.2). */
interface UploadedFile {
  batchId: number
  sizeBytes: number
}

function ImportPage() {
  const { message } = App.useApp()
  const [searchParams, setSearchParams] = useSearchParams()
  const batchId = readBatchId(searchParams.get(BATCH_PARAM))
  const [uploadedFile, setUploadedFile] = useState<UploadedFile | null>(null)
  const [uploadError, setUploadError] = useState<string | null>(null)
  const [requestingUnit, setRequestingUnit] = useState('')

  const batchQuery = useQuery({
    queryKey: [IMPORT_BATCH_QUERY_KEY, batchId],
    queryFn: () => fetchImportBatch(batchId as number),
    enabled: batchId !== null,
    // Hỏi lại 2 giây một lần tới khi lô hết Đang kiểm tra.
    refetchInterval: (query) => (query.state.data?.status === 'CHECKING' ? POLL_INTERVAL_MS : false),
  })

  const uploadMutation = useMutation({
    mutationFn: uploadImportFile,
    onSuccess: (id, file) => {
      setUploadedFile({ batchId: id, sizeBytes: file.size })
      setSearchParams({ [BATCH_PARAM]: String(id) })
    },
    onError: (error) => {
      const apiError = readApiError(error)
      if (apiError?.status === 400) {
        setUploadError(apiError.message)
        return
      }
      showApiError(error, message)
    },
  })

  /** Chặn trước file sai đuôi hoặc quá 5 MB; file hợp lệ thì tải lên ngay. */
  function chooseFile(file: File) {
    const problem = fileProblem(file)
    setUploadError(problem)
    if (problem === null) {
      uploadMutation.mutate(file)
    }
  }

  /** "Chọn file khác": bỏ ?lo khỏi URL, quay về vùng tải file. */
  function chooseAnotherFile() {
    setUploadError(null)
    setSearchParams({})
  }

  const batch = batchQuery.data
  const submitted = batch?.status === 'SUBMITTED'
  return (
    <Flex vertical gap={16}>
      <PageHeading
        breadcrumb={['Báo cáo & Import', 'Import Excel']}
        title="Import Excel"
        description="Mở tài khoản cho nhiều khách mới từ 1 file Excel"
      />
      <Card title="Import mở tài khoản từ file Excel (1 hoặc nhiều khách)" extra={<TemplateButton />}>
        <Flex vertical gap={16}>
          <Flex component="ol" wrap gap={24} style={{ margin: 0, padding: 0, listStyle: 'none' }}>
            {STEPS.map((step, index) => (
              <li key={step}>
                <Typography.Text>
                  <Typography.Text strong>{index + 1}.</Typography.Text> {step}
                </Typography.Text>
              </li>
            ))}
          </Flex>
          <Typography.Text type="secondary">
            File mẫu gồm: Họ tên, Ngày sinh, Giới tính (không bắt buộc), Số CCCD, Ngày cấp, Nơi cấp, Điện thoại, Email,
            Địa chỉ thường trú, Mã loại tài khoản — đủ như màn Tạo phiếu.
          </Typography.Text>
          <Form layout="vertical" style={{ maxWidth: 420 }}>
            <Form.Item
              label="Đơn vị đề nghị (không bắt buộc)"
              help="Chỉ để ghi nhận và lọc phiếu; khách trong lô vẫn là khách hàng cá nhân."
              style={{ marginBottom: 0 }}
            >
              <Input
                placeholder="Tên công ty, trường… gửi danh sách"
                maxLength={REQUESTING_UNIT_MAX_LENGTH}
                value={submitted ? (batch.requestingUnit ?? '') : requestingUnit}
                disabled={submitted}
                onChange={(event) => setRequestingUnit(event.target.value)}
              />
            </Form.Item>
          </Form>
          {batchId === null ? (
            <UploadArea uploading={uploadMutation.isPending} error={uploadError} onChoose={chooseFile} />
          ) : (
            <BatchProgress
              batchQuery={batchQuery}
              sizeBytes={uploadedFile?.batchId === batchId ? uploadedFile.sizeBytes : null}
              onChooseAnother={chooseAnotherFile}
            />
          )}
        </Flex>
      </Card>
      {batch?.status === 'CHECKING' && (
        <Card title="Kết quả kiểm tra" extra={<Typography.Text type="secondary">Đang xử lý…</Typography.Text>}>
          <Skeleton active paragraph={{ rows: 6 }} />
        </Card>
      )}
      {/* key theo mã lô: đổi sang lô khác thì bộ lọc, số trang của bảng về mặc định. */}
      {(batch?.status === 'CHECKED' || submitted) && (
        <CheckResult key={batch.id} batch={batch} requestingUnit={requestingUnit} />
      )}
    </Flex>
  )
}

/** ?lo= là số nguyên dương; giá trị lạ (người dùng sửa tay URL) thì coi như chưa có lô. */
function readBatchId(text: string | null): number | null {
  if (text === null || !/^\d+$/.test(text) || Number(text) === 0) {
    return null
  }
  return Number(text)
}

/** Nút "Tải file Excel mẫu": tải qua httpClient rồi lưu về máy. */
function TemplateButton() {
  const { message } = App.useApp()
  const [loading, setLoading] = useState(false)

  async function download() {
    setLoading(true)
    try {
      const downloaded = await fetchTemplateFile()
      saveFile(downloaded.file, downloaded.fileName)
    } catch (error) {
      showApiError(error, message)
    } finally {
      setLoading(false)
    }
  }

  return (
    <Button icon={<DownloadOutlined />} loading={loading} onClick={() => void download()}>
      Tải file Excel mẫu
    </Button>
  )
}

interface UploadAreaProps {
  uploading: boolean
  error: string | null
  onChoose: (file: File) => void
}

/** Vùng kéo thả 1 file; lỗi (của trình duyệt hoặc 400 của backend) hiện ngay dưới vùng tải. */
function UploadArea({ uploading, error, onChoose }: UploadAreaProps) {
  return (
    <Flex vertical gap={8}>
      <Spin spinning={uploading}>
        <Upload.Dragger
          accept=".xlsx"
          maxCount={1}
          showUploadList={false}
          disabled={uploading}
          beforeUpload={(file) => {
            onChoose(file)
            // Tự gọi API ở onChoose; Upload không tự gửi và không giữ file trong danh sách của nó.
            return Upload.LIST_IGNORE
          }}
        >
          <p className="ant-upload-drag-icon">
            <InboxOutlined />
          </p>
          <p className="ant-upload-text">Kéo thả file Excel vào đây hoặc bấm để chọn</p>
          <p className="ant-upload-hint">Chỉ nhận .xlsx theo đúng file mẫu · tối đa 1.000 dòng · 5 MB</p>
        </Upload.Dragger>
      </Spin>
      {error !== null && <Typography.Text type="danger">{error}</Typography.Text>}
    </Flex>
  )
}

interface BatchProgressProps {
  batchQuery: { data?: ImportBatch; isPending: boolean; error: Error | null }
  /** Cỡ file khi vừa tải lên trong phiên này; null khi mở lại đường dẫn. */
  sizeBytes: number | null
  onChooseAnother: () => void
}

/** Tên file, số dòng, nút "Chọn file khác" và tiến độ kiểm tra; lô FAILED thì báo lỗi kèm lý do. */
function BatchProgress({ batchQuery, sizeBytes, onChooseAnother }: BatchProgressProps) {
  const chooseAnother = (
    <Button size="small" onClick={onChooseAnother}>
      Chọn file khác
    </Button>
  )
  if (batchQuery.error !== null) {
    // Lô không có hoặc không được xem (403, 404): câu của backend, không có nút thử lại vì thử lại vẫn lỗi.
    return (
      <Alert
        type="error"
        showIcon
        title={readApiError(batchQuery.error)?.message ?? 'Không tải được lô import. Vui lòng thử lại.'}
        action={chooseAnother}
      />
    )
  }
  const batch = batchQuery.data
  if (batch === undefined) {
    return <Skeleton active paragraph={{ rows: 1 }} />
  }
  const rowsText = `${formatNumber(batch.totalRows)} dòng dữ liệu`
  return (
    <Flex vertical gap={8}>
      <Flex wrap align="center" gap={8}>
        <FileExcelOutlined />
        <Typography.Text strong>{batch.fileName}</Typography.Text>
        <Typography.Text type="secondary">
          {sizeBytes === null ? rowsText : `${formatFileSize(sizeBytes)} · ${rowsText}`}
        </Typography.Text>
        {batch.status !== 'FAILED' && (
          <Button type="link" size="small" onClick={onChooseAnother}>
            Chọn file khác
          </Button>
        )}
      </Flex>
      {batch.status === 'FAILED' ? (
        <Alert type="error" showIcon title={batch.failureReason ?? ''} action={chooseAnother} />
      ) : (
        <>
          <Progress percent={checkedPercent(batch)} status={batch.status === 'CHECKING' ? 'active' : 'success'} />
          <Typography.Text type="secondary">{progressText(batch)}</Typography.Text>
        </>
      )}
    </Flex>
  )
}

interface CheckResultProps {
  batch: ImportBatch
  requestingUnit: string
}

/** Kết quả kiểm tra: số đếm, nút tải file lỗi, nút Gửi, bảng các dòng lọc theo kết quả, phân trang ở backend. */
function CheckResult({ batch, requestingUnit }: CheckResultProps) {
  const { message } = App.useApp()
  const { token } = theme.useToken()
  const queryClient = useQueryClient()
  const [filter, setFilter] = useState<RowFilter>(ALL)
  const [page, setPage] = useState(1)
  const [downloading, setDownloading] = useState(false)

  const scope = rowScope(filter, batch.status === 'SUBMITTED')
  const rowsQuery = useQuery({
    queryKey: [IMPORT_ROWS_QUERY_KEY, batch.id, scope ?? ALL, page],
    queryFn: () => fetchImportRows(batch.id, scope, '', page),
    // Đổi trang thì giữ bảng cũ tới khi có trang mới, bảng không bị nháy trống.
    placeholderData: keepPreviousData,
  })

  /** Tải lại lô và bảng: sau khi gửi, hoặc khi gửi bị 409 vì có dòng vừa thành lỗi (I2). */
  function reload() {
    void queryClient.invalidateQueries({ queryKey: [IMPORT_BATCH_QUERY_KEY, batch.id] })
    void queryClient.invalidateQueries({ queryKey: [IMPORT_ROWS_QUERY_KEY, batch.id] })
  }

  const submitMutation = useSendOnce({
    mutationFn: () => submitImportBatch(batch.id, requestingUnit),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: [TICKETS_QUERY_KEY] })
      reload()
    },
    onError: (error) => {
      const apiError = readApiError(error)
      if (apiError?.status === 409) {
        message.warning(apiError.message)
        reload()
        return
      }
      showApiError(error, message)
    },
  })

  async function downloadErrorFile() {
    setDownloading(true)
    try {
      const downloaded = await fetchErrorFile(batch.id, batch.fileName.replace(/\.xlsx$/i, '') + '_loi.xlsx')
      saveFile(downloaded.file, downloaded.fileName)
    } catch (error) {
      showApiError(error, message)
    } finally {
      setDownloading(false)
    }
  }

  const ticket = submitMutation.data ?? submittedTicket(batch)
  const filterOptions = [
    { value: ALL, label: countLabel('Tất cả', batch.totalRows) },
    { value: 'VALID', label: countLabel('Hợp lệ', batch.validRows) },
    { value: 'ERROR', label: countLabel('Lỗi', batch.errorRows) },
  ]
  return (
    <Card title="Kết quả kiểm tra" extra={<CheckedAtText checkedAt={batch.checkedAt} />}>
      <Flex vertical gap={16}>
        <Flex wrap justify="space-between" align="flex-end" gap={16}>
          <Flex wrap gap={48}>
            <Statistic
              title="Tổng số dòng"
              value={batch.totalRows}
              formatter={(value) => formatNumber(Number(value))}
            />
            <Statistic
              title="Hợp lệ"
              value={batch.validRows}
              formatter={(value) => formatNumber(Number(value))}
              styles={{ content: { color: token.colorSuccess } }}
            />
            <Statistic
              title="Lỗi"
              value={batch.errorRows}
              formatter={(value) => formatNumber(Number(value))}
              styles={{ content: { color: token.colorError } }}
            />
          </Flex>
          <Flex wrap gap={8}>
            {batch.errorRows > 0 && (
              <Button icon={<DownloadOutlined />} loading={downloading} onClick={() => void downloadErrorFile()}>
                Tải file lỗi ({formatNumber(batch.errorRows)} dòng)
              </Button>
            )}
            {ticket === null && (
              <Button
                type="primary"
                disabled={batch.validRows === 0}
                loading={submitMutation.isPending}
                onClick={() => submitMutation.mutate()}
              >
                {submitLabel(batch.validRows)}
              </Button>
            )}
          </Flex>
        </Flex>
        {ticket !== null && (
          <Alert
            type="success"
            showIcon
            title={
              <>
                Đã gửi phiếu <CodeText>{ticket.ticketCode}</CodeText> · Mở tài khoản theo lô (
                {formatNumber(ticket.rowCount)} khách). Tài khoản chỉ được tạo sau khi kiểm soát viên duyệt.
              </>
            }
            action={<Link to={`/phieu/${ticket.ticketId}`}>Xem phiếu</Link>}
          />
        )}
        <Flex wrap align="center" gap={12}>
          <Segmented
            options={filterOptions}
            value={filter}
            onChange={(value) => {
              setFilter(value as RowFilter)
              setPage(1)
            }}
          />
          <Typography.Text type="secondary">
            Các dòng hợp lệ gộp thành 1 phiếu lô, dù file có 1 dòng hay nhiều dòng. Dòng lỗi không được gửi.
          </Typography.Text>
        </Flex>
        {rowsQuery.isError && <LoadErrorAlert onRetry={() => void rowsQuery.refetch()} />}
        <Table
          rowKey="id"
          size="small"
          loading={rowsQuery.isPending}
          columns={ROW_COLUMNS}
          dataSource={rowsQuery.data?.items ?? []}
          onRow={(row) => ({ style: { background: row.result === 'ERROR' ? token.colorErrorBg : undefined } })}
          pagination={{
            current: page,
            pageSize: 10,
            total: rowsQuery.data?.total ?? 0,
            showSizeChanger: false,
            hideOnSinglePage: true,
            showTotal: (total, range) => `${range[0]}–${range[1]} trên ${formatNumber(total)}`,
            onChange: setPage,
          }}
        />
      </Flex>
    </Card>
  )
}

/**
 * Nhóm dòng cần hỏi backend theo ô lọc. Lô đã gửi thì dòng hợp lệ nằm trong phiếu và đổi kết quả khi duyệt (Đã tạo,
 * Đã bỏ), nên hỏi TICKET để vẫn thấy đủ; hỏi VALID thì lô đã duyệt không còn dòng nào.
 */
function rowScope(filter: RowFilter, submitted: boolean): ImportRowScope | undefined {
  if (filter === ALL) {
    return undefined
  }
  return filter === 'VALID' && submitted ? 'TICKET' : filter
}

/** "Xong lúc 10:21 · 19/10/2026" (giờ của máy người xem). */
function CheckedAtText({ checkedAt }: { checkedAt: string | null }) {
  if (checkedAt === null) {
    return null
  }
  return <Typography.Text type="secondary">Xong lúc {dayjs(checkedAt).format('HH:mm · DD/MM/YYYY')}</Typography.Text>
}

/** Nhãn của ô lọc kèm số dòng, ví dụ "Hợp lệ 186". */
function countLabel(label: string, count: number) {
  return (
    <span>
      {label} <Typography.Text type="secondary">{formatNumber(count)}</Typography.Text>
    </span>
  )
}

/** Lô đã gửi: phiếu lô và số khách còn trong phiếu; lô chưa gửi là null. */
function submittedTicket(batch: ImportBatch) {
  if (batch.ticketId === null || batch.ticketCode === null) {
    return null
  }
  return { ticketId: batch.ticketId, ticketCode: batch.ticketCode, rowCount: ticketRowCount(batch) }
}

const ROW_COLUMNS: TableColumnsType<ImportRow> = [
  { title: 'Dòng', key: 'rowNumber', width: 72, render: (_value, row) => <CodeText>{row.rowNumber}</CodeText> },
  { title: 'Họ tên', key: 'fullName', render: (_value, row) => row.fullName ?? '—' },
  { title: 'Số CCCD', key: 'cccd', render: (_value, row) => <CodeText>{row.cccd ?? '—'}</CodeText> },
  { title: 'Ngày sinh', key: 'dateOfBirth', render: (_value, row) => formatLocalDate(row.dateOfBirth) },
  {
    title: 'Mã loại TK',
    key: 'accountTypeCode',
    render: (_value, row) => <CodeText>{row.accountTypeCode ?? '—'}</CodeText>,
  },
  {
    title: 'Kết quả',
    key: 'result',
    render: (_value, row) => {
      const badge = ROW_RESULT_BADGES[row.result]
      return <Badge status={badge.status} text={badge.text} />
    },
  },
  {
    title: 'Lý do',
    key: 'errorReason',
    render: (_value, row) =>
      row.errorReason === null ? '—' : <Typography.Text type="danger">{row.errorReason}</Typography.Text>,
  },
]

export default ImportPage
