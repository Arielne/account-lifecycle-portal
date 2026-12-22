package io.github.arielne.alp.importbatch;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * Test nhanh cho API import theo lô (spec import mục 14, test 1, 2): phân quyền theo role (QT-07), file quá 5 MB,
 * 409 khi gửi lô có dòng vừa thành lỗi, header khi tải file. ImportBatchService là mock; luật "người tải lên", "lô đã
 * gửi" test ở ImportBatchIT.
 */
@WebMvcTest(ImportBatchController.class)
@Import({SecurityConfig.class, KeycloakRoleMapper.class, LoginSuccessHandler.class,
        KeycloakLogoutSuccessHandler.class, ApiAuthenticationEntryPoint.class, ApiAccessDeniedHandler.class})
class ImportBatchControllerTest {

    private static final byte[] XLSX_CONTENT = {0x50, 0x4B, 0x03, 0x04, 0x14};
    private static final String SUBMIT_REQUEST = "{\"requestingUnit\": \"Công ty May Việt Tiến\"}";
    private static final String RESUBMIT_REQUEST = "{\"excludedRowIds\": [31, 32]}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ImportBatchService importBatchService;

    // SecurityConfig (bộ lọc phiên bị thu hồi) và LoginSuccessHandler cần EmployeeService.
    @MockitoBean
    private EmployeeService employeeService;

