package io.github.arielne.alp.ticket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import io.github.arielne.alp.MinioTestcontainersConfiguration;
import io.github.arielne.alp.PostgresTestcontainersConfiguration;
import io.github.arielne.alp.RedisTestcontainersConfiguration;
import java.util.List;
import org.camunda.bpm.engine.RuntimeService;
import org.camunda.bpm.engine.TaskService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Test chậm cho phiếu mẫu của profile demo (spec phiếu mục 14.1). Ứng dụng khởi động ở profile demo trên Postgres,
 * Redis, MinIO của Testcontainers, với phần phiếu mẫu được bật lại (application.properties của test tắt sẵn). Lúc khởi
 * động, DemoTicketSeedRunner tạo 15 phiếu qua đúng các Service như API. Test kiểm phiếu và tài khoản theo bảng ở mục
 * 14.1, giấy tờ trên MinIO, bước của quy trình Camunda, outbox, audit, rồi chạy lại để chắc không tạo thêm gì.
 * Không có @Transactional: phiếu mẫu đã commit lúc khởi động. Cấu hình context này khác mọi test khác nên Spring tạo
 * container riêng: database chỉ có dữ liệu mẫu của db/seeds cộng với phiếu mẫu.
 */
@SpringBootTest(properties = "alp.demo.sample-tickets-enabled=true")
@ActiveProfiles("demo")
@Import({PostgresTestcontainersConfiguration.class, RedisTestcontainersConfiguration.class,
        MinioTestcontainersConfiguration.class, DemoTicketSeedIT.DemoBucketConfiguration.class})
class DemoTicketSeedIT {

    private static final String BUCKET = "giay-to";

    // keycloak_id của nhân viên demo trong db/seeds/R__2_nhan_vien.sql
    private static final String LAN = "5b30439a-4e15-42ac-bf7d-c4e8dba67784";
    private static final String KHOA = "f862d39b-b598-4d60-9a20-ae0c70ac22bc";
    private static final String ANH = "6356f260-3832-45bc-bb17-9ce71e0a4407";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private S3Client s3Client;

    @Autowired
    private RuntimeService runtimeService;

    @Autowired
    private TaskService taskService;

    @Autowired
    private DemoTicketSeeder demoTicketSeeder;

    @Test
    @DisplayName("Khởi động lần đầu tạo 15 phiếu mẫu: 7 Chờ duyệt, 2 Bị từ chối, 4 Đã duyệt, 2 Đã hủy; Lan tạo 14, Anh 1")
    void startupCreatesFifteenSampleTickets() {
        // Chuẩn bị: DemoTicketSeedRunner đã chạy lúc ứng dụng khởi động

        // Chạy
        int ticketCount = count("SELECT count(*) FROM app.ticket");
        int pendingCount = countTicketsWithStatus("PENDING_APPROVAL");
        int rejectedCount = countTicketsWithStatus("REJECTED");
        int approvedCount = countTicketsWithStatus("APPROVED");
        int cancelledCount = countTicketsWithStatus("CANCELLED");

        // Kiểm tra kết quả
        assertEquals(15, ticketCount);
        assertEquals(7, pendingCount);
        assertEquals(2, rejectedCount);
        assertEquals(4, approvedCount);
        assertEquals(2, cancelledCount);
        assertEquals(14, countTicketsCreatedBy(LAN));
        assertEquals(1, countTicketsCreatedBy(ANH));
    }

    @Test
    @DisplayName("Phiếu mẫu trên tài khoản có sẵn đúng loại, trạng thái như bảng ở spec mục 14.1; tài khoản đổi theo phiếu")
    void sampleTicketsOnExistingAccountsMatchSpec() {
        // Chuẩn bị: các tài khoản dưới đây là tài khoản mẫu của db/seeds/R__3, cùng chi nhánh với người tạo phiếu

        // Chạy và kiểm tra kết quả: phiếu của mỗi tài khoản theo thứ tự tạo, dạng "loại trạng thái"
        assertAccountTickets("1020000005", List.of("PHONG_TOA APPROVED", "GO_PHONG_TOA PENDING_APPROVAL"), "BLOCKED");
        assertAccountTickets("1020000004", List.of("GO_PHONG_TOA APPROVED"), "ACTIVE");
        assertAccountTickets("1020000012", List.of("DONG_TAI_KHOAN APPROVED"), "CLOSED");
        assertAccountTickets("1020000009", List.of("PHONG_TOA PENDING_APPROVAL"), "ACTIVE");
        assertAccountTickets("1020000016", List.of("DONG_TAI_KHOAN PENDING_APPROVAL"), "DORMANT");
        assertAccountTickets("1020000020", List.of("GO_PHONG_TOA PENDING_APPROVAL"), "DORMANT");
        assertAccountTickets("1020000013", List.of("DONG_TAI_KHOAN REJECTED"), "ACTIVE");
        assertAccountTickets("1020000015", List.of("PHONG_TOA CANCELLED"), "ACTIVE");
        assertAccountTickets("1020000023", List.of("PHONG_TOA PENDING_APPROVAL"), "ACTIVE");
        // Phiếu 4 và phiếu 10 bị từ chối một lần rồi được gửi lại
        assertEquals(2, submitCountOfAccountTicket("1020000012"));
        assertEquals(2, submitCountOfAccountTicket("1020000020"));
    }

