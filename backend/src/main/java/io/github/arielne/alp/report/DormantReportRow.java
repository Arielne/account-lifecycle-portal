package io.github.arielne.alp.report;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/**
 * Một dòng của báo cáo Tài khoản ngủ đông (spec báo cáo mục 5.2): dùng cho bảng xem trước, file Excel và mẫu PDF.
 * dormantSince là ngày (giờ Việt Nam) của lần chuyển Ngủ đông gần nhất; rỗng khi tài khoản chuyển trước khi có bảng
 * lịch sử trạng thái.
 */
@Getter
@Setter
public class DormantReportRow {

    private String accountNumber;
    private String customerName;
    private String accountTypeName;
    private String branchName;
    private LocalDate lastTransactionAt;
    private LocalDate dormantSince;

    @JsonIgnore
    public String getLastTransactionAtText() {
        return ReportTexts.date(lastTransactionAt);
    }

    @JsonIgnore
    public String getDormantSinceText() {
        return ReportTexts.date(dormantSince);
    }
}
