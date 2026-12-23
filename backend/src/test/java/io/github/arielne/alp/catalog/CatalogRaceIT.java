package io.github.arielne.alp.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import io.github.arielne.alp.OverlappingRequests;
import io.github.arielne.alp.PostgresTestcontainersConfiguration;
import io.github.arielne.alp.RedisTestcontainersConfiguration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Test chậm cho 2 Admin thêm danh mục trùng mã cùng lúc (spec admin mục 3, 5). Khóa SHARE của cả bảng cho đọc nhưng
 * không cho thêm dòng: cả 2 request đều qua được bước kiểm tra trùng của Service rồi mới cùng đứng đợi ở câu INSERT,
 * nên chỉ còn UNIQUE của Postgres chặn. Không có @Transactional vì phải commit thật thì người sau mới gặp dòng của
 * người trước; dữ liệu của test được xóa ở @AfterEach.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, RedisTestcontainersConfiguration.class})
class CatalogRaceIT {

    private static final String CODE = "ZZRACE";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void deleteTestData() {
        jdbcTemplate.update("DELETE FROM app.audit_log WHERE object_id = ?", CODE);
        jdbcTemplate.update("DELETE FROM app.account_type WHERE code = ?", CODE);
        jdbcTemplate.update("DELETE FROM app.branch WHERE code = ?", CODE);
    }

    @Test
    @DisplayName("Hai Admin thêm loại tài khoản trùng mã cùng lúc: một người xong, người kia nhận 409 nói rõ trùng mã,"
            + " chỉ có 1 loại và 1 dòng audit")
    void sameAccountTypeCodeIsCreatedOnce() throws Exception {
        // Chạy
        List<MvcResult> results = OverlappingRequests.run(jdbcTemplate, "LOCK TABLE app.account_type IN SHARE MODE",
                createAccountType("Loại của Admin một"), createAccountType("Loại của Admin hai"));

        // Kiểm tra kết quả
        OverlappingRequests.assertOneCreatedOneConflict(results, "Mã loại tài khoản đã tồn tại");
        assertEquals(1, count("SELECT count(*) FROM app.account_type WHERE code = ?"));
        assertEquals(1, count("SELECT count(*) FROM app.audit_log WHERE object_type = 'ACCOUNT_TYPE'"
                + " AND action = 'CREATE' AND object_id = ?"));
    }

    @Test
    @DisplayName("Hai Admin thêm chi nhánh trùng mã cùng lúc: một người xong, người kia nhận 409 nói rõ trùng mã,"
            + " chỉ có 1 chi nhánh và 1 dòng audit")
    void sameBranchCodeIsCreatedOnce() throws Exception {
        // Chạy
        List<MvcResult> results = OverlappingRequests.run(jdbcTemplate, "LOCK TABLE app.branch IN SHARE MODE",
                createBranch("Chi nhánh của Admin một"), createBranch("Chi nhánh của Admin hai"));

        // Kiểm tra kết quả
        OverlappingRequests.assertOneCreatedOneConflict(results, "Mã chi nhánh đã tồn tại");
        assertEquals(1, count("SELECT count(*) FROM app.branch WHERE code = ?"));
        assertEquals(1, count("SELECT count(*) FROM app.audit_log WHERE object_type = 'BRANCH'"
                + " AND action = 'CREATE' AND object_id = ?"));
    }

    private Callable<MvcResult> createAccountType(String name) {
        return createRequest("/api/account-types", """
                {"code": "%s", "name": "%s", "dormantAfterMonths": 12}
                """.formatted(CODE, name));
    }

    private Callable<MvcResult> createBranch(String name) {
        return createRequest("/api/branches", """
                {"code": "%s", "name": "%s", "address": "12 Đường Giả", "phone": "02800000000"}
                """.formatted(CODE, name));
    }

    /** Mỗi request là một Admin khác nhau. */
    private Callable<MvcResult> createRequest(String path, String json) {
        String adminKeycloakId = UUID.randomUUID().toString();
        return () -> mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json).with(csrf())
                .with(oidcLogin().idToken(token -> token.subject(adminKeycloakId))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))).andReturn();
    }

    private int count(String sql) {
        return jdbcTemplate.queryForObject(sql, Integer.class, CODE);
    }
}