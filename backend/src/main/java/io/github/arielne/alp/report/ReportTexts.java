package io.github.arielne.alp.report;

import java.text.Normalizer;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Chữ dùng chung của 3 báo cáo (spec báo cáo mục 5, 6, 9): ngày, số có dấu chấm ngăn hàng nghìn, khoảng ngày, tên
 * file. Ngày giờ đọc theo giờ Việt Nam, không theo múi giờ của máy chạy backend (container chạy giờ UTC).
 */
final class ReportTexts {

    static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi-VN");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("ddMMyyyy");
    private static final String BRANCH_PREFIX = "Chi nhánh ";

    private ReportTexts() {
    }

    /** "19/10/2026"; không có ngày thì chuỗi rỗng. */
    static String date(LocalDate date) {
        return date == null ? "" : DATE.format(date);
    }

    /** "19/10/2026 10:42" theo giờ Việt Nam; không có thì chuỗi rỗng. */
    static String dateTime(OffsetDateTime time) {
        return time == null ? "" : DATE_TIME.format(time.atZoneSameInstant(VIETNAM));
    }

    /** "2.345": dấu chấm ngăn hàng nghìn như mọi màn khác. */
    static String count(long value) {
        return NumberFormat.getIntegerInstance(VIETNAMESE).format(value);
    }

    /**
     * Khoảng ngày của bộ lọc: "01/10/2026–19/10/2026"; chỉ có ngày đầu là "từ 01/10/2026", chỉ có ngày cuối là
     * "đến 19/10/2026"; không lọc ngày thì null.
     */
    static String dateRange(LocalDate from, LocalDate to) {
        if (from == null && to == null) {
            return null;
        }
        if (to == null) {
            return "từ " + date(from);
        }
        if (from == null) {
            return "đến " + date(to);
        }
        return date(from) + "–" + date(to);
    }

    /** Tên chi nhánh bỏ chữ "Chi nhánh" ở đầu: "Chi nhánh Tân Phú" thành "Tân Phú"; dùng trong tên file, câu ngắn. */
    static String shortBranchName(String branchName) {
        if (branchName.startsWith(BRANCH_PREFIX)) {
            return branchName.substring(BRANCH_PREFIX.length());
        }
        return branchName;
    }

    /**
     * Tên file theo bản thiết kế (spec báo cáo mục 6): tai-khoan_TanPhu_19102026.xlsx. Phần chi nhánh là tên ngắn
     * bỏ dấu, bỏ khoảng trắng; không lọc chi nhánh (branchName null) thì bỏ phần này. Ngày là ngày xuất theo giờ
     * Việt Nam: 23:30 ngày 18 giờ UTC là ngày 19.
     */
    static String fileName(ReportType type, String branchName, ReportFormat format, Instant exportedAt) {
        StringBuilder name = new StringBuilder(type.getFileNamePrefix());
        if (branchName != null) {
            String branchPart = asciiWord(shortBranchName(branchName));
            if (!branchPart.isEmpty()) {
                name.append('_').append(branchPart);
            }
        }
        name.append('_').append(FILE_DATE.format(exportedAt.atZone(VIETNAM)));
        return name.append('.').append(format.getExtension()).toString();
    }

    /** Bỏ dấu tiếng Việt (cả đ, Đ) rồi bỏ mọi ký tự không phải chữ, số: "Tân Phú" thành "TanPhu". */
    static String asciiWord(String text) {
        String withoutMarks = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return withoutMarks.replace('đ', 'd').replace('Đ', 'D').replaceAll("[^A-Za-z0-9]", "");
    }
}
