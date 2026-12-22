package io.github.arielne.alp.importbatch;

import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.arielne.alp.MinioTestcontainersConfiguration;
import io.github.arielne.alp.PostgresTestcontainersConfiguration;
import io.github.arielne.alp.RedisTestcontainersConfiguration;
import io.github.arielne.alp.catalog.CatalogCacheConfig;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.camunda.bpm.engine.RuntimeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;

/**
 * Test chậm cho import theo lô (spec import mục 14, test 1, 7–15, 17–19): gọi API thật qua MockMvc trên Postgres,
 * Redis, MinIO của Testcontainers; kiểm tra từng dòng chạy ở luồng nền thật, Camunda chạy thật trong transaction
 * duyệt. Không có @Transactional vì luồng nền chỉ đọc được lô đã commit; mỗi test tự tạo chi nhánh, nhân viên, loại
 * tài khoản riêng. Cùng cấu hình container với TicketReviewIT nên Spring dùng lại context đó. Dữ liệu giả: CCCD
 * 0996..., số đếm bắt đầu ở 20000 để không trùng dữ liệu của test khác.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, RedisTestcontainersConfiguration.class,
        MinioTestcontainersConfiguration.class})
class ImportBatchIT {

    private static final AtomicInteger SEQUENCE = new AtomicInteger(20000);
    private static final String BUCKET = "import";
    private static final String FILE_NAME = "danh-sach.xlsx";
    private static final String UNIT = "Công ty May Việt Tiến";
    private static final String MAKER_NAME = "Giao Dịch Viên Lô";
    private static final String CHECKER_NAME = "Kiểm Soát Viên Lô";
    private static final long MAX_WAIT_MILLIS = 60_000;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private S3Client s3Client;

    @Autowired
    private RuntimeService runtimeService;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private ImportBatchRecovery importBatchRecovery;

    private long branchId;
    private String accountTypeCode;
    private String makerKeycloakId;
    private long makerId;
    private String checkerKeycloakId;
    private long checkerId;

    @BeforeEach
    void setUp() {
        createBucketIfMissing();
        branchId = createBranch();
        accountTypeCode = "IB" + SEQUENCE.incrementAndGet();
        jdbcTemplate.update("INSERT INTO app.account_type (code, name, dormant_after_months) VALUES (?, 'Loại lô', 12)",
                accountTypeCode);
        makerKeycloakId = UUID.randomUUID().toString();
        makerId = createEmployee(makerKeycloakId, MAKER_NAME, branchId);
        checkerKeycloakId = UUID.randomUUID().toString();
        checkerId = createEmployee(checkerKeycloakId, CHECKER_NAME, branchId);
    }

    @Test
    @DisplayName("Test 7: file 200 dòng (14 dòng lỗi) → Kiểm tra xong, 186 hợp lệ, 14 lỗi, ô sai lưu rỗng kèm lý do,"
            + " file trong MinIO tên UUID, có audit; test 1: người khác không xem được lô chưa gửi")
    void uploadChecksEveryRow() throws Exception {
        // Chuẩn bị: dòng thứ 15, 30, ... có số điện thoại sai
        List<Object[]> rows = new ArrayList<>();
        for (int index = 1; index <= 200; index++) {
            Object[] row = newRow();
            if (index % 14 == 0 && index <= 196) {
                row[ImportColumns.PHONE] = "123";
            }
            rows.add(row);
        }

        // Chạy
        long batchId = uploadChecked(file(rows));

        // Kiểm tra kết quả: lô, dòng lỗi
        Map<String, Object> batch = jdbcTemplate.queryForMap("SELECT * FROM app.import_batch WHERE id = ?", batchId);
        assertEquals("CHECKED", batch.get("status"));
        assertEquals(200, batch.get("total_rows"));
        assertEquals(200, batch.get("checked_rows"));
        assertEquals(186, batch.get("valid_rows"));
        assertEquals(14, batch.get("error_rows"));
        assertNotNull(batch.get("checked_at"));
        Map<String, Object> errorRow = jdbcTemplate.queryForMap("SELECT * FROM app.import_batch_row"
                + " WHERE import_batch_id = ? AND row_number = 15", batchId);
        assertEquals("ERROR", errorRow.get("result"));
        assertNull(errorRow.get("phone"));
        assertEquals("Số điện thoại gồm 10 đến 11 chữ số", errorRow.get("error_reason"));
        assertEquals(rows.get(13)[ImportColumns.FULL_NAME], errorRow.get("full_name"));
        // File gốc trên MinIO, tên UUID (QT-10)
        String storageKey = (String) batch.get("storage_key");
        assertEquals(storageKey, UUID.fromString(storageKey).toString());
        s3Client.headObject(builder -> builder.bucket(BUCKET).key(storageKey));
        assertEquals(1, count("SELECT count(*) FROM app.audit_log WHERE object_type = 'IMPORT_BATCH'"
                + " AND action = 'UPLOAD' AND object_id = ? AND description = ?", String.valueOf(batchId),
                FILE_NAME + " · 200 dòng"));
        // Test 1: Giao dịch viên khác, kiểm soát viên không xem được lô chưa gửi; người tải lên tải được file lỗi
        RequestPostProcessor otherMaker = makerWithId(newEmployee(branchId));
        mockMvc.perform(get("/api/imports/" + batchId).with(otherMaker)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/imports/" + batchId + "/error-file").with(otherMaker))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/imports/" + batchId).with(checker())).andExpect(status().isForbidden());
        MvcResult errorFile = mockMvc.perform(get("/api/imports/" + batchId + "/error-file").with(maker()))
                .andExpect(status().isOk()).andReturn();
        try (XSSFWorkbook workbook = new XSSFWorkbook(
                new ByteArrayInputStream(errorFile.getResponse().getContentAsByteArray()))) {
            assertEquals(14, workbook.getSheetAt(0).getLastRowNum());
            assertEquals("123", workbook.getSheetAt(0).getRow(1).getCell(ImportColumns.PHONE).getStringCellValue());
        }
        mockMvc.perform(get("/api/imports/" + batchId + "/rows").param("result", "ERROR").with(maker()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(14))
                .andExpect(jsonPath("$.items.length()").value(10))
                .andExpect(jsonPath("$.counts.VALID").value(186));
    }

    @Test
    @DisplayName("Test 2: sai đuôi file, sai tiêu đề thì 400, không tạo lô, không lưu file")
    void quickCheckFailureCreatesNothing() throws Exception {
        // Chuẩn bị
        byte[] content = file(List.<Object[]>of(newRow()));
        List<String> wrongHeaders = new ArrayList<>(ImportColumns.HEADERS);
        wrongHeaders.set(ImportColumns.CCCD, "CCCD");
        byte[] wrongFile = ImportTestFiles.withHeaders().headers(wrongHeaders).row(newRow()).build();

        // Chạy, kiểm tra kết quả
        mockMvc.perform(multipart("/api/imports").file(new MockMultipartFile("file", "danh-sach.csv", "text/csv",
                        content)).with(maker()).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Chỉ nhận file .xlsx"));
        mockMvc.perform(multipart("/api/imports").file(xlsx(wrongFile)).with(maker()).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Dòng tiêu đề khác file mẫu: cột 4 phải là Số CCCD"));
        assertEquals(0, count("SELECT count(*) FROM app.import_batch WHERE created_by = ?", makerId));
    }

    @Test
    @DisplayName("Test 8, QT-13, I1: CCCD ở lô đã gửi thì lỗi ở lô mới; phiếu đó bị hủy thì hợp lệ;"
            + " CCCD ở lô nháp chưa gửi vẫn hợp lệ")
    void submittedBatchHoldsCccd() throws Exception {
        // Chuẩn bị: lô A đã gửi giữ CCCD x; lô nháp D có CCCD y
        Object[] heldRow = newRow();
        long batchA = uploadChecked(file(List.<Object[]>of(heldRow, newRow())));
        SubmittedTicket ticketA = submitOk(batchA);
        Object[] draftRow = newRow();
        uploadChecked(file(List.<Object[]>of(draftRow)));

        // Chạy
        long batchB = uploadChecked(file(List.<Object[]>of(copyOf(heldRow), copyOf(draftRow))));
        mockMvc.perform(post("/api/tickets/" + ticketA.id() + "/cancel").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Khách đổi ý\"}").with(maker()).with(csrf()))
                .andExpect(status().isNoContent());
        long batchC = uploadChecked(file(List.<Object[]>of(copyOf(heldRow))));

        // Kiểm tra kết quả
        assertEquals("CCCD đang nằm trong phiếu lô " + ticketA.code() + " chưa xử lý xong",
                rowReason(batchB, 2));
        assertEquals("VALID", rowResult(batchB, 3));
        assertEquals("VALID", rowResult(batchC, 2));
    }

    @Test
    @DisplayName("Test 9, I2: 2 lô nháp chung 1 CCCD, gửi lô đầu được, gửi lô sau 409 và dòng đó thành Lỗi, số đếm"
            + " đúng; gửi lại lô sau thì được với số dòng còn lại")
    void secondBatchWithSameCccdTurnsRowIntoError() throws Exception {
        // Chuẩn bị
        Object[] shared = newRow();
        long first = uploadChecked(file(List.<Object[]>of(shared, newRow())));
        long second = uploadChecked(file(List.<Object[]>of(newRow(), copyOf(shared), newRow())));
        SubmittedTicket firstTicket = submitOk(first);

        // Chạy
        MvcResult conflict = submit(second, maker());

        // Kiểm tra kết quả
        assertEquals(409, conflict.getResponse().getStatus());
        assertEquals("Có 1 dòng vừa thành lỗi, xem lại rồi bấm Gửi", message(conflict));
        assertEquals("ERROR", rowResult(second, 3));
        assertEquals("CCCD đang nằm trong phiếu lô " + firstTicket.code() + " chưa xử lý xong", rowReason(second, 3));
        Map<String, Object> batch = jdbcTemplate.queryForMap("SELECT status, valid_rows, error_rows"
                + " FROM app.import_batch WHERE id = ?", second);
        assertEquals("CHECKED", batch.get("status"));
        assertEquals(2, batch.get("valid_rows"));
        assertEquals(1, batch.get("error_rows"));
        MvcResult retried = submit(second, maker());
        assertEquals(200, retried.getResponse().getStatus());
        assertEquals(2, ((Number) JsonPath.read(body(retried), "$.rowCount")).intValue());
    }

    @Test
    @DisplayName("Test 9: 2 request gửi 2 lô chung 1 CCCD cùng lúc thì chỉ 1 lô giữ được CCCD đó (khóa advisory)")
    void concurrentSubmissionsKeepCccdInOneBatch() throws Exception {
        // Chuẩn bị
        Object[] shared = newRow();
        long first = uploadChecked(file(List.<Object[]>of(shared, newRow())));
        long second = uploadChecked(file(List.<Object[]>of(copyOf(shared), newRow())));

        // Chạy
        List<MvcResult> results = submitTogether(first, second);

        // Kiểm tra kết quả
        List<Integer> statuses = new ArrayList<>();
        for (MvcResult result : results) {
            statuses.add(result.getResponse().getStatus());
        }
        assertTrue(statuses.contains(200) && statuses.contains(409), "Kết quả 2 lần gửi cùng lúc: " + statuses);
        assertEquals(1, count("SELECT count(*) FROM app.import_batch_row r JOIN app.ticket t"
                + " ON t.import_batch_id = r.import_batch_id WHERE r.cccd = ? AND r.result = 'VALID'",
                shared[ImportColumns.CCCD]));
    }

    @Test
    @DisplayName("Test 10: gửi lô tạo phiếu lô Chờ duyệt, quy trình ở bước duyệt, lô Đã gửi kèm đơn vị đề nghị, có lịch"
            + " sử và audit; gửi lần 2 thì 409; người khác gửi thì 403")
    void submitCreatesBatchTicket() throws Exception {
        // Chuẩn bị
        long batchId = uploadChecked(file(List.<Object[]>of(newRow(), newRow(), newRow())));
        long otherBatch = uploadChecked(file(List.<Object[]>of(newRow())));
        RequestPostProcessor otherMaker = makerWithId(newEmployee(branchId));

        // Chạy
        MvcResult forbidden = submit(otherBatch, otherMaker);
        SubmittedTicket ticket = submitOk(batchId);
        MvcResult again = submit(batchId, maker());

        // Kiểm tra kết quả
        assertEquals(403, forbidden.getResponse().getStatus());
        Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM app.ticket WHERE id = ?", ticket.id());
        assertEquals("MO_TK_THEO_LO", row.get("type"));
        assertEquals("PENDING_APPROVAL", row.get("status"));
        assertEquals(batchId, ((Number) row.get("import_batch_id")).longValue());
        assertNull(row.get("account_id"));
        assertNull(row.get("from_status"));
        assertEquals("ACTIVE", row.get("to_status"));
        assertEquals("Mở tài khoản theo lô: 3 khách từ file " + FILE_NAME, row.get("reason"));
        assertEquals(branchId, ((Number) row.get("branch_id")).longValue());
        assertEquals(1, row.get("submit_count"));
        assertEquals(List.of("review"), runtimeService.getActiveActivityIds((String) row.get("process_instance_id")));
        Map<String, Object> batch = jdbcTemplate.queryForMap("SELECT status, requesting_unit FROM app.import_batch"
                + " WHERE id = ?", batchId);
        assertEquals("SUBMITTED", batch.get("status"));
        assertEquals(UNIT, batch.get("requesting_unit"));
        assertEquals(1, count("SELECT count(*) FROM app.ticket_history WHERE ticket_id = ? AND action = 'SUBMITTED'",
                ticket.id()));
        assertEquals(1, count("SELECT count(*) FROM app.audit_log WHERE object_type = 'TICKET' AND action = 'CREATE'"
                + " AND object_id = ? AND description = ?", ticket.code(),
                "Mở tài khoản theo lô · 3 khách · " + FILE_NAME));
        assertEquals(409, again.getResponse().getStatus());
        assertEquals("Lô này đã gửi thành phiếu " + ticket.code(), message(again));
        // Tổng quan của người tạo: phiếu lô có tên file, số khách thay cho họ tên, số tài khoản
        mockMvc.perform(get("/api/dashboard/my-tickets").with(maker())).andExpect(status().isOk())
                .andExpect(jsonPath("$.waitingTickets[0].batchFileName").value(FILE_NAME))
                .andExpect(jsonPath("$.waitingTickets[0].batchRowCount").value(3));
        // Lô đã gửi: kiểm soát viên xem được lô, các dòng (CCCD đã che), file gốc
        mockMvc.perform(get("/api/imports/" + batchId).with(checker())).andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketCode").value(ticket.code()))
                .andExpect(jsonPath("$.rowCounts.VALID").value(3));
        mockMvc.perform(get("/api/imports/" + batchId + "/rows").param("result", "TICKET").with(checker()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].cccd").value(matchesPattern("0996\\*{4}\\d{4}")));
        mockMvc.perform(get("/api/imports/" + batchId + "/file").with(checker())).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Test 10: 2 request gửi cùng một lô cùng lúc thì 1 lần được, lần kia 409 kèm mã phiếu; các dòng vẫn"
            + " hợp lệ, chỉ có 1 phiếu")
    void submittingSameBatchTwiceAtOnceKeepsRows() throws Exception {
        // Chuẩn bị
        long batchId = uploadChecked(file(List.<Object[]>of(newRow(), newRow())));

        // Chạy
        List<MvcResult> results = submitTwiceWhileLocked(batchId);

        // Kiểm tra kết quả
        MvcResult rejected = results.get(0);
        MvcResult accepted = results.get(1);
        if (rejected.getResponse().getStatus() == 200) {
            rejected = results.get(1);
            accepted = results.get(0);
        }
        assertEquals(200, accepted.getResponse().getStatus(), body(accepted));
        assertEquals(409, rejected.getResponse().getStatus(), body(rejected));
        String ticketCode = JsonPath.read(body(accepted), "$.ticketCode");
        assertEquals("Lô này đã gửi thành phiếu " + ticketCode, message(rejected));
        assertEquals("VALID", rowResult(batchId, 2));
        assertEquals("VALID", rowResult(batchId, 3));
        assertEquals(1, count("SELECT count(*) FROM app.import_batch WHERE id = ? AND status = 'SUBMITTED'"
                + " AND valid_rows = 2 AND error_rows = 0", batchId));
        assertEquals(1, count("SELECT count(*) FROM app.ticket WHERE import_batch_id = ?", batchId));
    }

    @Test
    @DisplayName("Test 11, 17: duyệt tạo đủ khách, tài khoản Hoạt động theo sequence, lịch sử trạng thái, dòng Đã tạo,"
            + " 1 outbox, quy trình chờ mailSent, xóa 2 key cache; chi tiết tài khoản có Mở bởi, Duyệt mở bởi")
    void approveCreatesCustomersAndAccounts() throws Exception {
        // Chuẩn bị
        long batchId = uploadChecked(file(List.<Object[]>of(newRow(), newRow(), newRow())));
        SubmittedTicket ticket = submitOk(batchId);
        mockMvc.perform(get("/api/account-types").with(maker())).andExpect(status().isOk());
        mockMvc.perform(get("/api/branches").with(maker())).andExpect(status().isOk());
        assertTrue(cached(CatalogCacheConfig.ACCOUNT_TYPES) && cached(CatalogCacheConfig.BRANCHES));

        // Chạy
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        // Kiểm tra kết quả: khách, tài khoản theo thứ tự dòng
        List<Map<String, Object>> created = jdbcTemplate.queryForList("SELECT r.result, r.account_id,"
                + " a.account_number, a.status, a.branch_id, c.branch_id AS customer_branch_id, c.full_name,"
                + " a.opened_at = (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS opened_today"
                + " FROM app.import_batch_row r JOIN app.account a ON a.id = r.account_id"
                + " JOIN app.customer c ON c.id = a.customer_id WHERE r.import_batch_id = ? ORDER BY r.row_number",
                batchId);
        assertEquals(3, created.size());
        long previousNumber = 0;
        for (Map<String, Object> account : created) {
            assertEquals("CREATED", account.get("result"));
            assertEquals("ACTIVE", account.get("status"));
            assertEquals(branchId, ((Number) account.get("branch_id")).longValue());
            assertEquals(branchId, ((Number) account.get("customer_branch_id")).longValue());
            assertEquals(true, account.get("opened_today"));
            long number = Long.parseLong((String) account.get("account_number"));
            assertTrue(number >= 1030000001L && number > previousNumber, "Số tài khoản " + number);
            previousNumber = number;
        }
        assertEquals(3, count("SELECT count(*) FROM app.account_status_history h JOIN app.import_batch_row r"
                + " ON r.account_id = h.account_id WHERE r.import_batch_id = ? AND h.from_status IS NULL"
                + " AND h.to_status = 'ACTIVE' AND h.ticket_id = ? AND h.changed_by = ?", batchId, ticket.id(),
                checkerId));
        // Phiếu, outbox, quy trình, cache
        Map<String, Object> row = jdbcTemplate.queryForMap("SELECT status, reviewed_by, process_instance_id"
                + " FROM app.ticket WHERE id = ?", ticket.id());
        assertEquals("APPROVED", row.get("status"));
        assertEquals(checkerId, ((Number) row.get("reviewed_by")).longValue());
        assertEquals(1, count("SELECT count(*) FROM app.outbox_event WHERE aggregate_type = 'TICKET'"
                + " AND aggregate_id = ? AND event_type = 'TICKET_BATCH_APPROVED'"
                + " AND payload = jsonb_build_object('ticketId', CAST(? AS bigint), 'ticketCode', CAST(? AS text))",
                String.valueOf(ticket.id()), ticket.id(), ticket.code()));
        assertEquals(List.of("mailSent"), runtimeService.getActiveActivityIds((String) row.get("process_instance_id")));
        assertTrue(!cached(CatalogCacheConfig.ACCOUNT_TYPES) && !cached(CatalogCacheConfig.BRANCHES));
        assertEquals(1, count("SELECT count(*) FROM app.audit_log WHERE object_type = 'TICKET'"
                + " AND action = 'APPROVE' AND object_id = ? AND description = ?", ticket.code(),
                "Mở tài khoản theo lô · 3 khách · " + FILE_NAME));
        // Test 17: chi tiết tài khoản mở theo lô, lọc danh sách phiếu theo tài khoản, khách
        Map<String, Object> first = jdbcTemplate.queryForMap("SELECT a.id, a.customer_id FROM app.import_batch_row r"
                + " JOIN app.account a ON a.id = r.account_id WHERE r.import_batch_id = ? AND r.row_number = 2",
                batchId);
        mockMvc.perform(get("/api/accounts/" + first.get("id")).with(maker())).andExpect(status().isOk())
                .andExpect(jsonPath("$.openedByName").value(MAKER_NAME))
                .andExpect(jsonPath("$.openApprovedByName").value(CHECKER_NAME));
        mockMvc.perform(get("/api/tickets").param("accountId", String.valueOf(first.get("id"))).with(maker()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].code").value(ticket.code()));
        mockMvc.perform(get("/api/tickets").param("customerId", String.valueOf(first.get("customer_id")))
                        .with(maker()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].code").value(ticket.code()))
                .andExpect(jsonPath("$.items[0].batchRowCount").value(3));
    }

    @Test
    @DisplayName("Test 11: câu tạo tài khoản lỗi thì không có khách, tài khoản nào; phiếu vẫn Chờ duyệt, bước duyệt"
            + " còn; hết lỗi thì duyệt lại được")
    void failedAccountInsertRollsBackApproval() throws Exception {
        // Chuẩn bị: trigger làm câu INSERT tài khoản của chi nhánh này báo trùng khóa
        long batchId = uploadChecked(file(List.<Object[]>of(newRow(), newRow())));
        SubmittedTicket ticket = submitOk(batchId);
        String trigger = "import_it_fail_" + branchId;
        jdbcTemplate.execute("CREATE OR REPLACE FUNCTION public.import_it_fail_account() RETURNS trigger"
                + " LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'test' USING ERRCODE = 'unique_violation'; END $$");
        jdbcTemplate.execute("CREATE TRIGGER " + trigger + " BEFORE INSERT ON app.account FOR EACH ROW"
                + " WHEN (NEW.branch_id = " + branchId + ") EXECUTE FUNCTION public.import_it_fail_account()");
        MvcResult failed;
        try {
            // Chạy
            failed = mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker()).with(csrf()))
                    .andReturn();
        } finally {
            jdbcTemplate.execute("DROP TRIGGER " + trigger + " ON app.account");
        }

        // Kiểm tra kết quả
        assertEquals(409, failed.getResponse().getStatus());
        assertEquals("Có dòng vừa đổi, hãy bấm Duyệt lại", message(failed));
        assertEquals(0, count("SELECT count(*) FROM app.customer c JOIN app.import_batch_row r ON r.cccd = c.cccd"
                + " WHERE r.import_batch_id = ?", batchId));
        assertEquals(0, count("SELECT count(*) FROM app.account WHERE branch_id = ?", branchId));
        Map<String, Object> row = jdbcTemplate.queryForMap("SELECT status, reviewed_by, process_instance_id"
                + " FROM app.ticket WHERE id = ?", ticket.id());
        assertEquals("PENDING_APPROVAL", row.get("status"));
        assertNull(row.get("reviewed_by"));
        assertEquals(List.of("review"), runtimeService.getActiveActivityIds((String) row.get("process_instance_id")));
        assertEquals(2, count("SELECT count(*) FROM app.import_batch_row WHERE import_batch_id = ?"
                + " AND result = 'VALID'", batchId));
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
        assertEquals(2, count("SELECT count(*) FROM app.account WHERE branch_id = ?", branchId));
    }

    @Test
    @DisplayName("Test 12: có dòng hỏng lúc duyệt thì dòng đó Đã bỏ kèm lý do, phiếu Bị từ chối do Hệ thống, outbox"
            + " TICKET_REJECTED, quy trình về bước sửa, không tạo gì; API trả REJECTED")
    void brokenRowsReturnTicketToCreator() throws Exception {
        // Chuẩn bị: dòng 3 có khách vừa được tạo (như phiếu lẻ lọt qua đúng lúc), dòng 4 dùng loại tài khoản sắp xóa
        String removedType = "IX" + SEQUENCE.incrementAndGet();
        jdbcTemplate.update("INSERT INTO app.account_type (code, name, dormant_after_months) VALUES (?, 'Sắp xóa', 6)",
                removedType);
        Object[] takenRow = newRow();
        Object[] removedTypeRow = newRow();
        removedTypeRow[ImportColumns.ACCOUNT_TYPE_CODE] = removedType;
        long batchId = uploadChecked(file(List.<Object[]>of(newRow(), takenRow, removedTypeRow)));
        SubmittedTicket ticket = submitOk(batchId);
        createCustomer((String) takenRow[ImportColumns.CCCD]);
        jdbcTemplate.update("DELETE FROM app.account_type WHERE code = ?", removedType);

        // Chạy
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.message").value("Lô có 2 dòng hỏng, phiếu đã trả về người tạo"));

        // Kiểm tra kết quả
        String note = "Dòng 3: CCCD đã có hồ sơ khách hàng; Dòng 4: Mã loại tài khoản " + removedType
                + " không tồn tại";
        assertEquals("EXCLUDED", rowResult(batchId, 3));
        assertEquals("CCCD đã có hồ sơ khách hàng", rowReason(batchId, 3));
        assertEquals("EXCLUDED", rowResult(batchId, 4));
        assertEquals("VALID", rowResult(batchId, 2));
        Map<String, Object> row = jdbcTemplate.queryForMap("SELECT status, reviewed_by, reject_reason,"
                + " process_instance_id FROM app.ticket WHERE id = ?", ticket.id());
        assertEquals("REJECTED", row.get("status"));
        assertNull(row.get("reviewed_by"));
        assertEquals(note, row.get("reject_reason"));
        assertEquals(1, count("SELECT count(*) FROM app.ticket_history WHERE ticket_id = ? AND action = 'REJECTED'"
                + " AND actor_id IS NULL AND note = ?", ticket.id(), note));
        assertEquals(1, count("SELECT count(*) FROM app.outbox_event WHERE aggregate_id = ?"
                + " AND event_type = 'TICKET_REJECTED'", String.valueOf(ticket.id())));
        assertEquals(List.of("revise"), runtimeService.getActiveActivityIds((String) row.get("process_instance_id")));
        assertEquals(0, count("SELECT count(*) FROM app.account WHERE branch_id = ?", branchId));
        assertEquals(1, count("SELECT count(*) FROM app.customer c JOIN app.import_batch_row r ON r.cccd = c.cccd"
                + " WHERE r.import_batch_id = ?", batchId));
        assertEquals(1, count("SELECT count(*) FROM app.audit_log WHERE object_type = 'TICKET' AND action = 'APPROVE'"
                + " AND object_id = ? AND description = ?", ticket.code(),
                "Mở tài khoản theo lô · 3 khách · " + FILE_NAME + " · lô có 2 dòng hỏng, trả về người tạo"));
    }

    @Test
    @DisplayName("Test 13, QT-11: bỏ 2 dòng rồi gửi lại thì phiếu Chờ duyệt, lần gửi 2; phiếu Chờ duyệt thì 409; danh"
            + " sách rỗng được; bỏ hết thì 409; duyệt sau đó tạo đúng số tài khoản còn lại")
    void resubmitExcludesRows() throws Exception {
        // Chuẩn bị: phiếu 5 dòng bị từ chối
        long batchId = uploadChecked(file(List.<Object[]>of(newRow(), newRow(), newRow(), newRow(), newRow())));
        SubmittedTicket ticket = submitOk(batchId);
        reject(ticket.id());
        List<Long> rowIds = jdbcTemplate.queryForList("SELECT id FROM app.import_batch_row WHERE import_batch_id = ?"
                + " ORDER BY row_number", Long.class, batchId);

        // Chạy: bỏ dòng 3, 5
        resubmit(batchId, List.of(rowIds.get(1), rowIds.get(3))).andExpect(status().isNoContent());

        // Kiểm tra kết quả
        assertEquals("EXCLUDED", rowResult(batchId, 3));
        assertEquals("Người tạo bỏ khi gửi lại", rowReason(batchId, 3));
        assertEquals("EXCLUDED", rowResult(batchId, 5));
        Map<String, Object> row = jdbcTemplate.queryForMap("SELECT status, submit_count, reason, process_instance_id"
                + " FROM app.ticket WHERE id = ?", ticket.id());
        assertEquals("PENDING_APPROVAL", row.get("status"));
        assertEquals(2, row.get("submit_count"));
        assertEquals("Mở tài khoản theo lô: 3 khách từ file " + FILE_NAME, row.get("reason"));
        assertEquals(List.of("review"), runtimeService.getActiveActivityIds((String) row.get("process_instance_id")));
        assertEquals(1, count("SELECT count(*) FROM app.ticket_history WHERE ticket_id = ? AND action = 'RESUBMITTED'"
                + " AND note = 'Bỏ 2 dòng: 3, 5'", ticket.id()));
        assertEquals(1, count("SELECT count(*) FROM app.audit_log WHERE action = 'RESUBMIT' AND object_id = ?"
                + " AND description = ?", ticket.code(), "Mở tài khoản theo lô · 3 khách · " + FILE_NAME
                + " · bỏ 2 dòng"));
        // Phiếu đang Chờ duyệt thì không gửi lại được (QT-11); dòng đã bỏ không bỏ lại được
        resubmit(batchId, List.of()).andExpect(status().isConflict());
        reject(ticket.id());
        resubmit(batchId, List.of(rowIds.get(1))).andExpect(status().isBadRequest());
        resubmit(batchId, List.of(rowIds.get(0), rowIds.get(2), rowIds.get(4))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Không còn dòng nào trong phiếu, hãy hủy phiếu"));
        resubmit(batchId, List.of()).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker()).with(csrf()))
                .andExpect(status().isOk());
        assertEquals(3, count("SELECT count(*) FROM app.account WHERE branch_id = ?", branchId));
        assertEquals(2, count("SELECT count(*) FROM app.import_batch_row WHERE import_batch_id = ?"
                + " AND result = 'EXCLUDED'", batchId));
    }

    @Test
    @DisplayName("Test 14, QT-01, QT-04: người tạo phiếu lô tự duyệt thì 403; kiểm soát viên khác chi nhánh thì 403")
    void creatorAndOtherBranchCannotApprove() throws Exception {
        // Chuẩn bị
        long batchId = uploadChecked(file(List.<Object[]>of(newRow())));
        SubmittedTicket ticket = submitOk(batchId);
        RequestPostProcessor creatorAsChecker = oidcLogin().idToken(token -> token.subject(makerKeycloakId))
                .authorities(new SimpleGrantedAuthority("ROLE_MAKER"), new SimpleGrantedAuthority("ROLE_CHECKER"));
        String otherBranchChecker = UUID.randomUUID().toString();
        createEmployee(otherBranchChecker, "Kiểm Soát Viên Khác", createBranch());

        // Chạy, kiểm tra kết quả
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(creatorAsChecker).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checkerWithId(otherBranchChecker))
                .with(csrf())).andExpect(status().isForbidden());
        assertEquals(0, count("SELECT count(*) FROM app.account WHERE branch_id = ?", branchId));
    }

    @Test
    @DisplayName("Test 15: hủy phiếu lô thì không tạo gì; CCCD của lô dùng lại được ở lô mới")
    void cancelledBatchFreesCccds() throws Exception {
        // Chuẩn bị
        Object[] row = newRow();
        long batchId = uploadChecked(file(List.<Object[]>of(row)));
        SubmittedTicket ticket = submitOk(batchId);

        // Chạy
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/cancel").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Doanh nghiệp rút danh sách\"}").with(maker()).with(csrf()))
                .andExpect(status().isNoContent());
        long again = uploadChecked(file(List.<Object[]>of(copyOf(row))));

        // Kiểm tra kết quả
        assertEquals("CANCELLED", jdbcTemplate.queryForObject("SELECT status FROM app.ticket WHERE id = ?",
                String.class, ticket.id()));
        assertEquals(0, count("SELECT count(*) FROM app.customer WHERE cccd = ?", row[ImportColumns.CCCD]));
        assertEquals("VALID", rowResult(again, 2));
        assertEquals(1, count("SELECT count(*) FROM app.audit_log WHERE action = 'CANCEL' AND object_id = ?",
                ticket.code()));
    }

    @Test
    @DisplayName("Test 17: Chờ duyệt có tên file, số dòng, đơn vị đề nghị; lọc theo đơn vị đề nghị; màn sửa, PUT với"
            + " phiếu lô thì 400; customer-check với CCCD trong lô chưa xử lý xong là IN_BATCH")
    void ticketScreensKnowBatchTickets() throws Exception {
        // Chuẩn bị
        Object[] row = newRow();
        long batchId = uploadChecked(file(List.<Object[]>of(row, newRow())));
        SubmittedTicket ticket = submitOk(batchId);

        // Chạy, kiểm tra kết quả
        mockMvc.perform(get("/api/tickets/pending-review").param("code", ticket.code()).with(checker()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].batchFileName").value(FILE_NAME))
                .andExpect(jsonPath("$[0].batchRowCount").value(2))
                .andExpect(jsonPath("$[0].requestingUnit").value(UNIT));
        mockMvc.perform(get("/api/tickets").param("requestingUnit", "may việt").param("code", ticket.code())
                        .with(maker()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));
        mockMvc.perform(get("/api/tickets/" + ticket.id() + "/edit-data").with(maker()))
                .andExpect(status().isBadRequest());
        MockMultipartFile data = new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE,
                "{\"reason\": \"Sửa phiếu lô\", \"confirmed\": true}".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/tickets/" + ticket.id()).file(data).with(request -> {
            request.setMethod("PUT");
            return request;
        }).with(maker()).with(csrf())).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/tickets/customer-check").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cccd\": \"" + row[ImportColumns.CCCD] + "\"}").with(maker()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("IN_BATCH"))
                .andExpect(jsonPath("$.ticketCode").value(ticket.code()));
        mockMvc.perform(get("/api/tickets/" + ticket.id()).with(maker())).andExpect(status().isOk())
                .andExpect(jsonPath("$.importBatchId").value(batchId))
                .andExpect(jsonPath("$.canResubmitBatch").value(false));
    }

    @Test
    @DisplayName("Test 18: lô đang kiểm tra khi app khởi động lại thì sang Lỗi kiểm tra kèm lý do")
    void restartFailsCheckingBatches() {
        // Chuẩn bị: lô Đang kiểm tra còn lại từ lần chạy trước
        long batchId = jdbcTemplate.queryForObject("INSERT INTO app.import_batch (file_name, storage_key, status,"
                + " total_rows, valid_rows, error_rows, created_by) VALUES (?, ?, 'CHECKING', 10, 0, 0, ?)"
                + " RETURNING id", Long.class, FILE_NAME, UUID.randomUUID().toString(), makerId);

        // Chạy: bước chạy lúc khởi động của app
        importBatchRecovery.run(null);

        // Kiểm tra kết quả
        Map<String, Object> batch = jdbcTemplate.queryForMap("SELECT status, failure_reason FROM app.import_batch"
                + " WHERE id = ?", batchId);
        assertEquals("FAILED", batch.get("status"));
        assertEquals(ImportBatchRecovery.INTERRUPTED, batch.get("failure_reason"));
    }

    @Test
    @DisplayName("Test 19: lô 1.000 dòng kiểm tra xong, gửi, duyệt xong (không đặt ngưỡng thời gian)")
    void thousandRowBatch() throws Exception {
        // Chuẩn bị
        List<Object[]> rows = new ArrayList<>();
        for (int index = 0; index < ImportFileReader.MAX_ROWS; index++) {
            rows.add(newRow());
        }

        // Chạy
        long batchId = uploadChecked(file(rows));
        SubmittedTicket ticket = submitOk(batchId);
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        // Kiểm tra kết quả
        assertEquals(1000, count("SELECT count(*) FROM app.account WHERE branch_id = ?", branchId));
        assertEquals(1000, count("SELECT count(*) FROM app.import_batch_row WHERE import_batch_id = ?"
                + " AND result = 'CREATED'", batchId));
    }

    /** Id và mã của phiếu lô vừa tạo khi gửi lô. */
    private record SubmittedTicket(long id, String code) {
    }

    private long uploadChecked(byte[] content) throws Exception {
        MvcResult result = mockMvc.perform(multipart("/api/imports").file(xlsx(content)).with(maker()).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn();
        long batchId = ((Number) JsonPath.read(body(result), "$.id")).longValue();
        waitUntilChecked(batchId);
        return batchId;
    }

    /** Kiểm tra từng dòng chạy ở luồng nền: hỏi lại trạng thái mỗi 0,2 giây, quá 60 giây thì test đỏ. */
    private void waitUntilChecked(long batchId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + MAX_WAIT_MILLIS;
        while ("CHECKING".equals(batchStatus(batchId))) {
            if (System.currentTimeMillis() > deadline) {
                fail("Hết " + MAX_WAIT_MILLIS / 1000 + " giây mà lô " + batchId + " chưa kiểm tra xong");
            }
            Thread.sleep(200);
        }
        assertEquals("CHECKED", batchStatus(batchId));
    }

    private SubmittedTicket submitOk(long batchId) throws Exception {
        MvcResult result = submit(batchId, maker());
        assertEquals(200, result.getResponse().getStatus(), body(result));
        return new SubmittedTicket(((Number) JsonPath.read(body(result), "$.ticketId")).longValue(),
                JsonPath.read(body(result), "$.ticketCode"));
    }

    private MvcResult submit(long batchId, RequestPostProcessor user) throws Exception {
        return mockMvc.perform(post("/api/imports/" + batchId + "/submit").contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestingUnit\": \"  " + UNIT + " \"}").with(user).with(csrf())).andReturn();
    }

    /** Giao dịch viên gửi 2 lô cùng lúc từ 2 thread. */
    private List<MvcResult> submitTogether(long first, long second) throws Exception {
        CountDownLatch startSignal = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (long batchId : List.of(first, second)) {
                Callable<MvcResult> request = () -> {
                    startSignal.await();
                    return submit(batchId, maker());
                };
                futures.add(executor.submit(request));
            }
            startSignal.countDown();
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            executor.shutdown();
        }
    }

    /**
     * Gửi một lô 2 lần từ 2 thread. Test giữ khóa dòng lô cho tới khi cả 2 request cùng đứng chờ khóa đó rồi mới nhả,
     * nên lần nào chạy 2 request cũng chạm nhau, không phụ thuộc máy nhanh hay chậm.
     */
    private List<MvcResult> submitTwiceWhileLocked(long batchId) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try (Connection lockHolder = jdbcTemplate.getDataSource().getConnection();
                Statement statement = lockHolder.createStatement()) {
            lockHolder.setAutoCommit(false);
            statement.execute("SELECT id FROM app.import_batch WHERE id = " + batchId + " FOR UPDATE");
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (int time = 1; time <= 2; time++) {
                futures.add(executor.submit(() -> submit(batchId, maker())));
            }
            waitForBlockedRequests(2);
            lockHolder.commit();
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            executor.shutdown();
        }
    }

    /** Chờ tới khi có đủ số kết nối đang đứng chờ khóa của Postgres. */
    private void waitForBlockedRequests(int expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + MAX_WAIT_MILLIS;
        while (count("SELECT count(*) FROM pg_locks WHERE NOT granted") < expected) {
            if (System.currentTimeMillis() > deadline) {
                fail("Hết " + MAX_WAIT_MILLIS / 1000 + " giây mà chưa đủ " + expected + " request đứng chờ khóa");
            }
            Thread.sleep(50);
        }
    }

    private ResultActions resubmit(long batchId, List<Long> rowIds)
            throws Exception {
        StringBuilder ids = new StringBuilder();
        for (Long rowId : rowIds) {
            if (!ids.isEmpty()) {
                ids.append(", ");
            }
            ids.append(rowId);
        }
        return mockMvc.perform(post("/api/imports/" + batchId + "/resubmit").contentType(MediaType.APPLICATION_JSON)
                .content("{\"excludedRowIds\": [" + ids + "]}").with(maker()).with(csrf()));
    }

    private void reject(long ticketId) throws Exception {
        mockMvc.perform(post("/api/tickets/" + ticketId + "/reject").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Danh sách thiếu chữ ký của doanh nghiệp\"}").with(checker())
                        .with(csrf()))
                .andExpect(status().isNoContent());
    }

    private byte[] file(List<Object[]> rows) {
        ImportTestFiles builder = ImportTestFiles.withHeaders();
        for (Object[] row : rows) {
            builder.row(row);
        }
        return builder.build();
    }

    private MockMultipartFile xlsx(byte[] content) {
        return new MockMultipartFile("file", FILE_NAME, ImportBatchService.XLSX_CONTENT_TYPE, content);
    }

    /** Một dòng hợp lệ với CCCD mới và loại tài khoản của test này. */
    private Object[] newRow() {
        int number = SEQUENCE.incrementAndGet();
        Object[] row = ImportTestFiles.validRow("Khách Lô " + number, "0996" + String.format("%08d", number));
        row[ImportColumns.ACCOUNT_TYPE_CODE] = accountTypeCode;
        return row;
    }

    private Object[] copyOf(Object[] row) {
        return row.clone();
    }

    private String batchStatus(long batchId) {
        return jdbcTemplate.queryForObject("SELECT status FROM app.import_batch WHERE id = ?", String.class, batchId);
    }

    private String rowResult(long batchId, int rowNumber) {
        return jdbcTemplate.queryForObject("SELECT result FROM app.import_batch_row WHERE import_batch_id = ?"
                + " AND row_number = ?", String.class, batchId, rowNumber);
    }

    private String rowReason(long batchId, int rowNumber) {
        return jdbcTemplate.queryForObject("SELECT error_reason FROM app.import_batch_row WHERE import_batch_id = ?"
                + " AND row_number = ?", String.class, batchId, rowNumber);
    }

    private boolean cached(String cacheName) {
        return Boolean.TRUE.equals(redis.hasKey(cacheName + "::all"));
    }

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String message(MvcResult result) throws Exception {
        return JsonPath.read(body(result), "$.message");
    }

    private RequestPostProcessor maker() {
        return makerWithId(makerKeycloakId);
    }

    private RequestPostProcessor makerWithId(String keycloakId) {
        return oidcLogin().idToken(token -> token.subject(keycloakId))
                .authorities(new SimpleGrantedAuthority("ROLE_MAKER"));
    }

    private RequestPostProcessor checker() {
        return checkerWithId(checkerKeycloakId);
    }

    private RequestPostProcessor checkerWithId(String keycloakId) {
        return oidcLogin().idToken(token -> token.subject(keycloakId))
                .authorities(new SimpleGrantedAuthority("ROLE_CHECKER"));
    }

    private long createBranch() {
        int number = SEQUENCE.incrementAndGet();
        return jdbcTemplate.queryForObject("INSERT INTO app.branch (code, name, address, phone)"
                + " VALUES (?, ?, 'Địa chỉ giả', '0280000000') RETURNING id", Long.class, "IB" + number,
                "Chi nhánh lô " + number);
    }

    private String newEmployee(long employeeBranchId) {
        String keycloakId = UUID.randomUUID().toString();
        createEmployee(keycloakId, "Nhân Viên Khác", employeeBranchId);
        return keycloakId;
    }

    private long createEmployee(String keycloakId, String fullName, long employeeBranchId) {
        return jdbcTemplate.queryForObject("INSERT INTO app.employee (keycloak_id, email, full_name, branch_id, status)"
                + " VALUES (CAST(? AS uuid), ?, ?, ?, 'ACTIVE') RETURNING id", Long.class, keycloakId,
                "nvlo" + SEQUENCE.incrementAndGet() + "@nhdemo.local", fullName, employeeBranchId);
    }

    private void createCustomer(String cccd) {
        jdbcTemplate.update("INSERT INTO app.customer (cccd, full_name, date_of_birth, id_issue_date, id_issue_place,"
                + " phone, email, address, branch_id) VALUES (?, 'Khách Phiếu Lẻ', '1990-01-01', '2021-01-01',"
                + " 'Nơi cấp giả', '0900000001', 'khach.le@nhdemo.local', 'Địa chỉ giả', ?)", cccd, branchId);
    }

    private int count(String sql, Object... arguments) {
        return jdbcTemplate.queryForObject(sql, Integer.class, arguments);
    }

    private void createBucketIfMissing() {
        try {
            s3Client.headBucket(builder -> builder.bucket(BUCKET));
        } catch (NoSuchBucketException missing) {
            s3Client.createBucket(builder -> builder.bucket(BUCKET));
        }
    }
}
