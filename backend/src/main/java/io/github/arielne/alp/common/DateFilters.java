package io.github.arielne.alp.common;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import org.springframework.http.HttpStatus;

/**
 * Đổi khoảng ngày người dùng chọn ở bộ lọc (báo cáo, Audit log, Tất cả phiếu) thành 2 mốc giờ để so với cột thời gian
 * trong database, tính theo giờ Việt Nam. So thẳng ngày với cột (giờ UTC) thì việc làm từ 0 giờ tới 7 giờ sáng bị tính
 * sang ngày trước. Ngày trống giữ null, tức không lọc. Ngày ngoài năm 1900–2100 thì 400: LocalDate nhận cả năm
 * 999999999, còn phép cộng ngày và Postgres thì không, để lọt sẽ thành lỗi hệ thống.
 */
public final class DateFilters {

    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int MIN_YEAR = 1900;
    private static final int MAX_YEAR = 2100;

    private DateFilters() {
    }

    /** Ngày đầu của khoảng: 0 giờ ngày đó. */
    public static OffsetDateTime startOf(LocalDate date) {
        return checked(date) == null ? null : date.atStartOfDay(VIETNAM).toOffsetDateTime();
    }

    /** Ngày cuối của khoảng, dùng với dấu nhỏ hơn: 0 giờ của ngày hôm sau. */
    public static OffsetDateTime endOf(LocalDate date) {
        return checked(date) == null ? null : date.plusDays(1).atStartOfDay(VIETNAM).toOffsetDateTime();
    }

    /** Ngày so thẳng với cột kiểu date thì không cần đổi, chỉ kiểm. */
    public static LocalDate checked(LocalDate date) {
        if (date != null && (date.getYear() < MIN_YEAR || date.getYear() > MAX_YEAR)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "Ngày lọc phải trong khoảng năm 1900 đến 2100");
        }
        return date;
    }
}