    @Test
    @DisplayName("Phiếu mở tài khoản mẫu: 4 khách mới và 1 khách đã có, thêm 4 hồ sơ, 5 tài khoản (3 Chờ mở)")
    void sampleOpenAccountTicketsMatchSpec() {
        // Chuẩn bị: db/seeds/R__3 có 30 khách hàng, 60 tài khoản

        // Chạy và kiểm tra kết quả: mỗi dòng là "trạng thái phiếu trạng thái tài khoản"
        assertEquals(List.of("APPROVED ACTIVE"), openTicketsOfCustomer("099092000031"));
        assertEquals(List.of("PENDING_APPROVAL PENDING_OPEN"), openTicketsOfCustomer("099198000032"));
        assertEquals(List.of("REJECTED PENDING_OPEN"), openTicketsOfCustomer("099087000033"));
        assertEquals(List.of("CANCELLED CLOSED"), openTicketsOfCustomer("099300000034"));
        assertEquals(List.of("PENDING_APPROVAL PENDING_OPEN"), openTicketsOfCustomer("099085000001"));
        assertEquals(34, count("SELECT count(*) FROM app.customer"));
        assertEquals(65, count("SELECT count(*) FROM app.account"));
        assertEquals(3, count("SELECT count(*) FROM app.account WHERE status = 'PENDING_OPEN'"));
    }

    @Test
    @DisplayName("QT-10: 25 giấy tờ mẫu lưu trên Storage như file tải lên; 2 giấy tờ bị bỏ khi gửi lại vẫn còn file (D3)")
    void sampleAttachmentsAreStoredLikeRealUploads() {
        // Chuẩn bị: phiếu mẫu đã tạo lúc khởi động

        // Chạy
        int attachmentCount = count("SELECT count(*) FROM app.attachment");
        int removedCount = count("SELECT count(*) FROM app.attachment WHERE removed_at IS NOT NULL");
        int objectCount = objectCount();

        // Kiểm tra kết quả
        assertEquals(25, attachmentCount);
        assertEquals(2, removedCount);
        assertEquals(25, objectCount);
    }

    @Test
    @DisplayName("Quy trình dừng đúng bước: 7 chờ duyệt, 2 chờ sửa, 4 chờ gửi mail; phiếu hủy hết quy trình; outbox 8 sự kiện")
    void processesAndOutboxMatchTicketStatuses() {
        // Chuẩn bị: test tắt bước đẩy outbox sang Kafka, nên phiếu Đã duyệt dừng ở bước chờ gửi mail

        // Chạy
        long reviewTaskCount = taskService.createTaskQuery().taskDefinitionKey("review").count();
        long reviseTaskCount = taskService.createTaskQuery().taskDefinitionKey("revise").count();
        long waitingForMailCount = runtimeService.createExecutionQuery().activityId("mailSent").count();
        long processCount = runtimeService.createProcessInstanceQuery().count();

        // Kiểm tra kết quả
        assertEquals(7, reviewTaskCount);
        assertEquals(2, reviseTaskCount);
        assertEquals(4, waitingForMailCount);
        assertEquals(13, processCount);
        assertEquals(4, count("SELECT count(*) FROM app.outbox_event WHERE event_type = 'TICKET_APPROVED'"));
        assertEquals(4, count("SELECT count(*) FROM app.outbox_event WHERE event_type = 'TICKET_REJECTED'"));
    }

    @Test
    @DisplayName("Audit ghi thao tác của phiếu mẫu là của Lan, Khoa, Anh; không có request nên cột IP trống")
    void auditRecordsDemoEmployeesAsActors() {
        // Chuẩn bị: phiếu mẫu đã tạo lúc khởi động, mỗi bước đặt nhân viên demo làm người đang đăng nhập

        // Chạy
        int rowsWithIp = count("SELECT count(*) FROM app.audit_log"
                + " WHERE object_type = 'TICKET' AND ip_address IS NOT NULL");

        // Kiểm tra kết quả
        assertEquals(14, countAudit("CREATE", LAN));
        assertEquals(1, countAudit("CREATE", ANH));
        assertEquals(4, countAudit("APPROVE", KHOA));
        assertEquals(4, countAudit("REJECT", KHOA));
        assertEquals(2, countAudit("RESUBMIT", LAN));
        assertEquals(2, countAudit("CANCEL", LAN));
        assertEquals(0, rowsWithIp);
    }

