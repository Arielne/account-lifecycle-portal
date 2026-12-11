package io.github.arielne.alp.dashboard;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.arielne.alp.auth.ApiAccessDeniedHandler;
import io.github.arielne.alp.auth.ApiAuthenticationEntryPoint;
import io.github.arielne.alp.auth.KeycloakLogoutSuccessHandler;
import io.github.arielne.alp.auth.KeycloakRoleMapper;
import io.github.arielne.alp.auth.LoginSuccessHandler;
import io.github.arielne.alp.auth.SecurityConfig;
import io.github.arielne.alp.employee.EmployeeService;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Test nhanh cho API của màn Tổng quan (CN-06, spec Tổng quan mục 8, test 1 đến 3): phân quyền của 3 API (QT-07) và
 * JSON không có CCCD, điện thoại, email của khách (QT-06). DashboardService là mock; số liệu thật test ở DashboardIT.
 */
@WebMvcTest(DashboardController.class)
@Import({SecurityConfig.class, KeycloakRoleMapper.class, LoginSuccessHandler.class,
        KeycloakLogoutSuccessHandler.class, ApiAuthenticationEntryPoint.class, ApiAccessDeniedHandler.class})
class DashboardControllerTest {

    private static final List<String> API_PATHS = List.of("/api/dashboard/pending-review",
            "/api/dashboard/my-tickets", "/api/dashboard/account-status");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DashboardService dashboardService;

    // SecurityConfig (bộ lọc phiên bị thu hồi) và LoginSuccessHandler cần EmployeeService.
    @MockitoBean
    private EmployeeService employeeService;

    @Test
    @DisplayName("QT-07: chưa đăng nhập gọi cả 3 API của Tổng quan thì trả 401 dạng JSON")
    void allApisReturn401WhenNotLoggedIn() throws Exception {
        // Chuẩn bị: không đăng nhập

        for (String path : API_PATHS) {
            // Chạy
            ResultActions result = mockMvc.perform(get(path));

            // Kiểm tra kết quả
            result.andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status").value(401));
        }
    }

    @Test
    @DisplayName("QT-07: Admin gọi cả 3 API của Tổng quan đều bị 403 (Admin không xem phiếu, tài khoản)")
    void adminGets403OnAllApis() throws Exception {
        // Chuẩn bị: Admin đã đăng nhập

        for (String path : API_PATHS) {
            // Chạy
            ResultActions result = mockMvc.perform(get(path).with(loginAs("ADMIN")));

            // Kiểm tra kết quả
            result.andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("QT-07: Giao dịch viên không gọi được pending-review, Kiểm soát viên không gọi được my-tickets")
    void eachRoleOnlyGetsItsOwnBlocks() throws Exception {
        // Chuẩn bị
        stubServiceWithEmptyData();

        // Chạy
        ResultActions makerPending = mockMvc.perform(get("/api/dashboard/pending-review").with(loginAs("MAKER")));
        ResultActions checkerMine = mockMvc.perform(get("/api/dashboard/my-tickets").with(loginAs("CHECKER")));
        ResultActions makerAccounts = mockMvc.perform(get("/api/dashboard/account-status").with(loginAs("MAKER")));
        ResultActions checkerAccounts = mockMvc.perform(get("/api/dashboard/account-status").with(loginAs("CHECKER")));

        // Kiểm tra kết quả
        makerPending.andExpect(status().isForbidden());
        checkerMine.andExpect(status().isForbidden());
        makerAccounts.andExpect(status().isOk());
        checkerAccounts.andExpect(status().isOk());
    }

    @Test
    @DisplayName("QT-07: người giữ cả Giao dịch viên và Kiểm soát viên gọi được cả 3 API")
    void makerCheckerGetsAllApis() throws Exception {
        // Chuẩn bị
        stubServiceWithEmptyData();

        for (String path : API_PATHS) {
            // Chạy
            ResultActions result = mockMvc.perform(get(path).with(loginAs("MAKER", "CHECKER")));

            // Kiểm tra kết quả
            result.andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("QT-06: JSON của phiếu trên Tổng quan có họ tên khách nhưng không có CCCD, điện thoại, email")
    void ticketJsonHasNoPersonalData() throws Exception {
        // Chuẩn bị
        DashboardReviewTicket ticket = new DashboardReviewTicket();
        ticket.setId(7L);
        ticket.setCode("PYC-2026-0007");
        ticket.setCustomerName("Khách Giả Tổng Quan");
        when(dashboardService.pendingReview())
                .thenReturn(new DashboardPendingReview(1, 1, List.of(ticket), List.of()));

        // Chạy
        ResultActions result = mockMvc.perform(get("/api/dashboard/pending-review").with(loginAs("CHECKER")));

        // Kiểm tra kết quả
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.overdueTickets[0].customerName").value("Khách Giả Tổng Quan"))
                .andExpect(jsonPath("$.overdueTickets[0].cccd").doesNotExist())
                .andExpect(jsonPath("$.overdueTickets[0].phone").doesNotExist())
                .andExpect(jsonPath("$.overdueTickets[0].email").doesNotExist());
    }

    private void stubServiceWithEmptyData() {
        when(dashboardService.pendingReview()).thenReturn(new DashboardPendingReview(0, 0, List.of(), List.of()));
        when(dashboardService.myTickets())
                .thenReturn(new DashboardMyTickets(0, List.of(), 0, List.of(), List.of()));
        when(dashboardService.accountStatus()).thenReturn(new DashboardAccountStatus(0, List.of()));
    }

    private RequestPostProcessor loginAs(String... roles) {
        SimpleGrantedAuthority[] authorities = new SimpleGrantedAuthority[roles.length];
        for (int index = 0; index < roles.length; index++) {
            authorities[index] = new SimpleGrantedAuthority("ROLE_" + roles[index]);
        }
        return oidcLogin().authorities(authorities);
    }
}