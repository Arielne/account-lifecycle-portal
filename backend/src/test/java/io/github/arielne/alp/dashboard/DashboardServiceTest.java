package io.github.arielne.alp.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.arielne.alp.auth.CurrentEmployee;
import io.github.arielne.alp.auth.CurrentEmployeeService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Test nhanh cho DashboardService (CN-06, spec Tổng quan mục 8, test 4). DashboardMapper và CurrentEmployeeService là
 * mock; câu SQL và Function chạy thật ở DashboardIT.
 */
class DashboardServiceTest {

    private DashboardMapper dashboardMapper;
    private CurrentEmployeeService currentEmployeeService;
    private DashboardService dashboardService;

    @BeforeEach
    void setUp() {
        dashboardMapper = mock(DashboardMapper.class);
        currentEmployeeService = mock(CurrentEmployeeService.class);
        dashboardService = new DashboardService(dashboardMapper, currentEmployeeService);
    }

    @Test
    @DisplayName("Người xem chưa có chi nhánh thì phiếu chờ duyệt là 0, danh sách rỗng, không gọi database")
    void viewerWithoutBranchGetsEmptyPendingReview() {
        // Chuẩn bị
        when(currentEmployeeService.get()).thenReturn(new CurrentEmployee(3L, "kc-3", "Người Chưa Có Chi Nhánh",
                null, null));

        // Chạy
        DashboardPendingReview result = dashboardService.pendingReview();

        // Kiểm tra kết quả
        assertEquals(0, result.pendingCount());
        assertEquals(0, result.overdueCount());
        assertTrue(result.overdueTickets().isEmpty());
        assertTrue(result.otherTickets().isEmpty());
        verifyNoInteractions(dashboardMapper);
    }

    @Test
    @DisplayName("Tổng số tài khoản bằng tổng 5 số theo trạng thái")
    void accountTotalIsSumOfFiveCounts() {
        // Chuẩn bị
        when(dashboardMapper.countAccountsByStatus()).thenReturn(List.of(statusCount("PENDING_OPEN", 3),
                statusCount("ACTIVE", 2300), statusCount("BLOCKED", 12), statusCount("DORMANT", 31),
                statusCount("CLOSED", 0)));

        // Chạy
        DashboardAccountStatus result = dashboardService.accountStatus();

        // Kiểm tra kết quả
        assertEquals(2346, result.total());
        assertEquals(5, result.counts().size());
    }

    private DashboardAccountStatusCount statusCount(String status, long count) {
        DashboardAccountStatusCount statusCount = new DashboardAccountStatusCount();
        statusCount.setStatus(status);
        statusCount.setCount(count);
        return statusCount;
    }
}