    @Test
    @DisplayName("Test 1: chưa đăng nhập thì 401 dạng JSON")
    void returns401WhenNotLoggedIn() throws Exception {
        // Chuẩn bị: không đăng nhập

        // Chạy, kiểm tra kết quả
        mockMvc.perform(get("/api/imports/5")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(upload().with(csrf())).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Test 1, QT-07: Admin gọi mọi API import đều 403")
    void adminGets403Everywhere() throws Exception {
        // Chuẩn bị, chạy, kiểm tra kết quả
        mockMvc.perform(upload().with(csrf()).with(as("ADMIN"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/imports/template").with(as("ADMIN"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/imports/5").with(as("ADMIN"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/imports/5/rows").with(as("ADMIN"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/imports/5/file").with(as("ADMIN"))).andExpect(status().isForbidden());
        verify(importBatchService, never()).upload(any());
        verify(importBatchService, never()).find(anyLong());
    }

    @Test
    @DisplayName("Test 1, QT-07: kiểm soát viên không tải lên, gửi, gửi lại, tải file mẫu, file lỗi (403)")
    void checkerCannotUploadOrSubmit() throws Exception {
        // Chuẩn bị, chạy, kiểm tra kết quả
        mockMvc.perform(upload().with(csrf()).with(as("CHECKER"))).andExpect(status().isForbidden());
        mockMvc.perform(submit().with(as("CHECKER"))).andExpect(status().isForbidden());
        mockMvc.perform(resubmit().with(as("CHECKER"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/imports/template").with(as("CHECKER"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/imports/5/error-file").with(as("CHECKER"))).andExpect(status().isForbidden());
        verify(importBatchService, never()).upload(any());
        verify(importBatchService, never()).submit(anyLong(), any());
        verify(importBatchService, never()).resubmit(anyLong(), any());
    }

    @Test
    @DisplayName("Test 1: kiểm soát viên xem lô, các dòng, tải file gốc của lô đã gửi được (200)")
    void checkerCanViewSubmittedBatch() throws Exception {
        // Chuẩn bị
        when(importBatchService.findRows(any(), any())).thenReturn(new ImportRowPage(List.of(), 0, Map.of()));
        when(importBatchService.originalFile(5L)).thenReturn(new ImportFileContent("danh sách.xlsx", XLSX_CONTENT));

        // Chạy, kiểm tra kết quả
        mockMvc.perform(get("/api/imports/5").with(as("CHECKER"))).andExpect(status().isOk());
        mockMvc.perform(get("/api/imports/5/rows").param("result", "TICKET").param("q", "1234")
                .with(as("CHECKER"))).andExpect(status().isOk());
        mockMvc.perform(get("/api/imports/5/file").with(as("CHECKER"))).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", ImportBatchService.XLSX_CONTENT_TYPE))
                .andExpect(header().string("Content-Disposition", containsString("attachment;")))
                .andExpect(header().string("Content-Disposition",
                        containsString("filename*=UTF-8''danh%20s%C3%A1ch.xlsx")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    @DisplayName("Giao dịch viên tải lên thì 201 kèm mã lô")
    void makerUploads() throws Exception {
        // Chuẩn bị
        when(importBatchService.upload(any())).thenReturn(new ImportUploaded(5L));

        // Chạy, kiểm tra kết quả
        mockMvc.perform(upload().with(csrf()).with(as("MAKER"))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(5));
    }

    @Test
    @DisplayName("Test 2: file quá 5 MB thì 400 kèm câu nói rõ giới hạn (giới hạn multipart có sẵn)")
    void fileOverSizeLimitReturns400() throws Exception {
        // Chuẩn bị: MockMvc không đi qua bước Spring đo cỡ file, nên giả lập đúng lỗi Spring ném khi file quá 5 MB
        when(importBatchService.upload(any())).thenThrow(new MaxUploadSizeExceededException(5L * 1024 * 1024));

        // Chạy, kiểm tra kết quả
        mockMvc.perform(upload().with(csrf()).with(as("MAKER"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Mỗi file tối đa 5 MB, tổng một lần gửi tối đa 26 MB"));
    }

    @Test
    @DisplayName("I2: gửi lô mà có dòng vừa thành lỗi thì 409 kèm số dòng; gửi được thì 200 kèm mã phiếu")
    void submitReturns409WithBrokenRowCount() throws Exception {
        // Chuẩn bị
        when(importBatchService.submit(5L, "Công ty May Việt Tiến")).thenReturn(ImportSubmitResult.broken(2));
        when(importBatchService.submit(6L, "Công ty May Việt Tiến")).thenReturn(
                ImportSubmitResult.submitted(new ImportSubmitted(40L, "PYC-2026-0040", 186)));

        // Chạy, kiểm tra kết quả
        mockMvc.perform(submit().with(as("MAKER"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Có 2 dòng vừa thành lỗi, xem lại rồi bấm Gửi"));
        mockMvc.perform(post("/api/imports/6/submit").contentType(MediaType.APPLICATION_JSON).content(SUBMIT_REQUEST)
                        .with(csrf()).with(as("MAKER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketCode").value("PYC-2026-0040"))
                .andExpect(jsonPath("$.rowCount").value(186));
    }

    @Test
    @DisplayName("Đơn vị đề nghị quá 150 ký tự thì 400, Service không được gọi")
    void requestingUnitTooLongReturns400() throws Exception {
        // Chuẩn bị
        String request = "{\"requestingUnit\": \"" + "a".repeat(151) + "\"}";

        // Chạy, kiểm tra kết quả
        mockMvc.perform(post("/api/imports/5/submit").contentType(MediaType.APPLICATION_JSON).content(request)
                        .with(csrf()).with(as("MAKER")))
                .andExpect(status().isBadRequest());
        verify(importBatchService, never()).submit(anyLong(), any());
    }

    @Test
    @DisplayName("Gửi lại: 204 và Service nhận đúng các dòng bỏ; lỗi nghiệp vụ trả đúng mã")
    void resubmitPassesExcludedRows() throws Exception {
        // Chuẩn bị, chạy, kiểm tra kết quả
        mockMvc.perform(resubmit().with(as("MAKER"))).andExpect(status().isNoContent());
        verify(importBatchService).resubmit(5L, List.of(31L, 32L));

        doThrow(new BusinessException(HttpStatus.CONFLICT, "Không còn dòng nào trong phiếu, hãy hủy phiếu"))
                .when(importBatchService).resubmit(6L, List.of());
        mockMvc.perform(post("/api/imports/6/resubmit").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(csrf()).with(as("MAKER")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Không còn dòng nào trong phiếu, hãy hủy phiếu"));
    }

    private MockMultipartHttpServletRequestBuilder upload() {
        MockMultipartFile file = new MockMultipartFile("file", "danh-sach.xlsx",
                ImportBatchService.XLSX_CONTENT_TYPE, XLSX_CONTENT);
        return multipart("/api/imports").file(file);
    }

    private MockHttpServletRequestBuilder submit() {
        return post("/api/imports/5/submit").contentType(MediaType.APPLICATION_JSON).content(SUBMIT_REQUEST)
                .with(csrf());
    }

    private MockHttpServletRequestBuilder resubmit() {
        return post("/api/imports/5/resubmit").contentType(MediaType.APPLICATION_JSON).content(RESUBMIT_REQUEST)
                .with(csrf());
    }

    private RequestPostProcessor as(String role) {
        return oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
