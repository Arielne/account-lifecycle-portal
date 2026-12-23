package io.github.arielne.alp.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.lowagie.text.pdf.PdfDictionary;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfObject;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import io.github.arielne.alp.PostgresTestcontainersConfiguration;
import io.github.arielne.alp.RedisTestcontainersConfiguration;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Test chậm cho Xuất báo cáo (spec báo cáo mục 11, test 7 đến 13): câu SQL chạy thật trên Postgres của Testcontainers
 * (có dữ liệu mẫu), gọi API qua MockMvc, đọc lại file Excel bằng POI và file PDF bằng OpenPDF. Mỗi test tự thêm chi
 * nhánh, loại tài khoản, nhân viên, khách, tài khoản, phiếu bằng JdbcTemplate (dữ liệu giả: CCCD 0998..., số tài khoản
 * 10293..., 10294..., QT-12) và lọc theo chi nhánh hoặc người duyệt của riêng test, nên không lẫn với dữ liệu mẫu.
 * Chạy trong 1 transaction được hoàn lại sau test, trừ test xuất ngoài transaction (tự xóa dữ liệu ở @AfterEach). Cùng
 * cấu hình container với DashboardIT nên Spring dùng lại context.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, RedisTestcontainersConfiguration.class})
@Transactional
class ReportIT {

    private static final AtomicInteger SEQUENCE = new AtomicInteger(30000);
    private static final ZoneOffset VIETNAM = ZoneOffset.ofHours(7);
    private static final String AUDIT_COUNT = "SELECT count(*) FROM app.audit_log WHERE object_type = 'REPORT'";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ReportTemplates reportTemplates;

    private long branchId;
    private long accountTypeId;
    private String makerKeycloakId;
    private long makerId;
    private String checkerKeycloakId;
    private long checkerId;

    @BeforeEach
    void setUp() {
        branchId = createBranch();
        accountTypeId = createAccountType("Thanh toán báo cáo");
        makerKeycloakId = UUID.randomUUID().toString();
        makerId = createEmployee(makerKeycloakId, "Giao Dịch Viên Báo Cáo", branchId);
        checkerKeycloakId = UUID.randomUUID().toString();
        checkerId = createEmployee(checkerKeycloakId, "Kiểm Soát Viên Báo Cáo " + SEQUENCE.incrementAndGet(), branchId);
    }

    /**
     * Test chạy ngoài transaction của test đã commit thật dữ liệu của @BeforeEach và dòng audit: xóa theo thứ tự khóa
     * ngoại. Test chạy trong transaction thì Spring tự hoàn lại nên bỏ qua.
     */
    @AfterEach
    void deleteCommittedData() {
        if (TestTransaction.isActive()) {
            return;
        }
        jdbcTemplate.update("DELETE FROM app.audit_log WHERE employee_id IN (?, ?)", makerId, checkerId);
        jdbcTemplate.update("DELETE FROM app.employee WHERE id IN (?, ?)", makerId, checkerId);
        jdbcTemplate.update("DELETE FROM app.account_type WHERE id = ?", accountTypeId);
        jdbcTemplate.update("DELETE FROM app.branch WHERE id = ?", branchId);
    }

