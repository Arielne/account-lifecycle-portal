// Khoảng ngày chọn được ở các bộ lọc theo ngày (Tất cả phiếu, Audit log, Xuất báo cáo). Backend từ chối ngày ngoài năm
// 1900–2100, nên ô chọn ngày khóa sẵn các ngày đó: gõ tay cũng không nhận.
import dayjs from 'dayjs'

const FIRST_DATE = '1900-01-01'
const LAST_DATE = '2100-12-31'

/** Truyền thẳng vào RangePicker: <DatePicker.RangePicker {...DATE_FILTER_LIMITS} />. */
export const DATE_FILTER_LIMITS = { minDate: dayjs(FIRST_DATE), maxDate: dayjs(LAST_DATE) }

/** Ngày dạng 2026-11-05 có nằm trong khoảng lọc được không; dạng này so theo chữ cũng là so theo ngày. */
export function isFilterableDate(isoDate: string): boolean {
  return isoDate >= FIRST_DATE && isoDate <= LAST_DATE
}
