package io.github.arielne.alp.report;

import io.github.arielne.alp.ticket.TicketType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/**
 * Bộ lọc của báo cáo Phiếu đã duyệt (spec báo cáo mục 5.3, R2). Khoảng ngày duyệt bắt buộc, theo giờ Việt Nam; type
 * (cả phiếu lô) và reviewerId bỏ trống là không lọc.
 */
public record ApprovedTicketReportFilter(
        @NotNull(message = "Chọn ngày duyệt từ")
        LocalDate reviewedFrom,

        @NotNull(message = "Chọn ngày duyệt đến")
        LocalDate reviewedTo,

        TicketType type,
        Long reviewerId) {

    @AssertTrue(message = "Ngày bắt đầu không được sau ngày kết thúc")
    public boolean isReviewedRangeValid() {
        return reviewedFrom == null || reviewedTo == null || !reviewedFrom.isAfter(reviewedTo);
    }
}
