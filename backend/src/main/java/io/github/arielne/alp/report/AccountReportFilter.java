package io.github.arielne.alp.report;

import io.github.arielne.alp.account.AccountStatus;
import jakarta.validation.constraints.AssertTrue;
import java.time.LocalDate;
import java.util.List;

/**
 * Bộ lọc của báo cáo Danh sách tài khoản (spec báo cáo mục 5.1), gửi trong thân request. Ô bỏ trống là không lọc theo
 * ô đó: statuses rỗng là mọi trạng thái, branchId rỗng là mọi chi nhánh. Có lọc ngày mở thì tài khoản Chờ mở (chưa có
 * ngày mở) không ra. groupBy rỗng là nhóm theo trạng thái. Trạng thái lạ thì Jackson không đọc được thân request: 400.
 */
public record AccountReportFilter(
        List<AccountStatus> statuses,
        Long branchId,
        LocalDate openedFrom,
        LocalDate openedTo,
        ReportGroupBy groupBy) {

    @AssertTrue(message = "Ngày bắt đầu không được sau ngày kết thúc")
    public boolean isOpenedRangeValid() {
        return openedFrom == null || openedTo == null || !openedFrom.isAfter(openedTo);
    }

    /** Mọi trạng thái khi không chọn trạng thái nào. */
    public List<AccountStatus> statusesOrEmpty() {
        return statuses == null ? List.of() : statuses;
    }

    public ReportGroupBy groupByOrDefault() {
        return groupBy == null ? ReportGroupBy.STATUS : groupBy;
    }
}
