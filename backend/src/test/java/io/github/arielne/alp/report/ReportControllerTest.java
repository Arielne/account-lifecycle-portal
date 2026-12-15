package io.github.arielne.alp.report;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.arielne.alp.auth.ApiAccessDeniedHandler;
import io.github.arielne.alp.auth.ApiAuthenticationEntryPoint;
import io.github.arielne.alp.auth.KeycloakLogoutSuccessHandler;
import io.github.arielne.alp.auth.KeycloakRoleMapper;
import io.github.arielne.alp.auth.LoginSuccessHandler;
import io.github.arielne.alp.auth.SecurityConfig;
import io.github.arielne.alp.common.BusinessException;
import io.github.arielne.alp.employee.EmployeeService;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Test nhanh cho API Xuất báo cáo (spec báo cáo mục 11, test 1, 2): phân quyền theo role (QT-07), Bean Validation của
 * bộ lọc, format lạ, header khi tải file. ReportService là mock; câu SQL, file thật test ở ReportIT.
 */
@WebMvcTest(ReportController.class)
@Import({SecurityConfig.class, KeycloakRoleMapper.class, LoginSuccessHandler.class,
        KeycloakLogoutSuccessHandler.class, ApiAuthenticationEntryPoint.class, ApiAccessDeniedHandler.class})
class ReportControllerTest {

    private static final String XLSX_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String APPROVED_FILTER = "{\"reviewedFrom\": \"2026-10-01\", \"reviewedTo\": \"2026-10-19\"}";
    private static final List<String> REPORT_PATHS = List.of(
            "/api/reports/accounts", "/api/reports/dormant-accounts", "/api/reports/approved-tickets");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReportService reportService;

    // SecurityConfig (bộ lọc phiên bị thu hồi) và LoginSuccessHandler cần EmployeeService.
    @MockitoBean
    private EmployeeService employeeService;

