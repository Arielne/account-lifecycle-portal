package io.github.arielne.alp.report;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.arielne.alp.account.AccountStatus;
import io.github.arielne.alp.ticket.TicketType;
import java.time.OffsetDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * Một phiếu Đã duyệt hoặc Hoàn tất của báo cáo Phiếu đã duyệt (spec báo cáo mục 5.3): dùng cho bảng xem trước, file
 * Excel và mẫu PDF. Phiếu lô không gắn tài khoản: batchAccountCount là số tài khoản lô đã tạo.
 */
@Getter
@Setter
public class ApprovedTicketReportRow {

    private String code;
    private TicketType type;
    private AccountStatus fromStatus;
    private String accountNumber;
    private Integer batchAccountCount;
    private String branchName;
    private String creatorName;
    private String reviewerName;
    private OffsetDateTime reviewedAt;

    /** Tên loại phiếu như mọi màn: Gỡ phong tỏa cho tài khoản Ngủ đông là "Kích hoạt lại". */
    public String getTypeLabel() {
        return type == null ? "" : type.labelFor(fromStatus);
    }

    /** Số tài khoản; phiếu lô là "Theo lô · 186 tài khoản". */
    public String getAccountText() {
        if (batchAccountCount != null) {
            return "Theo lô · " + ReportTexts.count(batchAccountCount) + " tài khoản";
        }
        return accountNumber == null ? "" : accountNumber;
    }

    @JsonIgnore
    public String getReviewedAtText() {
        return ReportTexts.dateTime(reviewedAt);
    }
}
