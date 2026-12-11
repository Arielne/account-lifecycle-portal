package io.github.arielne.alp.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.arielne.alp.PostgresTestcontainersConfiguration;
import io.github.arielne.alp.RedisTestcontainersConfiguration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/**
 * Test chậm cho màn Tổng quan (CN-06, spec Tổng quan mục 8, test 5 đến 10): 3 Function của V17 và các câu danh sách
 * chạy thật trên Postgres của Testcontainers; 2 API gọi qua MockMvc. Mỗi test tự thêm chi nhánh, nhân viên, khách,
 * tài khoản, phiếu bằng JdbcTemplate (dữ liệu giả, CCCD 0995..., QT-12) và chạy trong 1 transaction được hoàn lại
 * sau test. now() của Postgres cố định trong transaction đó, nên "gửi cách đây 24 giờ 1 phút" là đúng 24 giờ 1 phút.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, RedisTestcontainersConfiguration.class})
@Transactional
class DashboardIT {

    private static final AtomicInteger SEQUENCE = new AtomicInteger(9600);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DashboardMapper dashboardMapper;

    private long branchId;
    private long otherBranchId;
    private long accountTypeId;
    private String checkerKeycloakId;
    private long checkerId;
    private String makerKeycloakId;
    private long makerId;

    @BeforeEach
    void setUp() {
        branchId = createBranch();
        otherBranchId = createBranch();
        accountTypeId = jdbcTemplate.queryForObject("INSERT INTO app.account_type (code, name, dormant_after_months)"
                + " VALUES (?, 'Loại test', 12) RETURNING id", Long.class, "TQ" + SEQUENCE.incrementAndGet());
        checkerKeycloakId = UUID.randomUUID().toString();
        checkerId = createEmployee(checkerKeycloakId, "Kiểm Soát Viên Tổng Quan", branchId);
        makerKeycloakId = UUID.randomUUID().toString();
        makerId = createEmployee(makerKeycloakId, "Giao Dịch Viên Tổng Quan", branchId);
    }

    @Test
    @DisplayName("QT-01, QT-04: số phiếu chờ duyệt bỏ phiếu chi nhánh khác, phiếu người xem tạo, phiếu không còn Chờ"
            + " duyệt; quá 24 giờ là hơn hẳn 24 giờ; không có phiếu nào thì 1 dòng 0, 0")
    void reviewCountsFollowRulesOfPendingScreen() {
        // Chuẩn bị. Mỗi câu chỉ gọi một lần sau khi thêm dữ liệu: trong cùng transaction, MyBatis nhớ kết quả của câu
        // giống hệt đã chạy (local cache), mà dữ liệu thêm bằng JdbcTemplate không làm MyBatis xóa phần nhớ đó.
        long emptyBranchId = createBranch();
        long otherMakerId = createEmployee(UUID.randomUUID().toString(), "Người Chi Nhánh Khác", otherBranchId);
        createPendingTicket(makerId, branchId, "24 hours 1 minute");
        createPendingTicket(makerId, branchId, "23 hours 59 minutes");
        createPendingTicket(checkerId, branchId, "30 hours");
        createPendingTicket(otherMakerId, otherBranchId, "30 hours");
        long rejectedId = createPendingTicket(makerId, branchId, "30 hours");
        jdbcTemplate.update("UPDATE app.ticket SET status = 'REJECTED' WHERE id = ?", rejectedId);

        // Chạy
        DashboardReviewCounts counts = dashboardMapper.countReview(branchId, checkerId);
        DashboardReviewCounts empty = dashboardMapper.countReview(emptyBranchId, checkerId);

        // Kiểm tra kết quả
        assertEquals(0, empty.getPendingCount());
        assertEquals(0, empty.getOverdueCount());
        assertEquals(2, counts.getPendingCount());
        assertEquals(1, counts.getOverdueCount());
    }

    @Test
    @DisplayName("E10: số phiếu chờ duyệt của Tổng quan bằng số của badge menu Chờ duyệt trên cùng dữ liệu")
    void pendingReviewCountsMatchMenuBadge() throws Exception {
        // Chuẩn bị
        createPendingTicket(makerId, branchId, "26 hours");
        createPendingTicket(makerId, branchId, "2 hours");
        createPendingTicket(makerId, branchId, "10 minutes");

        // Chạy
        String dashboard = getJson("/api/dashboard/pending-review", checker());
        String badge = getJson("/api/tickets/pending-review/summary", checker());

        // Kiểm tra kết quả
        assertEquals(3, (int) JsonPath.read(dashboard, "$.pendingCount"));
        assertEquals((int) JsonPath.read(badge, "$.pendingCount"), (int) JsonPath.read(dashboard, "$.pendingCount"));
        assertEquals((int) JsonPath.read(badge, "$.overdueCount"), (int) JsonPath.read(dashboard, "$.overdueCount"));
    }

    @Test
    @DisplayName("E6: danh sách phiếu chờ duyệt tối đa 5 dòng mỗi phần, gửi sớm nhất ở trên, xếp theo lần gửi gần"
            + " nhất; phiếu lô không gắn tài khoản vẫn có, không có số tài khoản và họ tên")
    void pendingReviewListsAreCappedAndOrdered() throws Exception {
        // Chuẩn bị: 6 phiếu quá 24 giờ, 3 phiếu chưa quá (1 phiếu lô, 1 phiếu tạo từ lâu nhưng vừa gửi lại)
        List<Long> overdueIds = new ArrayList<>();
        for (int hours = 31; hours >= 26; hours--) {
            overdueIds.add(createPendingTicket(makerId, branchId, hours + " hours"));
        }
        long threeHoursId = createPendingTicket(makerId, branchId, "3 hours");
        long batchId = createBatchTicket(makerId, branchId, "2 hours");
        long resubmittedId = createPendingTicket(makerId, branchId, "1 hour");
        jdbcTemplate.update("UPDATE app.ticket SET created_at = now() - interval '5 days', submit_count = 2"
                + " WHERE id = ?", resubmittedId);

        // Chạy
        String json = getJson("/api/dashboard/pending-review", checker());

        // Kiểm tra kết quả
        assertEquals(9, (int) JsonPath.read(json, "$.pendingCount"));
        assertEquals(6, (int) JsonPath.read(json, "$.overdueCount"));
        assertEquals(toInts(overdueIds.subList(0, 5)), JsonPath.read(json, "$.overdueTickets[*].id"));
        assertEquals(List.of(toInt(threeHoursId), toInt(batchId), toInt(resubmittedId)),
                JsonPath.read(json, "$.otherTickets[*].id"));
        assertNull(JsonPath.read(json, "$.otherTickets[1].accountNumber"));
        assertNull(JsonPath.read(json, "$.otherTickets[1].customerName"));
        assertEquals("Giao Dịch Viên Tổng Quan", JsonPath.read(json, "$.otherTickets[0].createdByName"));
    }

    @Test
    @DisplayName("Phiếu của tôi: chỉ phiếu người xem tạo; phiếu bị từ chối có lý do, người từ chối, bị từ chối sớm"
            + " nhất ở trên; phiếu chờ có cờ quá 24 giờ")
    void myTicketsShowRejectedAndWaitingTicketsOfViewer() throws Exception {
        // Chuẩn bị
        long laterRejectedId = createRejectedTicket(makerId, "1 hour", "Thiếu chữ ký");
        long earlierRejectedId = createRejectedTicket(makerId, "3 hours", "Ảnh CCCD mờ");
        long otherMakerId = createEmployee(UUID.randomUUID().toString(), "Người Khác Cùng Chi Nhánh", branchId);
        createRejectedTicket(otherMakerId, "2 hours", "Không phải phiếu của người xem");
        long overdueWaitingId = createPendingTicket(makerId, branchId, "30 hours");
        long freshWaitingId = createPendingTicket(makerId, branchId, "1 hour");

        // Chạy
        String json = getJson("/api/dashboard/my-tickets", maker());

        // Kiểm tra kết quả
        assertEquals(2, (int) JsonPath.read(json, "$.rejectedCount"));
        assertEquals(List.of(toInt(earlierRejectedId), toInt(laterRejectedId)),
                JsonPath.read(json, "$.rejectedTickets[*].id"));
        assertEquals("Ảnh CCCD mờ", JsonPath.read(json, "$.rejectedTickets[0].rejectReason"));
        assertEquals("Kiểm Soát Viên Tổng Quan", JsonPath.read(json, "$.rejectedTickets[0].reviewedByName"));
        assertEquals(2, (int) JsonPath.read(json, "$.waitingCount"));
        assertEquals(List.of(toInt(overdueWaitingId), toInt(freshWaitingId)),
                JsonPath.read(json, "$.waitingTickets[*].id"));
        assertTrue((boolean) JsonPath.read(json, "$.waitingTickets[0].overdue"));
        assertFalse((boolean) JsonPath.read(json, "$.waitingTickets[1].overdue"));
    }

    @Test
    @DisplayName("E5: Xong gần đây chỉ có phiếu Đã duyệt, Hoàn tất của người xem, duyệt gần nhất ở trên, tối đa 5,"
            + " không có phiếu Đã hủy")
    void recentDoneTicketsAreLatestFiveApprovedOrCompleted() throws Exception {
        // Chuẩn bị: 7 phiếu đã có kết quả, duyệt cách đây 1 đến 7 giờ, và 1 phiếu Đã hủy
        List<Long> doneIds = new ArrayList<>();
        for (int hours = 1; hours <= 7; hours++) {
            String status = hours % 2 == 0 ? "COMPLETED" : "APPROVED";
            doneIds.add(createReviewedTicket(makerId, status, hours + " hours", null));
        }
        long cancelledId = createPendingTicket(makerId, branchId, "20 minutes");
        jdbcTemplate.update("UPDATE app.ticket SET status = 'CANCELLED' WHERE id = ?", cancelledId);

        // Chạy
        String json = getJson("/api/dashboard/my-tickets", maker());

        // Kiểm tra kết quả
        assertEquals(toInts(doneIds.subList(0, 5)), JsonPath.read(json, "$.recentDoneTickets[*].id"));
        assertEquals(List.of("APPROVED", "COMPLETED", "APPROVED", "COMPLETED", "APPROVED"),
                JsonPath.read(json, "$.recentDoneTickets[*].status"));
    }

    @Test
    @DisplayName("Số tài khoản theo trạng thái luôn đủ 5 dòng đúng thứ tự; trạng thái không có tài khoản nào ra 0")
    void accountStatusCountsAlwaysHaveFiveRows() {
        // Chuẩn bị: trong transaction của test, mọi tài khoản sang Hoạt động nên 4 trạng thái kia chắc chắn là 0
        createAccount(createCustomer(branchId), branchId, "DORMANT");
        jdbcTemplate.update("UPDATE app.account SET status = 'ACTIVE'");
        int accountCount = count("SELECT count(*) FROM app.account");

        // Chạy
        List<DashboardAccountStatusCount> counts = dashboardMapper.countAccountsByStatus();

        // Kiểm tra kết quả
        List<String> statuses = new ArrayList<>();
        List<Long> numbers = new ArrayList<>();
        for (DashboardAccountStatusCount statusCount : counts) {
            statuses.add(statusCount.getStatus());
            numbers.add(statusCount.getCount());
        }
        assertEquals(List.of("PENDING_OPEN", "ACTIVE", "BLOCKED", "DORMANT", "CLOSED"), statuses);
        assertEquals(List.of(0L, (long) accountCount, 0L, 0L, 0L), numbers);
    }

    @Test
    @DisplayName("E2: số tài khoản theo trạng thái đếm cả tài khoản của chi nhánh khác")
    void accountStatusCountsIncludeEveryBranch() throws Exception {
        // Chuẩn bị: đếm trước bằng JdbcTemplate, vì gọi API 2 lần trong cùng transaction thì lần sau MyBatis trả lại
        // kết quả lần đầu (local cache)
        int dormantBefore = count("SELECT count(*) FROM app.account WHERE status = 'DORMANT'");
        createAccount(createCustomer(branchId), branchId, "DORMANT");
        createAccount(createCustomer(otherBranchId), otherBranchId, "DORMANT");

        // Chạy
        String json = getJson("/api/dashboard/account-status", checker());

        // Kiểm tra kết quả
        assertEquals(dormantBefore + 2, countDormant(json));
    }

    @Test
    @DisplayName("QT-01: người giữ cả 2 role tạo phiếu thì phiếu đó ở Phiếu của tôi, không ở danh sách chờ mình duyệt")
    void ownTicketOfMakerCheckerIsNotInPendingReview() throws Exception {
        // Chuẩn bị
        String bothKeycloakId = UUID.randomUUID().toString();
        long bothId = createEmployee(bothKeycloakId, "Người Giữ Hai Role", branchId);
        long ownTicketId = createPendingTicket(bothId, branchId, "2 hours");
        long otherTicketId = createPendingTicket(makerId, branchId, "3 hours");
        RequestPostProcessor both = oidcLogin().idToken(token -> token.subject(bothKeycloakId))
                .authorities(new SimpleGrantedAuthority("ROLE_MAKER"), new SimpleGrantedAuthority("ROLE_CHECKER"));

        // Chạy
        String mine = getJson("/api/dashboard/my-tickets", both);
        String pending = getJson("/api/dashboard/pending-review", both);

        // Kiểm tra kết quả
        assertEquals(List.of(toInt(ownTicketId)), JsonPath.read(mine, "$.waitingTickets[*].id"));
        assertEquals(1, (int) JsonPath.read(pending, "$.pendingCount"));
        assertEquals(List.of(toInt(otherTicketId)), JsonPath.read(pending, "$.otherTickets[*].id"));
    }

    private String getJson(String path, RequestPostProcessor login) throws Exception {
        return mockMvc.perform(get(path).with(login)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
    }

    private int countDormant(String accountStatusJson) {
        List<Integer> dormant = JsonPath.read(accountStatusJson, "$.counts[?(@.status == 'DORMANT')].count");
        return dormant.get(0);
    }

    private RequestPostProcessor checker() {
        return oidcLogin().idToken(token -> token.subject(checkerKeycloakId))
                .authorities(new SimpleGrantedAuthority("ROLE_CHECKER"));
    }

    private RequestPostProcessor maker() {
        return oidcLogin().idToken(token -> token.subject(makerKeycloakId))
                .authorities(new SimpleGrantedAuthority("ROLE_MAKER"));
    }

    /** Phiếu Phong tỏa Chờ duyệt, gửi cách đây submittedAgo (ví dụ "26 hours"), trên một tài khoản riêng (QT-03). */
    private long createPendingTicket(long creatorId, long ticketBranchId, String submittedAgo) {
        String accountNumber = createAccount(createCustomer(ticketBranchId), ticketBranchId, "ACTIVE");
        int number = SEQUENCE.incrementAndGet();
        return jdbcTemplate.queryForObject("INSERT INTO app.ticket (code, type, status, account_id, branch_id,"
                + " created_by, from_status, to_status, reason, submit_count, process_instance_id, last_submitted_at)"
                + " SELECT ?, 'PHONG_TOA', 'PENDING_APPROVAL', a.id, ?, ?, 'ACTIVE', 'BLOCKED', 'Lý do giả', 1, ?,"
                + " now() - CAST(? AS interval) FROM app.account a WHERE a.account_number = ? RETURNING id",
                Long.class, "TQ-" + number, ticketBranchId, creatorId, "test-" + number, submittedAgo, accountNumber);
    }

    /** Phiếu lô Chờ duyệt: không gắn tài khoản nên không có số tài khoản, họ tên khách. */
    private long createBatchTicket(long creatorId, long ticketBranchId, String submittedAgo) {
        int number = SEQUENCE.incrementAndGet();
        return jdbcTemplate.queryForObject("INSERT INTO app.ticket (code, type, status, branch_id, created_by, reason,"
                + " submit_count, process_instance_id, last_submitted_at) VALUES (?, 'MO_TK_THEO_LO',"
                + " 'PENDING_APPROVAL', ?, ?, 'Lô giả', 1, ?, now() - CAST(? AS interval)) RETURNING id",
                Long.class, "TQ-" + number, ticketBranchId, creatorId, "test-" + number, submittedAgo);
    }

    /** Phiếu Bị từ chối do người kiểm soát của test từ chối cách đây reviewedAgo. */
    private long createRejectedTicket(long creatorId, String reviewedAgo, String rejectReason) {
        return createReviewedTicket(creatorId, "REJECTED", reviewedAgo, rejectReason);
    }

    /** Phiếu đã có kết quả (Bị từ chối, Đã duyệt, Hoàn tất), người kiểm soát của test xử lý cách đây reviewedAgo. */
    private long createReviewedTicket(long creatorId, String status, String reviewedAgo, String rejectReason) {
        long ticketId = createPendingTicket(creatorId, branchId, "1 day");
        jdbcTemplate.update("UPDATE app.ticket SET status = ?, reviewed_by = ?, reviewed_at = now() - CAST(? AS interval),"
                + " reject_reason = ? WHERE id = ?", status, checkerId, reviewedAgo, rejectReason, ticketId);
        return ticketId;
    }

    private long createBranch() {
        int number = SEQUENCE.incrementAndGet();
        return jdbcTemplate.queryForObject("INSERT INTO app.branch (code, name, address, phone)"
                + " VALUES (?, ?, 'Địa chỉ giả', '0280000000') RETURNING id", Long.class, "TQ" + number,
                "Chi nhánh tổng quan " + number);
    }

    private long createEmployee(String keycloakId, String fullName, long employeeBranchId) {
        return jdbcTemplate.queryForObject("INSERT INTO app.employee (keycloak_id, email, full_name, branch_id, status)"
                + " VALUES (CAST(? AS uuid), ?, ?, ?, 'ACTIVE') RETURNING id", Long.class, keycloakId,
                "tq" + SEQUENCE.incrementAndGet() + "@nhdemo.local", fullName, employeeBranchId);
    }

    private long createCustomer(long customerBranchId) {
        String cccd = "0995" + String.format("%08d", SEQUENCE.incrementAndGet());
        return jdbcTemplate.queryForObject("INSERT INTO app.customer (cccd, full_name, date_of_birth, id_issue_date,"
                + " id_issue_place, phone, email, address, branch_id) VALUES (?, 'Khách Tổng Quan', '1990-01-01',"
                + " '2021-01-01', 'Nơi cấp giả', '0900000001', 'khach.tq@nhdemo.local', 'Địa chỉ giả', ?)"
                + " RETURNING id", Long.class, cccd, customerBranchId);
    }

    /** Tài khoản với số không trùng; trả số tài khoản. */
    private String createAccount(long customerId, long accountBranchId, String accountStatus) {
        String accountNumber = "10295" + String.format("%05d", SEQUENCE.incrementAndGet());
        jdbcTemplate.update("INSERT INTO app.account (account_number, customer_id, account_type_id, branch_id,"
                + " status, opened_at, last_transaction_at) VALUES (?, ?, ?, ?, ?, CURRENT_DATE, CURRENT_DATE)",
                accountNumber, customerId, accountTypeId, accountBranchId, accountStatus);
        return accountNumber;
    }

    private List<Integer> toInts(List<Long> ids) {
        List<Integer> result = new ArrayList<>();
        for (Long id : ids) {
            result.add(toInt(id));
        }
        return result;
    }

    /** JsonPath đọc số nhỏ trong JSON thành Integer, nên đổi id sang int để so. */
    private int toInt(long id) {
        return Math.toIntExact(id);
    }

    private int count(String sql) {
        Integer result = jdbcTemplate.queryForObject(sql, Integer.class);
        return result == null ? 0 : result;
    }
}