    @Test
    @DisplayName("Test 1: chưa đăng nhập thì 401 dạng JSON")
    void returns401WhenNotLoggedIn() throws Exception {
        // Chuẩn bị: không đăng nhập

        // Chạy, kiểm tra kết quả
        mockMvc.perform(get("/api/reports/reviewers")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(preview("/api/reports/accounts", "{}")).andExpect(status().isUnauthorized());
        verifyNoInteractions(reportService);
    }

    @Test
    @DisplayName("Test 1, QT-07: Admin và người chưa có role gọi mọi API báo cáo đều 403")
    void adminAndUserWithoutRoleGet403() throws Exception {
        // Chuẩn bị: Admin; người đăng nhập chưa được gán role nào
        List<RequestPostProcessor> users = List.of(as("ADMIN"), oidcLogin());

        // Chạy, kiểm tra kết quả
        for (RequestPostProcessor user : users) {
            mockMvc.perform(get("/api/reports/reviewers").with(user)).andExpect(status().isForbidden());
            for (String path : REPORT_PATHS) {
                String body = path.endsWith("approved-tickets") ? APPROVED_FILTER : "{}";
                mockMvc.perform(preview(path, body).with(user)).andExpect(status().isForbidden());
                mockMvc.perform(export(path, body, "XLSX").with(user)).andExpect(status().isForbidden());
            }
        }
        verifyNoInteractions(reportService);
    }

    @Test
    @DisplayName("Test 1: giao dịch viên, kiểm soát viên gọi được cả 7 API (200)")
    void makerAndCheckerCanUseEveryApi() throws Exception {
        // Chuẩn bị
        ReportFile file = new ReportFile("bao-cao.xlsx", XLSX_TYPE, new byte[] {1});
        when(reportService.findReviewers()).thenReturn(List.of());
        when(reportService.previewAccounts(any())).thenReturn(new ReportPreview<>(List.of(), 0));
        when(reportService.previewDormantAccounts(any())).thenReturn(new ReportPreview<>(List.of(), 0));
        when(reportService.previewApprovedTickets(any())).thenReturn(new ReportPreview<>(List.of(), 0));
        when(reportService.exportAccounts(any(), any())).thenReturn(file);
        when(reportService.exportDormantAccounts(any(), any())).thenReturn(file);
        when(reportService.exportApprovedTickets(any(), any())).thenReturn(file);

        // Chạy, kiểm tra kết quả
        for (String role : List.of("MAKER", "CHECKER")) {
            mockMvc.perform(get("/api/reports/reviewers").with(as(role))).andExpect(status().isOk());
            for (String path : REPORT_PATHS) {
                String body = path.endsWith("approved-tickets") ? APPROVED_FILTER : "{}";
                mockMvc.perform(preview(path, body).with(as(role))).andExpect(status().isOk())
                        .andExpect(jsonPath("$.total").value(0));
                mockMvc.perform(export(path, body, "XLSX").with(as(role))).andExpect(status().isOk());
            }
        }
    }

    @Test
    @DisplayName("Test 1, mục 6: file tải về có tên UTF-8, kiểu nội dung đúng, nosniff, no-store")
    void exportSendsFileHeaders() throws Exception {
        // Chuẩn bị
        when(reportService.exportAccounts(any(), eq(ReportFormat.PDF))).thenReturn(
                new ReportFile("tai-khoan_TanPhu_19102026.pdf", "application/pdf", new byte[] {0x25, 0x50}));

        // Chạy, kiểm tra kết quả
        mockMvc.perform(export("/api/reports/accounts", "{\"statuses\": [\"ACTIVE\"]}", "PDF").with(as("MAKER")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", containsString("attachment;")))
                .andExpect(header().string("Content-Disposition",
                        containsString("filename*=UTF-8''tai-khoan_TanPhu_19102026.pdf")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    @DisplayName("Test 2: ngày bắt đầu sau ngày kết thúc thì 400 kèm câu báo, không đọc dữ liệu")
    void rangeStartAfterEndReturns400() throws Exception {
        // Chuẩn bị
        String accounts = "{\"openedFrom\": \"2026-10-19\", \"openedTo\": \"2026-10-01\"}";
        String dormant = "{\"dormantFrom\": \"2026-10-19\", \"dormantTo\": \"2026-10-01\"}";
        String approved = "{\"reviewedFrom\": \"2026-10-19\", \"reviewedTo\": \"2026-10-01\"}";

        // Chạy, kiểm tra kết quả
        mockMvc.perform(preview("/api/reports/accounts", accounts).with(as("MAKER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("openedRangeValid"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Ngày bắt đầu không được sau ngày kết thúc"));
        mockMvc.perform(export("/api/reports/dormant-accounts", dormant, "XLSX").with(as("MAKER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("dormantRangeValid"));
        mockMvc.perform(preview("/api/reports/approved-tickets", approved).with(as("CHECKER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("reviewedRangeValid"));
        verifyNoInteractions(reportService);
    }

    @Test
    @DisplayName("Test 2: Phiếu đã duyệt thiếu khoảng ngày duyệt thì 400 ở cả 2 ô")
    void approvedTicketsNeedReviewedRange() throws Exception {
        // Chuẩn bị, chạy, kiểm tra kết quả
        mockMvc.perform(preview("/api/reports/approved-tickets", "{}").with(as("CHECKER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors", hasSize(2)));
        verify(reportService, never()).previewApprovedTickets(any());
    }

    @Test
    @DisplayName("Test 2: format lạ hoặc thiếu, trạng thái lạ, loại phiếu lạ thì 400")
    void unknownValuesReturn400() throws Exception {
        // Chuẩn bị, chạy, kiểm tra kết quả
        mockMvc.perform(export("/api/reports/accounts", "{}", "DOCX").with(as("MAKER")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/reports/accounts/export").contentType(MediaType.APPLICATION_JSON).content("{}")
                .with(csrf()).with(as("MAKER"))).andExpect(status().isBadRequest());
        mockMvc.perform(preview("/api/reports/accounts", "{\"statuses\": [\"FROZEN\"]}").with(as("MAKER")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(preview("/api/reports/accounts", "{\"groupBy\": \"TYPE\"}").with(as("MAKER")))
                .andExpect(status().isBadRequest());
        String unknownType = "{\"reviewedFrom\": \"2026-10-01\", \"reviewedTo\": \"2026-10-19\", \"type\": \"X\"}";
        mockMvc.perform(preview("/api/reports/approved-tickets", unknownType).with(as("CHECKER")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(reportService);
    }

    @Test
    @DisplayName("Test 3: quá giới hạn dòng thì 400 kèm câu của ReportService")
    void overLimitMessageReachesClient() throws Exception {
        // Chuẩn bị
        String message = "Báo cáo có 2.345 dòng. PDF tối đa 2.000 dòng, hãy chọn Excel hoặc thu hẹp bộ lọc";
        when(reportService.exportAccounts(any(), eq(ReportFormat.PDF)))
                .thenThrow(new BusinessException(HttpStatus.BAD_REQUEST, message));

        // Chạy, kiểm tra kết quả
        mockMvc.perform(export("/api/reports/accounts", "{}", "PDF").with(as("MAKER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(message));
    }

    private MockHttpServletRequestBuilder preview(String path, String body) {
        return post(path + "/preview").contentType(MediaType.APPLICATION_JSON).content(body).with(csrf());
    }

    private MockHttpServletRequestBuilder export(String path, String body, String format) {
        return post(path + "/export").param("format", format).contentType(MediaType.APPLICATION_JSON).content(body)
                .with(csrf());
    }

    private RequestPostProcessor as(String role) {
        return oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
