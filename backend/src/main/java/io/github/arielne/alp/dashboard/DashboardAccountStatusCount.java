package io.github.arielne.alp.dashboard;

import lombok.Getter;
import lombok.Setter;

/**
 * Một dòng của Function app.dashboard_account_status_counts (CN-06, spec Tổng quan mục 4.3): một trạng thái tài khoản
 * và số tài khoản ở trạng thái đó, đếm mọi chi nhánh (E2). Dùng làm cả kết quả MyBatis lẫn JSON trả về.
 */
@Getter
@Setter
public class DashboardAccountStatusCount {

    private String status;
    private long count;
}