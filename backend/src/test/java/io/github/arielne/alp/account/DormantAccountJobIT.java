package io.github.arielne.alp.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.arielne.alp.PostgresTestcontainersConfiguration;
import io.github.arielne.alp.RedisTestcontainersConfiguration;
import java.time.OffsetDateTime;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Test chậm cho job chuyển Ngủ đông (CN-25, QT-02, spec khách hàng tài khoản mục 11.5). Postgres của Testcontainers
 * không có pg_cron nên test gọi thẳng Stored Procedure app.mark_dormant_accounts, truyền giờ chạy cố định (N2).
 * Giờ chạy chính là 0 giờ ngày 11/12/2026 giờ Việt Nam, tức 17 giờ GMT ngày 10/12: đúng lúc lịch 0 17 * * * chạy.
 * Test tự thêm dữ liệu riêng (số tài khoản bắt đầu bằng 1098) và tự rollback sau khi chạy.
 */
@SpringBootTest
@Import({PostgresTestcontainersConfiguration.class, RedisTestcontainersConfiguration.class})
@Transactional
class DormantAccountJobIT {

    private static final OffsetDateTime MIDNIGHT_IN_VIETNAM = OffsetDateTime.parse("2026-12-10T17:00:00Z");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long branchId;
    private Long customerId;
    private Long makerId;
    private Long twelveMonthType;

    @BeforeEach
    void insertBranchCustomerAndMaker() {
        // Chuẩn bị chung: 1 chi nhánh, 1 loại tài khoản 12 tháng, 1 khách, 1 giao dịch viên để tạo phiếu
        branchId = jdbcTemplate.queryForObject(
                "INSERT INTO app.branch (code, name, address, phone)"
                        + " VALUES ('ZZ-ND', 'Chi nhánh Thử', 'Địa chỉ thử', '02800000000') RETURNING id", Long.class);
        twelveMonthType = insertAccountType("ZZ12", 12);
        customerId = jdbcTemplate.queryForObject(
                "INSERT INTO app.customer (cccd, full_name, date_of_birth, id_issue_date, id_issue_place, phone,"
                        + " email, address, branch_id)"
                        + " VALUES ('099000000098', 'Phạm Văn Thử', DATE '1990-01-01', DATE '2022-01-01',"
                        + " 'Nơi cấp thử', '0900000098', 'khach.thu@nhdemo.local', 'Địa chỉ thử', ?) RETURNING id",
                Long.class, branchId);
        makerId = jdbcTemplate.queryForObject(
                "INSERT INTO app.employee (keycloak_id, email, full_name, branch_id, status)"
                        + " VALUES (CAST('0a1b2c3d-0000-4000-8000-0000000000d1' AS uuid), 'gdv.ngudong@nhdemo.local',"
                        + " 'Giao Dịch Viên Thử', ?, 'ACTIVE') RETURNING id", Long.class, branchId);
    }

    @Test
    @DisplayName("Tài khoản quá hạn sang Ngủ đông, có 1 dòng lịch sử và 1 dòng audit của Hệ thống")
    void movesOverdueAccountToDormant() {
        // Chuẩn bị: giao dịch gần nhất cách giờ chạy hơn 12 tháng
        Long account = insertAccount("1098000001", twelveMonthType, "ACTIVE", "2025-10-01");

        // Chạy
        runJobAt(MIDNIGHT_IN_VIETNAM);

        // Kiểm tra kết quả: lịch sử và audit không có phiếu, không có người làm
        assertEquals("DORMANT", statusOf(account));
        Map<String, Object> history = jdbcTemplate.queryForMap(
                "SELECT from_status, to_status, ticket_id, changed_by FROM app.account_status_history"
                        + " WHERE account_id = ?", account);
        assertEquals("ACTIVE", history.get("from_status"));
        assertEquals("DORMANT", history.get("to_status"));
        assertNull(history.get("ticket_id"));
        assertNull(history.get("changed_by"));
        Map<String, Object> audit = jdbcTemplate.queryForMap(
                "SELECT employee_id, action, object_type, description, ip_address, request_id FROM app.audit_log"
                        + " WHERE object_id = '1098000001'");
        assertNull(audit.get("employee_id"));
        assertEquals("CHANGE_STATUS", audit.get("action"));
        assertEquals("ACCOUNT", audit.get("object_type"));
        assertEquals("Hoạt động → Ngủ đông · Không phát sinh giao dịch trong 12 tháng", audit.get("description"));
        assertNull(audit.get("ip_address"));
        assertNull(audit.get("request_id"));
    }