    @Test
    @DisplayName("Test 7, 10: lọc chi nhánh, nhiều trạng thái, khoảng ngày mở; nhóm theo trạng thái xếp theo vòng đời;"
            + " xem trước 5 dòng kèm tổng")
    void accountsFollowFiltersAndLifecycleOrder() throws Exception {
        // Chuẩn bị: 6 tài khoản ở chi nhánh của test, 1 tài khoản ở chi nhánh khác
        long customerId = createCustomer("Khách Báo Cáo");
        createAccount(customerId, branchId, "CLOSED", LocalDate.of(2026, 9, 1));
        String dormant = createAccount(customerId, branchId, "DORMANT", LocalDate.of(2026, 10, 2));
        String blocked = createAccount(customerId, branchId, "BLOCKED", LocalDate.of(2026, 10, 10));
        String activeFirst = createAccount(customerId, branchId, "ACTIVE", LocalDate.of(2026, 10, 5));
        String activeSecond = createAccount(customerId, branchId, "ACTIVE", LocalDate.of(2026, 10, 3));
        String pending = createAccount(customerId, branchId, "PENDING_OPEN", null);
        createAccount(customerId, createBranch(), "ACTIVE", LocalDate.of(2026, 10, 4));

        // Chạy
        MvcResult all = preview("accounts", "{\"branchId\": " + branchId + "}");
        MvcResult filtered = preview("accounts", "{\"branchId\": " + branchId + ", \"statuses\": [\"BLOCKED\","
                + " \"ACTIVE\"], \"openedFrom\": \"2026-10-01\", \"openedTo\": \"2026-10-31\"}");
        MvcResult pendingWithDate = preview("accounts", "{\"branchId\": " + branchId + ", \"statuses\":"
                + " [\"PENDING_OPEN\"], \"openedFrom\": \"2026-01-01\"}");

        // Kiểm tra kết quả
        assertEquals(6, totalOf(all));
        assertEquals(List.of(pending, activeFirst, activeSecond, blocked, dormant), accountNumbers(all));
        assertFalse(all.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("cccd"));
        assertEquals(3, totalOf(filtered));
        assertEquals(List.of(activeFirst, activeSecond, blocked), accountNumbers(filtered));
        assertEquals("ACTIVE", JsonPath.read(body(filtered), "$.rows[0].status"));
        assertEquals("2026-10-05", JsonPath.read(body(filtered), "$.rows[0].openedAt"));
        assertEquals(0, totalOf(pendingWithDate));
    }

    @Test
    @DisplayName("Test 7: nhóm theo chi nhánh xếp theo tên chi nhánh rồi số tài khoản")
    void accountsGroupedByBranchSortByBranchName() throws Exception {
        // Chuẩn bị: ngày mở 2099 để chỉ có tài khoản của test
        long branchB = createBranch("Chi nhánh báo cáo B " + SEQUENCE.incrementAndGet());
        long branchA = createBranch("Chi nhánh báo cáo A " + SEQUENCE.incrementAndGet());
        long customerId = createCustomer("Khách Báo Cáo");
        String inB = createAccount(customerId, branchB, "ACTIVE", LocalDate.of(2099, 1, 1));
        String inA = createAccount(customerId, branchA, "BLOCKED", LocalDate.of(2099, 1, 1));

        // Chạy
        MvcResult result = preview("accounts", "{\"openedFrom\": \"2099-01-01\", \"openedTo\": \"2099-01-01\","
                + " \"groupBy\": \"BRANCH\"}");

        // Kiểm tra kết quả
        assertEquals(List.of(inA, inB), accountNumbers(result));
    }

