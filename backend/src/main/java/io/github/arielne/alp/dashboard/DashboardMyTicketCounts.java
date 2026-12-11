package io.github.arielne.alp.dashboard;

import lombok.Getter;
import lombok.Setter;

/**
 * Kết quả của Function app.dashboard_my_ticket_counts (CN-06, spec Tổng quan mục 4.2): số phiếu Bị từ chối và số
 * phiếu Chờ duyệt do người xem tạo.
 */
@Getter
@Setter
public class DashboardMyTicketCounts {

    private long rejectedCount;
    private long waitingCount;
}