    @Test
    @DisplayName("Đúng ngày tròn 12 tháng thì chuyển; còn 1 ngày nữa mới tròn thì giữ Hoạt động, không ghi gì (N1)")
    void movesOnTheExactDayButNotTheDayBefore() {
        // Chuẩn bị: giờ chạy rơi vào ngày 11/12/2026 theo giờ Việt Nam
        Long dueToday = insertAccount("1098000002", twelveMonthType, "ACTIVE", "2025-12-11");
        Long dueTomorrow = insertAccount("1098000003", twelveMonthType, "ACTIVE", "2025-12-12");

        // Chạy
        runJobAt(MIDNIGHT_IN_VIETNAM);

        // Kiểm tra kết quả
        assertEquals("DORMANT", statusOf(dueToday));
        assertEquals("ACTIVE", statusOf(dueTomorrow));
        assertEquals(0, historyCountOf(dueTomorrow));
        assertEquals(0, auditCountOf("1098000003"));
    }

    @Test
    @DisplayName("Có phiếu Chờ duyệt thì bỏ qua; có phiếu Bị từ chối thì vẫn chuyển (D7)")
    void skipsAccountWithPendingTicketButNotWithRejectedTicket() {
        // Chuẩn bị: 2 tài khoản cùng quá hạn, mỗi tài khoản một phiếu Phong tỏa đang mở
        Long withPendingTicket = insertAccount("1098000004", twelveMonthType, "ACTIVE", "2025-01-01");
        Long withRejectedTicket = insertAccount("1098000005", twelveMonthType, "ACTIVE", "2025-01-01");
        insertTicket("PYC-2098-0001", withPendingTicket, "PENDING_APPROVAL");
        insertTicket("PYC-2098-0002", withRejectedTicket, "REJECTED");

        // Chạy
        runJobAt(MIDNIGHT_IN_VIETNAM);

        // Kiểm tra kết quả
        assertEquals("ACTIVE", statusOf(withPendingTicket));
        assertEquals(0, historyCountOf(withPendingTicket));
        assertEquals("DORMANT", statusOf(withRejectedTicket));
        assertEquals(1, historyCountOf(withRejectedTicket));
    }

    @Test
    @DisplayName("Chỉ xét tài khoản Hoạt động: tài khoản Phong tỏa đã quá hạn giữ nguyên")
    void ignoresBlockedAccount() {
        // Chuẩn bị
        Long blocked = insertAccount("1098000006", twelveMonthType, "BLOCKED", "2024-01-01");

        // Chạy
        runJobAt(MIDNIGHT_IN_VIETNAM);

        // Kiểm tra kết quả
        assertEquals("BLOCKED", statusOf(blocked));
        assertEquals(0, historyCountOf(blocked));
        assertEquals(0, auditCountOf("1098000006"));
    }

    @Test
    @DisplayName("Số tháng theo từng loại tài khoản: cùng ngày giao dịch, loại 6 tháng bị chuyển, loại 24 tháng chưa")
    void usesMonthsOfEachAccountType() {
        // Chuẩn bị: giao dịch gần nhất cách giờ chạy 6 tháng 10 ngày
        Long sixMonthAccount = insertAccount("1098000007", insertAccountType("ZZ6", 6), "ACTIVE", "2026-06-01");
        Long twentyFourMonthAccount = insertAccount("1098000008", insertAccountType("ZZ24", 24), "ACTIVE",
                "2026-06-01");

        // Chạy
        runJobAt(MIDNIGHT_IN_VIETNAM);

        // Kiểm tra kết quả: mô tả audit ghi đúng số tháng của loại
        assertEquals("DORMANT", statusOf(sixMonthAccount));
        assertEquals("ACTIVE", statusOf(twentyFourMonthAccount));
        String description = jdbcTemplate.queryForObject(
                "SELECT description FROM app.audit_log WHERE object_id = '1098000007'", String.class);
        assertEquals("Hoạt động → Ngủ đông · Không phát sinh giao dịch trong 6 tháng", description);
    }