    @Test
    @DisplayName("Chạy lại phần phiếu mẫu khi đã có phiếu thì không tạo thêm phiếu, khách, tài khoản, giấy tờ nào")
    void seedingAgainAddsNothing() {
        // Chuẩn bị
        int ticketsBefore = count("SELECT count(*) FROM app.ticket");
        int customersBefore = count("SELECT count(*) FROM app.customer");
        int accountsBefore = count("SELECT count(*) FROM app.account");
        int objectsBefore = objectCount();

        // Chạy
        boolean created = demoTicketSeeder.seedIfEmpty();

        // Kiểm tra kết quả
        assertFalse(created);
        assertEquals(ticketsBefore, count("SELECT count(*) FROM app.ticket"));
        assertEquals(customersBefore, count("SELECT count(*) FROM app.customer"));
        assertEquals(accountsBefore, count("SELECT count(*) FROM app.account"));
        assertEquals(objectsBefore, objectCount());
    }

    /** Phiếu của tài khoản theo thứ tự tạo (dạng "loại trạng thái") và trạng thái của tài khoản sau khi tạo phiếu mẫu. */
    private void assertAccountTickets(String accountNumber, List<String> expectedTickets, String expectedAccountStatus) {
        List<String> tickets = jdbcTemplate.queryForList("SELECT t.type || ' ' || t.status FROM app.ticket t"
                + " JOIN app.account a ON a.id = t.account_id WHERE a.account_number = ? ORDER BY t.id",
                String.class, accountNumber);
        String accountStatus = jdbcTemplate.queryForObject("SELECT status FROM app.account WHERE account_number = ?",
                String.class, accountNumber);
        assertEquals(expectedTickets, tickets, accountNumber);
        assertEquals(expectedAccountStatus, accountStatus, accountNumber);
    }

    /** Số lần gửi của phiếu đầu tiên trên tài khoản này. */
    private int submitCountOfAccountTicket(String accountNumber) {
        return count("SELECT t.submit_count FROM app.ticket t JOIN app.account a ON a.id = t.account_id"
                + " WHERE a.account_number = ? ORDER BY t.id LIMIT 1", accountNumber);
    }

    /** Phiếu mở tài khoản của khách có số CCCD này, mỗi dòng "trạng thái phiếu trạng thái tài khoản mở theo phiếu". */
    private List<String> openTicketsOfCustomer(String cccd) {
        return jdbcTemplate.queryForList("SELECT t.status || ' ' || a.status FROM app.ticket t"
                + " JOIN app.account a ON a.id = t.account_id JOIN app.customer c ON c.id = a.customer_id"
                + " WHERE c.cccd = ? AND t.type = 'MO_TAI_KHOAN' ORDER BY t.id", String.class, cccd);
    }

    private int countTicketsWithStatus(String status) {
        return count("SELECT count(*) FROM app.ticket WHERE status = ?", status);
    }

    private int countTicketsCreatedBy(String keycloakId) {
        return count("SELECT count(*) FROM app.ticket t JOIN app.employee e ON e.id = t.created_by"
                + " WHERE e.keycloak_id = CAST(? AS uuid)", keycloakId);
    }

    private int countAudit(String action, String keycloakId) {
        return count("SELECT count(*) FROM app.audit_log l JOIN app.employee e ON e.id = l.employee_id"
                + " WHERE l.object_type = 'TICKET' AND l.action = ? AND e.keycloak_id = CAST(? AS uuid)",
                action, keycloakId);
    }

    private int objectCount() {
        return s3Client.listObjectsV2(builder -> builder.bucket(BUCKET)).keyCount();
    }

    private int count(String sql, Object... arguments) {
        Integer result = jdbcTemplate.queryForObject(sql, Integer.class, arguments);
        return result == null ? 0 : result;
    }

    /** Bean đánh dấu bucket giấy tờ đã được tạo. */
    record DemoBucket(String name) {
    }

    /**
     * Tạo bucket giay-to ngay lúc tạo bean. Mọi bean được tạo xong trước khi Spring Boot gọi ApplicationRunner, nên
     * bucket có sẵn trước khi DemoTicketSeedRunner lưu giấy tờ mẫu.
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class DemoBucketConfiguration {

        @Bean
        DemoBucket demoBucket(S3Client s3Client) {
            s3Client.createBucket(builder -> builder.bucket(BUCKET));
            return new DemoBucket(BUCKET);
        }
    }
}