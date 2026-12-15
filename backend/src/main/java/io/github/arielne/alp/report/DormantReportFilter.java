package io.github.arielne.alp.report;

import jakarta.validation.constraints.AssertTrue;
import java.time.LocalDate;

/**
 * Bộ lọc của báo cáo Tài khoản ngủ đông (spec báo cáo mục 5.2). Ô bỏ trống là không lọc theo ô đó. dormantFrom,
 * dormantTo là khoảng ngày chuyển Ngủ đông theo giờ Việt Nam; tài khoản không có dòng lịch sử chuyển Ngủ đông thì
 * không ra khi có lọc khoảng ngày.
 */
public record DormantReportFilter(
        Long branchId,
        Long accountTypeId,
        LocalDate dormantFrom,
        LocalDate dormantTo) {

    @AssertTrue(message = "Ngày bắt đầu không được sau ngày kết thúc")
    public boolean isDormantRangeValid() {
        return dormantFrom == null || dormantTo == null || !dormantFrom.isAfter(dormantTo);
    }
}
