package io.github.arielne.alp.dashboard;

import java.util.List;

/**
 * JSON của GET /api/dashboard/my-tickets, khối 1 và khối 4 của Tổng quan (CN-06, spec Tổng quan mục 5): phiếu do người
 * xem tạo. Số đếm là tổng; mỗi danh sách tối đa 5 dòng (E6).
 */
public record DashboardMyTickets(long rejectedCount, List<DashboardRejectedTicket> rejectedTickets, long waitingCount,
                                 List<DashboardWaitingTicket> waitingTickets,
                                 List<DashboardDoneTicket> recentDoneTickets) {
}