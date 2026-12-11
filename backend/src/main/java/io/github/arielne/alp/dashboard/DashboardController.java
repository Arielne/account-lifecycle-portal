package io.github.arielne.alp.dashboard;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API của màn Tổng quan (CN-06, spec Tổng quan mục 5): 3 API GET chỉ đọc, không nhận tham số, mỗi khối một API (E9).
 * Quyền của từng API kiểm ở SecurityConfig (QT-07): pending-review chỉ CHECKER, my-tickets chỉ MAKER, account-status
 * cho MAKER và CHECKER; Admin nhận 403 ở cả 3.
 */
@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;

    /** Khối 2: phiếu chờ người xem duyệt. */
    @GetMapping("/pending-review")
    public DashboardPendingReview pendingReview() {
        return dashboardService.pendingReview();
    }

    /** Khối 1 và 4: phiếu do người xem tạo. */
    @GetMapping("/my-tickets")
    public DashboardMyTickets myTickets() {
        return dashboardService.myTickets();
    }

    /** Khối 6: số tài khoản theo 5 trạng thái. */
    @GetMapping("/account-status")
    public DashboardAccountStatus accountStatus() {
        return dashboardService.accountStatus();
    }
}