    @Test
    @DisplayName("Test 8: Ngủ đông từ là dòng lịch sử mới nhất theo giờ Việt Nam; không có lịch sử thì trống và"
            + " không ra khi lọc khoảng ngày; tài khoản đã kích hoạt lại không ra")
    void dormantSinceUsesLatestHistory() throws Exception {
        // Chuẩn bị
        long customerId = createCustomer("Khách Ngủ Đông");
        long otherTypeId = createAccountType("Tiết kiệm báo cáo");
        String noHistory = createAccount(customerId, branchId, "DORMANT", LocalDate.of(2020, 1, 1));
        String startOfRange = createAccount(customerId, otherTypeId, branchId, "DORMANT", LocalDate.of(2020, 1, 1));
        addHistory(startOfRange, "DORMANT", OffsetDateTime.of(2026, 10, 1, 0, 0, 0, 0, VIETNAM));
        String latestRow = createAccount(customerId, branchId, "DORMANT", LocalDate.of(2020, 1, 1));
        addHistory(latestRow, "DORMANT", OffsetDateTime.of(2026, 3, 1, 9, 0, 0, 0, VIETNAM));
        addHistory(latestRow, "ACTIVE", OffsetDateTime.of(2026, 4, 1, 9, 0, 0, 0, VIETNAM));
        addHistory(latestRow, "DORMANT", OffsetDateTime.of(2026, 10, 19, 23, 30, 0, 0, VIETNAM));
        String afterRange = createAccount(customerId, branchId, "DORMANT", LocalDate.of(2020, 1, 1));
        addHistory(afterRange, "DORMANT", OffsetDateTime.of(2026, 10, 20, 0, 0, 0, 0, VIETNAM));
        String reactivated = createAccount(customerId, branchId, "ACTIVE", LocalDate.of(2020, 1, 1));
        addHistory(reactivated, "DORMANT", OffsetDateTime.of(2026, 10, 5, 9, 0, 0, 0, VIETNAM));

        // Chạy
        MvcResult all = preview("dormant-accounts", "{\"branchId\": " + branchId + "}");
        MvcResult inRange = preview("dormant-accounts", "{\"branchId\": " + branchId + ", \"dormantFrom\":"
                + " \"2026-10-01\", \"dormantTo\": \"2026-10-19\"}");
        MvcResult byType = preview("dormant-accounts", "{\"branchId\": " + branchId + ", \"accountTypeId\": "
                + otherTypeId + "}");

        // Kiểm tra kết quả
        assertEquals(4, totalOf(all));
        assertEquals(List.of(noHistory, startOfRange, latestRow, afterRange), accountNumbers(all));
        assertNull(JsonPath.read(body(all), "$.rows[0].dormantSince"));
        assertEquals("2026-10-01", JsonPath.read(body(all), "$.rows[1].dormantSince"));
        assertEquals("2026-10-19", JsonPath.read(body(all), "$.rows[2].dormantSince"));
        assertEquals("2026-10-20", JsonPath.read(body(all), "$.rows[3].dormantSince"));
        assertEquals(List.of(startOfRange, latestRow), accountNumbers(inRange));
        assertEquals(List.of(startOfRange), accountNumbers(byType));
    }

    @Test
    @DisplayName("Test 9: chỉ phiếu Đã duyệt, Hoàn tất; khoảng ngày theo giờ Việt Nam ở 2 đầu; lọc người duyệt,"
            + " loại phiếu (cả phiếu lô); danh sách người duyệt")
    void approvedTicketsFollowStatusAndVietnamRange() throws Exception {
        // Chuẩn bị
        long otherCheckerId = createEmployee(UUID.randomUUID().toString(), "Kiểm Soát Viên Khác " + SEQUENCE
                .incrementAndGet(), branchId);
        String firstMinute = createTicket("PHONG_TOA", "APPROVED", "ACTIVE", checkerId,
                OffsetDateTime.of(2026, 10, 1, 0, 0, 0, 0, VIETNAM));
        String lastMinute = createTicket("DONG_TAI_KHOAN", "COMPLETED", "ACTIVE", checkerId,
                OffsetDateTime.of(2026, 10, 19, 23, 59, 59, 0, VIETNAM));
        String reactivate = createTicket("GO_PHONG_TOA", "COMPLETED", "DORMANT", checkerId,
                OffsetDateTime.of(2026, 10, 10, 9, 0, 0, 0, VIETNAM));
        String batch = createBatchTicket(OffsetDateTime.of(2026, 10, 12, 9, 0, 0, 0, VIETNAM));
        createTicket("PHONG_TOA", "REJECTED", "ACTIVE", checkerId, OffsetDateTime.of(2026, 10, 9, 9, 0, 0, 0, VIETNAM));
        createTicket("PHONG_TOA", "APPROVED", "ACTIVE", checkerId,
                OffsetDateTime.of(2026, 9, 30, 23, 59, 59, 0, VIETNAM));
        createTicket("PHONG_TOA", "APPROVED", "ACTIVE", checkerId,
                OffsetDateTime.of(2026, 10, 20, 0, 0, 0, 0, VIETNAM));
        createTicket("PHONG_TOA", "PENDING_APPROVAL", "ACTIVE", null, null);
        createTicket("PHONG_TOA", "CANCELLED", "ACTIVE", null, null);
        String otherReviewer = createTicket("PHONG_TOA", "APPROVED", "ACTIVE", otherCheckerId,
                OffsetDateTime.of(2026, 10, 11, 9, 0, 0, 0, VIETNAM));
        String range = "\"reviewedFrom\": \"2026-10-01\", \"reviewedTo\": \"2026-10-19\"";

        // Chạy
        MvcResult byChecker = preview("approved-tickets", "{" + range + ", \"reviewerId\": " + checkerId + "}");
        MvcResult batchOnly = preview("approved-tickets", "{" + range + ", \"reviewerId\": " + checkerId
                + ", \"type\": \"MO_TK_THEO_LO\"}");
        MvcResult byOther = preview("approved-tickets", "{" + range + ", \"reviewerId\": " + otherCheckerId + "}");
        MvcResult reviewers = mockMvc.perform(get("/api/reports/reviewers").with(checker()))
                .andExpect(status().isOk()).andReturn();

        // Kiểm tra kết quả
        assertEquals(4, totalOf(byChecker));
        assertEquals(List.of(firstMinute, reactivate, batch, lastMinute), JsonPath.read(body(byChecker),
                "$.rows[*].code"));
        assertEquals("Kích hoạt lại", JsonPath.read(body(byChecker), "$.rows[1].typeLabel"));
        assertEquals(List.of(batch), JsonPath.read(body(batchOnly), "$.rows[*].code"));
        assertEquals("Theo lô · 3 tài khoản", JsonPath.read(body(batchOnly), "$.rows[0].accountText"));
        assertEquals(List.of(otherReviewer), JsonPath.read(body(byOther), "$.rows[*].code"));
        List<Integer> reviewerIds = JsonPath.read(body(reviewers), "$[*].id");
        assertTrue(reviewerIds.contains(Math.toIntExact(checkerId)));
        assertTrue(reviewerIds.contains(Math.toIntExact(otherCheckerId)));
        assertFalse(reviewerIds.contains(Math.toIntExact(makerId)));
    }

