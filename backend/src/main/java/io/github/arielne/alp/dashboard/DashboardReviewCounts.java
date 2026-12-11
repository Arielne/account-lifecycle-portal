package io.github.arielne.alp.dashboard;

import lombok.Getter;
import lombok.Setter;

/**
 * Kết quả của Function app.dashboard_review_counts (CN-06, spec Tổng quan mục 4.1): số phiếu đang chờ người xem duyệt
 * và số phiếu trong đó đã chờ quá 24 giờ.
 */
@Getter
@Setter
public class DashboardReviewCounts {

    private long pendingCount;
    private long overdueCount;
}