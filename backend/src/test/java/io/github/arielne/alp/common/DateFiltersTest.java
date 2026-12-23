package io.github.arielne.alp.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

/** Test nhanh cho DateFilters: đổi khoảng ngày của bộ lọc sang mốc giờ Việt Nam, chặn ngày quá xa. */
class DateFiltersTest {

    @Test
    @DisplayName("Khoảng ngày tính theo giờ Việt Nam: từ 0 giờ ngày đầu tới trước 0 giờ ngày sau ngày cuối")
    void rangeUsesVietnamTime() {
        LocalDate date = LocalDate.of(2026, 12, 22);

        assertEquals(OffsetDateTime.parse("2026-12-22T00:00+07:00"), DateFilters.startOf(date));
        assertEquals(OffsetDateTime.parse("2026-12-23T00:00+07:00"), DateFilters.endOf(date));
        assertEquals(date, DateFilters.checked(date));
    }

    @Test
    @DisplayName("Ngày để trống thì không lọc")
    void emptyDateMeansNoFilter() {
        assertNull(DateFilters.startOf(null));
        assertNull(DateFilters.endOf(null));
        assertNull(DateFilters.checked(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1899-12-31", "2101-01-01", "+999999999-12-31", "-999999999-01-01"})
    @DisplayName("Ngày ngoài năm 1900–2100: báo 400, không thành lỗi hệ thống")
    void farDateIsRejected(String text) {
        LocalDate date = LocalDate.parse(text);

        for (Runnable filter : new Runnable[] {() -> DateFilters.startOf(date), () -> DateFilters.endOf(date),
            () -> DateFilters.checked(date)}) {
            BusinessException exception = assertThrows(BusinessException.class, filter::run);
            assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
            assertEquals("Ngày lọc phải trong khoảng năm 1900 đến 2100", exception.getMessage());
        }
    }
}
