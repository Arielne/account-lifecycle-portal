package io.github.arielne.alp.report;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.arielne.alp.account.AccountStatus;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/**
 * Một dòng của báo cáo Danh sách tài khoản (spec báo cáo mục 5.1). Dùng cho bảng xem trước (JSON), file Excel và
 * nguồn dữ liệu bean của mẫu PDF: Jasper đọc từng trường qua getter (Lombok @Getter). Không có điện thoại, email
 * (QT-06); CCCD đã che theo QT-05.
 */
@Getter
@Setter
public class AccountReportRow {

    private String accountNumber;
    private String customerName;
    /** CCCD đã che; chỉ có trong file, bảng xem trước không có cột này nên không trả trong JSON. */
    @JsonIgnore
    private String cccd;
    private String accountTypeName;
    private AccountStatus status;
    private String branchName;
    private LocalDate openedAt;
    /** Nhóm của dòng trong PDF và câu đầu nhóm ("Trạng thái: Hoạt động · 689 tài khoản"); ReportService gán. */
    @JsonIgnore
    private String groupKey;
    @JsonIgnore
    private String groupTitle;

    @JsonIgnore
    public String getStatusLabel() {
        return status == null ? "" : status.getLabel();
    }

    @JsonIgnore
    public String getOpenedAtText() {
        return ReportTexts.date(openedAt);
    }
}