    @Test
    @DisplayName("Ngày tính theo giờ Việt Nam: 23:59:59 ngày 10/12 chưa chuyển, 0 giờ ngày 11/12 thì chuyển")
    void countsDaysInVietnamTime() {
        // Chuẩn bị: tròn 12 tháng vào ngày 11/12/2026
        Long account = insertAccount("1098000009", twelveMonthType, "ACTIVE", "2025-12-11");

        // Chạy: 16:59:59 GMT là 23:59:59 ngày 10/12 giờ Việt Nam; lấy ngày theo GMT thì cả 2 lần đều là 10/12
        runJobAt(OffsetDateTime.parse("2026-12-10T16:59:59Z"));
        String statusBeforeMidnight = statusOf(account);
        runJobAt(MIDNIGHT_IN_VIETNAM);

        // Kiểm tra kết quả
        assertEquals("ACTIVE", statusBeforeMidnight);
        assertEquals("DORMANT", statusOf(account));
    }

    @Test
    @DisplayName("Chạy 2 lần trong cùng ngày: lần 2 không thêm dòng lịch sử, không thêm dòng audit")
    void secondRunOnTheSameDayAddsNothing() {
        // Chuẩn bị
        Long account = insertAccount("1098000010", twelveMonthType, "ACTIVE", "2025-01-01");

        // Chạy
        runJobAt(MIDNIGHT_IN_VIETNAM);
        runJobAt(MIDNIGHT_IN_VIETNAM.plusHours(1));

        // Kiểm tra kết quả
        assertEquals(1, historyCountOf(account));
        assertEquals(1, auditCountOf("1098000010"));
    }

    /** Gọi procedure như pg_cron, nhưng truyền giờ chạy thay cho now(). */
    private void runJobAt(OffsetDateTime runAt) {
        jdbcTemplate.update("CALL app.mark_dormant_accounts(CAST(? AS timestamptz))", runAt);
    }

    private Long insertAccountType(String code, int dormantAfterMonths) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO app.account_type (code, name, dormant_after_months) VALUES (?, 'Loại thử', ?)"
                        + " RETURNING id", Long.class, code, dormantAfterMonths);
    }

    /** lastTransactionDate: ngày giao dịch gần nhất, job đếm số tháng từ ngày này. */
    private Long insertAccount(String accountNumber, Long accountTypeId, String status, String lastTransactionDate) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO app.account (account_number, customer_id, account_type_id, branch_id, status, opened_at,"
                        + " last_transaction_at) VALUES (?, ?, ?, ?, ?, DATE '2023-01-10', CAST(? AS date))"
                        + " RETURNING id",
                Long.class, accountNumber, customerId, accountTypeId, branchId, status, lastTransactionDate);
    }

    private void insertTicket(String code, Long accountId, String status) {
        jdbcTemplate.update(
                "INSERT INTO app.ticket (code, type, status, account_id, branch_id, created_by, reason, submit_count,"
                        + " process_instance_id) VALUES (?, 'PHONG_TOA', ?, ?, ?, ?, 'Lý do thử', 1, 'quy-trinh-thu')",
                code, status, accountId, branchId, makerId);
    }

    private String statusOf(Long accountId) {
        return jdbcTemplate.queryForObject("SELECT status FROM app.account WHERE id = ?", String.class, accountId);
    }

    private int historyCountOf(Long accountId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM app.account_status_history WHERE account_id = ?", Integer.class, accountId);
    }

    private int auditCountOf(String accountNumber) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM app.audit_log WHERE object_type = 'ACCOUNT' AND object_id = ?", Integer.class,
                accountNumber);
    }
}