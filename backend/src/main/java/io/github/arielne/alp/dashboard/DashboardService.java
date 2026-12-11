package io.github.arielne.alp.dashboard;

import io.github.arielne.alp.auth.CurrentEmployee;
import io.github.arielne.alp.auth.CurrentEmployeeService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Số liệu và danh sách của màn Tổng quan (CN-06, spec Tổng quan mục 5). Chỉ đọc, không ghi bảng nào, nên không có
 * audit. Người xem và chi nhánh lấy từ hồ sơ trong session, không nhận gì từ request (QT-04).
 * Mỗi hàm chạy trong 1 transaction chỉ đọc: trong một transaction, now() của Postgres là lúc transaction bắt đầu, nên
 * câu đếm và các câu danh sách dùng chung một mốc giờ khi so "quá 24 giờ".
 */
@Service
@RequiredArgsConstructor
public class DashboardService {

    /** Mỗi danh sách trên Tổng quan tối đa 5 dòng (E6); số ở tiêu đề vẫn là tổng. */
    static final int LIST_LIMIT = 5;

    private final DashboardMapper dashboardMapper;
    private final CurrentEmployeeService currentEmployeeService;

    /**
     * Khối 2: phiếu chờ người xem duyệt. Người xem chưa có chi nhánh (bình thường không xảy ra) thì trả 0 và danh sách
     * rỗng, không gọi database, như badge menu Chờ duyệt.
     */
    @Transactional(readOnly = true)
    public DashboardPendingReview pendingReview() {
        CurrentEmployee viewer = currentEmployeeService.get();
        if (viewer.branchId() == null) {
            return new DashboardPendingReview(0, 0, List.of(), List.of());
        }
        DashboardReviewCounts counts = dashboardMapper.countReview(viewer.branchId(), viewer.id());
        List<DashboardReviewTicket> overdueTickets =
                dashboardMapper.findReviewTickets(viewer.branchId(), viewer.id(), true, LIST_LIMIT);
        List<DashboardReviewTicket> otherTickets =
                dashboardMapper.findReviewTickets(viewer.branchId(), viewer.id(), false, LIST_LIMIT);
        return new DashboardPendingReview(counts.getPendingCount(), counts.getOverdueCount(), overdueTickets,
                otherTickets);
    }

    /** Khối 1 và 4: phiếu do người xem tạo, gồm phiếu Bị từ chối, Chờ duyệt và xong gần đây. */
    @Transactional(readOnly = true)
    public DashboardMyTickets myTickets() {
        CurrentEmployee viewer = currentEmployeeService.get();
        DashboardMyTicketCounts counts = dashboardMapper.countMyTickets(viewer.id());
        List<DashboardRejectedTicket> rejectedTickets = dashboardMapper.findRejectedTickets(viewer.id(), LIST_LIMIT);
        List<DashboardWaitingTicket> waitingTickets = dashboardMapper.findWaitingTickets(viewer.id(), LIST_LIMIT);
        List<DashboardDoneTicket> recentDoneTickets = dashboardMapper.findRecentDoneTickets(viewer.id(), LIST_LIMIT);
        return new DashboardMyTickets(counts.getRejectedCount(), rejectedTickets, counts.getWaitingCount(),
                waitingTickets, recentDoneTickets);
    }

    /** Khối 6: số tài khoản theo 5 trạng thái của mọi chi nhánh (E2); tổng do Service cộng. */
    @Transactional(readOnly = true)
    public DashboardAccountStatus accountStatus() {
        List<DashboardAccountStatusCount> counts = dashboardMapper.countAccountsByStatus();
        long total = 0;
        for (DashboardAccountStatusCount count : counts) {
            total += count.getCount();
        }
        return new DashboardAccountStatus(total, counts);
    }
}