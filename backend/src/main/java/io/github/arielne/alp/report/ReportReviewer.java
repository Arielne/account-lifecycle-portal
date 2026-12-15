package io.github.arielne.alp.report;

import lombok.Getter;
import lombok.Setter;

/** Người đã từng duyệt phiếu (Đã duyệt, Hoàn tất), cho ô lọc Người duyệt (spec báo cáo mục 4). */
@Getter
@Setter
public class ReportReviewer {

    private Long id;
    private String fullName;
    /** Rỗng khi nhân viên không còn được gán chi nhánh. */
    private String branchName;
}