    @Test
    @DisplayName("Test 11: khởi động app biên dịch đủ 3 mẫu PDF")
    void compilesAllTemplatesAtStartup() {
        // Chuẩn bị: context Spring đã khởi động

        // Chạy, kiểm tra kết quả
        for (ReportType type : ReportType.values()) {
            assertNotNull(reportTemplates.get(type), type.getTemplatePath());
        }
    }

    @Test
    @DisplayName("Test 12: PDF 60 dòng nhúng font Be Vietnam Pro, có chữ có dấu và số trang; Excel đọc lại đủ dòng")
    void exportsPdfWithEmbeddedFontAndExcelWithAllRows() throws Exception {
        // Chuẩn bị: 45 tài khoản Hoạt động, 15 tài khoản Phong tỏa
        long customerId = createCustomer("Khách Báo Cáo PDF");
        for (int index = 0; index < 60; index++) {
            createAccount(customerId, branchId, index < 45 ? "ACTIVE" : "BLOCKED", LocalDate.of(2026, 10, 1));
        }
        String filter = "{\"branchId\": " + branchId + "}";

        // Chạy
        byte[] pdf = export("accounts", filter, "PDF").getResponse().getContentAsByteArray();
        byte[] xlsx = export("accounts", filter, "XLSX").getResponse().getContentAsByteArray();

        // Kiểm tra kết quả
        assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.US_ASCII));
        PdfReader reader = new PdfReader(pdf);
        try {
            assertEquals(2, reader.getNumberOfPages());
            assertTrue(embeddedFontNames(reader).stream().anyMatch(name -> name.contains("BeVietnamPro")));
            String firstPage = new PdfTextExtractor(reader).getTextFromPage(1).replaceAll("\\s+", " ");
            assertTrue(firstPage.contains("Hoạt động"), firstPage);
            // "Trang 1 /" và tổng số trang là 2 ô chữ cạnh nhau, cách nhau bằng lề 3pt chứ không bằng dấu cách,
            // nên chữ đọc lại có thể là "Trang 1 /2"
            assertTrue(firstPage.matches(".*Trang 1 / ?2.*"), firstPage);
        } finally {
            reader.close();
        }
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            assertEquals(60, workbook.getSheetAt(0).getLastRowNum());
        }
    }

    @Test
    @DisplayName("Khoảng ngày không có dữ liệu: cả 3 báo cáo xem trước 0 dòng; Excel chỉ có dòng tiêu đề, PDF 1 trang"
            + " với dòng tổng 0")
    void rangeWithoutDataGivesZeroRows() throws Exception {
        // Chuẩn bị: mỗi báo cáo có dữ liệu, nhưng nằm ngoài khoảng ngày đang lọc (tháng 1/1901)
        OffsetDateTime october = OffsetDateTime.of(2026, 10, 10, 9, 0, 0, 0, VIETNAM);
        createAccount(createCustomer("Khách Ngoài Khoảng"), branchId, "ACTIVE", LocalDate.of(2026, 10, 5));
        String dormant = createAccount(createCustomer("Khách Ngủ Đông"), branchId, "DORMANT", LocalDate.of(2025, 1, 1));
        addHistory(dormant, "DORMANT", october);
        createTicket("PHONG_TOA", "APPROVED", "ACTIVE", checkerId, october);
        Map<String, String> filters = Map.of(
                "accounts", """
                        {"openedFrom": "1901-01-01", "openedTo": "1901-01-31"}""",
                "dormant-accounts", """
                        {"dormantFrom": "1901-01-01", "dormantTo": "1901-01-31"}""",
                "approved-tickets", """
                        {"reviewedFrom": "1901-01-01", "reviewedTo": "1901-01-31"}""");

        // Chạy và kiểm tra kết quả
        for (Map.Entry<String, String> report : filters.entrySet()) {
            MvcResult preview = preview(report.getKey(), report.getValue());
            assertEquals(0, totalOf(preview));
            assertEquals(List.of(), JsonPath.read(body(preview), "$.rows"));
            assertEquals(0, lastRowOfExcel(export(report.getKey(), report.getValue(), "XLSX")));
            String pdfText = singlePageOfPdf(export(report.getKey(), report.getValue(), "PDF"));
            assertTrue(pdfText.contains("Tổng 0"), pdfText);
            assertFalse(pdfText.contains("null"), pdfText);
        }
    }

    @Test
    @DisplayName("Bỏ trống mọi ô lọc là không lọc: Danh sách tài khoản, Tài khoản ngủ đông ra đủ mọi dòng; Phiếu đã"
            + " duyệt thiếu khoảng ngày bắt buộc thì 400")
    void blankFiltersReturnEveryRow() throws Exception {
        // Chuẩn bị: thân request như màn Xuất báo cáo gửi khi không chọn ô nào
        createAccount(createCustomer("Khách Không Lọc"), branchId, "ACTIVE", LocalDate.of(2026, 10, 5));
        createAccount(createCustomer("Khách Không Lọc"), branchId, "DORMANT", LocalDate.of(2025, 1, 1));
        String accountFilter = """
                {"statuses": [], "branchId": null, "openedFrom": null, "openedTo": null}""";
        String dormantFilter = """
                {"branchId": null, "accountTypeId": null, "dormantFrom": null, "dormantTo": null}""";
        String ticketFilter = """
                {"reviewedFrom": null, "reviewedTo": null, "type": null, "reviewerId": null}""";

        // Chạy
        int accountTotal = totalOf(preview("accounts", accountFilter));
        int dormantTotal = totalOf(preview("dormant-accounts", dormantFilter));
        int accountRows = lastRowOfExcel(export("accounts", accountFilter, "XLSX"));
        int dormantRows = lastRowOfExcel(export("dormant-accounts", dormantFilter, "XLSX"));

        // Kiểm tra kết quả
        assertEquals(count("SELECT count(*) FROM app.account"), accountTotal);
        assertEquals(accountTotal, accountRows);
        assertEquals(count("SELECT count(*) FROM app.account WHERE status = 'DORMANT'"), dormantTotal);
        assertEquals(dormantTotal, dormantRows);
        mockMvc.perform(exportRequest("approved-tickets", ticketFilter, "XLSX").with(maker()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.length()").value(2));
    }

    @Test
    @DisplayName("Test 13: xuất thêm đúng 1 dòng audit EXPORT; xem trước và xuất bị 400 không thêm dòng nào")
    void exportWritesOneAuditRow() throws Exception {
        // Chuẩn bị: 2.001 tài khoản, quá giới hạn của PDF
        long customerId = createCustomer("Khách Báo Cáo Nhiều");
        jdbcTemplate.update("INSERT INTO app.account (account_number, customer_id, account_type_id, branch_id, status,"
                + " opened_at, last_transaction_at) SELECT '10294' || lpad(n::text, 5, '0'), ?, ?, ?, 'ACTIVE',"
                + " DATE '2026-10-01', DATE '2026-10-01' FROM generate_series(1, 2001) n", customerId, accountTypeId,
                branchId);
        String filter = "{\"branchId\": " + branchId + "}";
        int before = count(AUDIT_COUNT);

        // Chạy
        MvcResult previewResult = preview("accounts", filter);
        mockMvc.perform(exportRequest("accounts", filter, "PDF").with(maker()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Báo cáo có 2.001 dòng. PDF tối đa 2.000 dòng, hãy chọn Excel hoặc thu hẹp bộ lọc"));
        int afterRejected = count(AUDIT_COUNT);
        export("accounts", filter, "XLSX");

        // Kiểm tra kết quả
        assertEquals(2001, totalOf(previewResult));
        assertEquals(before, afterRejected);
        assertEquals(before + 1, count(AUDIT_COUNT));
        Map<String, Object> audit = jdbcTemplate.queryForMap("SELECT action, object_id, description"
                + " FROM app.audit_log WHERE object_type = 'REPORT' ORDER BY id DESC LIMIT 1");
        assertEquals("EXPORT", audit.get("action"));
        assertEquals("BC-TK-01", audit.get("object_id"));
        String branchName = jdbcTemplate.queryForObject("SELECT name FROM app.branch WHERE id = ?", String.class,
                branchId);
        assertEquals("Danh sách tài khoản · Excel · 2.001 dòng · " + branchName.substring("Chi nhánh ".length()),
                audit.get("description"));
    }

    /**
     * Test này không chạy trong transaction của test (NOT_SUPPORTED), như khi chạy thật: hàm xuất phải tự mở
     * transaction thì mới ghi được dòng audit. Các test khác chạy trong transaction của test nên không thấy lỗi này.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("Test 13: ngoài transaction của test, cả 3 báo cáo xuất được PDF và mỗi lần thêm 1 dòng audit EXPORT")
    void exportsOutsideTestTransactionWriteAuditRows() throws Exception {
        // Chuẩn bị: chi nhánh, người duyệt của test chưa có tài khoản, phiếu nào nên 3 file chỉ có dòng tổng
        String branchFilter = "{\"branchId\": " + branchId + "}";
        String reviewedFilter = "{\"reviewedFrom\": \"2026-10-01\", \"reviewedTo\": \"2026-10-19\", \"reviewerId\": "
                + checkerId + "}";

        // Chạy
        List<byte[]> files = List.of(
                export("accounts", branchFilter, "PDF").getResponse().getContentAsByteArray(),
                export("dormant-accounts", branchFilter, "PDF").getResponse().getContentAsByteArray(),
                export("approved-tickets", reviewedFilter, "PDF").getResponse().getContentAsByteArray());

        // Kiểm tra kết quả
        for (byte[] file : files) {
            assertEquals("%PDF", new String(file, 0, 4, StandardCharsets.US_ASCII));
        }
        assertEquals(List.of("BC-TK-01", "BC-TK-02", "BC-PYC-01"), jdbcTemplate.queryForList("SELECT object_id"
                + " FROM app.audit_log WHERE employee_id = ? AND action = 'EXPORT' AND object_type = 'REPORT'"
                + " ORDER BY id", String.class, makerId));
    }

    private MvcResult preview(String report, String filter) throws Exception {
        return mockMvc.perform(post("/api/reports/" + report + "/preview").contentType(MediaType.APPLICATION_JSON)
                        .content(filter).with(csrf()).with(maker()))
                .andExpect(status().isOk()).andReturn();
    }

    private MvcResult export(String report, String filter, String format) throws Exception {
        return mockMvc.perform(exportRequest(report, filter, format).with(maker()))
                .andExpect(status().isOk()).andReturn();
    }

    private MockHttpServletRequestBuilder exportRequest(String report, String filter, String format) {
        return post("/api/reports/" + report + "/export").param("format", format)
                .contentType(MediaType.APPLICATION_JSON).content(filter).with(csrf());
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static int totalOf(MvcResult result) throws Exception {
        return JsonPath.read(body(result), "$.total");
    }

    private static List<String> accountNumbers(MvcResult result) throws Exception {
        return JsonPath.read(body(result), "$.rows[*].accountNumber");
    }

    /** Số thứ tự dòng cuối của sheet, dòng tiêu đề là 0: cũng chính là số dòng dữ liệu. */
    private static int lastRowOfExcel(MvcResult result) throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(
                result.getResponse().getContentAsByteArray()))) {
            return workbook.getSheetAt(0).getLastRowNum();
        }
    }

    /** Chữ của file PDF chỉ có 1 trang. */
    private static String singlePageOfPdf(MvcResult result) throws Exception {
        PdfReader reader = new PdfReader(result.getResponse().getContentAsByteArray());
        try {
            assertEquals(1, reader.getNumberOfPages());
            return new PdfTextExtractor(reader).getTextFromPage(1).replaceAll("\\s+", " ");
        } finally {
            reader.close();
        }
    }

    /** Tên các font có nhúng file font (FontFile2 là file TrueType) trong PDF. */
    private static List<String> embeddedFontNames(PdfReader reader) {
        List<String> names = new ArrayList<>();
        for (int number = 1; number < reader.getXrefSize(); number++) {
            PdfObject object = reader.getPdfObject(number);
            if (object instanceof PdfDictionary dictionary && PdfName.FONTDESCRIPTOR.equals(
                    dictionary.get(PdfName.TYPE)) && dictionary.get(PdfName.FONTFILE2) != null) {
                names.add(String.valueOf(dictionary.get(PdfName.FONTNAME)));
            }
        }
        return names;
    }

    private RequestPostProcessor maker() {
        return oidcLogin().idToken(token -> token.subject(makerKeycloakId))
                .authorities(new SimpleGrantedAuthority("ROLE_MAKER"));
    }

    private RequestPostProcessor checker() {
        return oidcLogin().idToken(token -> token.subject(checkerKeycloakId))
                .authorities(new SimpleGrantedAuthority("ROLE_CHECKER"));
    }

    /**
     * Phiếu của giao dịch viên của test trên một tài khoản riêng (QT-03); reviewerId, reviewedAt rỗng là phiếu chưa có
     * kết quả. Trả mã phiếu.
     */
    private String createTicket(String type, String ticketStatus, String fromStatus, Long reviewerId,
                                OffsetDateTime reviewedAt) {
        String accountNumber = createAccount(createCustomer("Khách Có Phiếu"), branchId, fromStatus,
                LocalDate.of(2025, 1, 1));
        String code = "RP-" + SEQUENCE.incrementAndGet();
        jdbcTemplate.update("INSERT INTO app.ticket (code, type, status, account_id, branch_id, created_by,"
                + " from_status, reason, submit_count, process_instance_id, reviewed_by, reviewed_at)"
                + " SELECT ?, ?, ?, a.id, ?, ?, ?, 'Lý do giả', 1, ?, ?, ? FROM app.account a"
                + " WHERE a.account_number = ?", code, type, ticketStatus, branchId, makerId, fromStatus,
                "test-" + code, reviewerId, reviewedAt, accountNumber);
        return code;
    }

    /** Phiếu lô Hoàn tất do người kiểm soát của test duyệt: lô có 3 dòng đã tạo tài khoản và 1 dòng đã bỏ. */
    private String createBatchTicket(OffsetDateTime reviewedAt) {
        int number = SEQUENCE.incrementAndGet();
        long batchId = jdbcTemplate.queryForObject("INSERT INTO app.import_batch (file_name, storage_key, status,"
                + " total_rows, valid_rows, error_rows, created_by) VALUES ('danh-sach.xlsx', ?, 'SUBMITTED', 4, 4, 0,"
                + " ?) RETURNING id", Long.class, "rp-" + UUID.randomUUID(), makerId);
        String[] results = {"CREATED", "CREATED", "EXCLUDED", "CREATED"};
        for (int index = 0; index < results.length; index++) {
            jdbcTemplate.update("INSERT INTO app.import_batch_row (import_batch_id, row_number, result)"
                    + " VALUES (?, ?, ?)", batchId, index + 2, results[index]);
        }
        String code = "RP-" + number;
        jdbcTemplate.update("INSERT INTO app.ticket (code, type, status, import_batch_id, branch_id, created_by,"
                + " reason, submit_count, process_instance_id, reviewed_by, reviewed_at) VALUES (?, 'MO_TK_THEO_LO',"
                + " 'COMPLETED', ?, ?, ?, 'Lô giả', 1, ?, ?, ?)", code, batchId, branchId, makerId, "test-" + code,
                checkerId, reviewedAt);
        return code;
    }

    private void addHistory(String accountNumber, String toStatus, OffsetDateTime changedAt) {
        jdbcTemplate.update("INSERT INTO app.account_status_history (account_id, to_status, changed_at)"
                + " SELECT id, ?, ? FROM app.account WHERE account_number = ?", toStatus, changedAt, accountNumber);
    }

    private long createBranch() {
        return createBranch("Chi nhánh báo cáo " + SEQUENCE.incrementAndGet());
    }

    private long createBranch(String name) {
        return jdbcTemplate.queryForObject("INSERT INTO app.branch (code, name, address, phone)"
                + " VALUES (?, ?, 'Địa chỉ giả', '0280000000') RETURNING id", Long.class,
                "RP" + SEQUENCE.incrementAndGet(), name);
    }

    private long createAccountType(String name) {
        return jdbcTemplate.queryForObject("INSERT INTO app.account_type (code, name, dormant_after_months)"
                + " VALUES (?, ?, 12) RETURNING id", Long.class, "RP" + SEQUENCE.incrementAndGet(), name);
    }

    private long createEmployee(String keycloakId, String fullName, long employeeBranchId) {
        return jdbcTemplate.queryForObject("INSERT INTO app.employee (keycloak_id, email, full_name, branch_id, status)"
                + " VALUES (CAST(? AS uuid), ?, ?, ?, 'ACTIVE') RETURNING id", Long.class, keycloakId,
                "rp" + SEQUENCE.incrementAndGet() + "@nhdemo.local", fullName, employeeBranchId);
    }

    private long createCustomer(String fullName) {
        String cccd = "0998" + String.format("%08d", SEQUENCE.incrementAndGet());
        return jdbcTemplate.queryForObject("INSERT INTO app.customer (cccd, full_name, date_of_birth, id_issue_date,"
                + " id_issue_place, phone, email, address, branch_id) VALUES (?, ?, '1990-01-01', '2021-01-01',"
                + " 'Nơi cấp giả', '0900000001', 'khach.bc@nhdemo.local', 'Địa chỉ giả', ?) RETURNING id", Long.class,
                cccd, fullName, branchId);
    }

    private String createAccount(long customerId, long accountBranchId, String accountStatus, LocalDate openedAt) {
        return createAccount(customerId, accountTypeId, accountBranchId, accountStatus, openedAt);
    }

    /** Tài khoản với số không trùng; trả số tài khoản. */
    private String createAccount(long customerId, long typeId, long accountBranchId, String accountStatus,
                                 LocalDate openedAt) {
        String accountNumber = "10293" + String.format("%05d", SEQUENCE.incrementAndGet());
        jdbcTemplate.update("INSERT INTO app.account (account_number, customer_id, account_type_id, branch_id,"
                + " status, opened_at, last_transaction_at) VALUES (?, ?, ?, ?, ?, ?, DATE '2026-01-15')",
                accountNumber, customerId, typeId, accountBranchId, accountStatus, openedAt);
        return accountNumber;
    }

    private int count(String sql) {
        Integer result = jdbcTemplate.queryForObject(sql, Integer.class);
        return result == null ? 0 : result;
    }
}