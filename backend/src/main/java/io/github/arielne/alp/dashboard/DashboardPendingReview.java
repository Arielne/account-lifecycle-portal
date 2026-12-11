package io.github.arielne.alp.dashboard;

import java.util.List;

/**
 * JSON của GET /api/dashboard/pending-review, khối 2 của Tổng quan (CN-06, spec Tổng quan mục 5): số phiếu chờ người
 * xem duyệt, số phiếu quá 24 giờ, và 2 danh sách tách theo quá hay chưa quá 24 giờ, mỗi danh sách tối đa 5 dòng (E6).
 */
public record DashboardPendingReview(long pendingCount, long overdueCount, List<DashboardReviewTicket> overdueTickets,
                                     List<DashboardReviewTicket> otherTickets) {
}