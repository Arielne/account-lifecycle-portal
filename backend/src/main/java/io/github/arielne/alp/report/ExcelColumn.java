package io.github.arielne.alp.report;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.function.Function;

/**
 * Một cột của file Excel (spec báo cáo mục 6.1): tiêu đề, độ rộng tính bằng số ký tự, kiểu ô, cách lấy giá trị của
 * một dòng. Độ rộng đặt sẵn: tự đo độ rộng chậm và cần font trên máy chủ.
 */
record ExcelColumn<T>(String header, int width, Kind kind, Function<T, Object> value) {

    /** Kiểu ô: chữ (cả số tài khoản, CCCD đã che, để không mất số 0 ở đầu), ngày, ngày giờ. */
    enum Kind {
        TEXT, DATE, DATE_TIME
    }

    static <T> ExcelColumn<T> text(String header, int width, Function<T, String> value) {
        return new ExcelColumn<>(header, width, Kind.TEXT, value::apply);
    }

    static <T> ExcelColumn<T> date(String header, int width, Function<T, LocalDate> value) {
        return new ExcelColumn<>(header, width, Kind.DATE, value::apply);
    }

    static <T> ExcelColumn<T> dateTime(String header, int width, Function<T, OffsetDateTime> value) {
        return new ExcelColumn<>(header, width, Kind.DATE_TIME, value::apply);
    }
}
