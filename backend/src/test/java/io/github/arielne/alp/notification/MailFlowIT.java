package io.github.arielne.alp.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.arielne.alp.KafkaTestcontainersConfiguration;
import io.github.arielne.alp.MinioTestcontainersConfiguration;
import io.github.arielne.alp.PostgresTestcontainersConfiguration;
import io.github.arielne.alp.RedisTestcontainersConfiguration;
import io.github.arielne.alp.employee.KeycloakUserClient;
import io.github.arielne.alp.importbatch.ImportTestFiles;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.camunda.bpm.engine.HistoryService;
import org.camunda.bpm.engine.history.HistoricProcessInstance;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;

/**
 * Test chậm cho cả luồng mail (spec phiếu mục 9, mục 13): API duyệt, từ chối, gán role ghi outbox → OutboxPublisher
 * đẩy sang Kafka thật của Testcontainers → listener của notification gửi mail → phiếu duyệt sang Hoàn tất.
 * Bật lại 3 phần Kafka mà application.properties của test đã tắt. JavaMailSender là mock (không có Mailpit), ghi lại
 * mọi mail vào sentMails; KeycloakUserClient là mock (không có KeyCloak).
 * Mail đi từ luồng đọc Kafka, chạy song song với test, nên test hỏi lại kết quả nhiều lần cho tới khi có (waitUntil).
 * Không có @Transactional: dữ liệu phải commit thật thì OutboxPublisher (luồng khác) mới đọc được.
 */
@SpringBootTest(properties = {
        "alp.outbox.publisher-enabled=true",
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.admin.auto-create=true"})
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, RedisTestcontainersConfiguration.class,
        MinioTestcontainersConfiguration.class, KafkaTestcontainersConfiguration.class})
class MailFlowIT {

    private static final AtomicInteger SEQUENCE = new AtomicInteger(8000);
    private static final byte[] PDF_CONTENT = "%PDF-1.7 giay to gia".getBytes(StandardCharsets.US_ASCII);
    private static final String ADMIN_KEYCLOAK_ID = "0a1b2c3d-0000-4000-8000-0000000000c1";
    // Consumer của Kafka cần vài giây để vào nhóm ở lần đầu; chờ rộng tay để máy chậm (CI) không bị đỏ oan.
    private static final long MAX_WAIT_MILLIS = 60_000;
    private static final long POLL_MILLIS = 300;
    private static final String BATCH_FILE_NAME = "danh-sach-mail.xlsx";
    private static final String REQUESTING_UNIT = "Công ty Dệt Thành Công";
    private static final String XLSX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private S3Client s3Client;

    @Autowired
    private HistoryService historyService;

    @MockitoBean
    private JavaMailSender mailSender;

    @MockitoBean
    private KeycloakUserClient keycloakUserClient;

    // Luồng Kafka thêm mail vào, luồng của test đọc ra: CopyOnWriteArrayList là List an toàn khi nhiều luồng cùng dùng.
    private final List<SimpleMailMessage> sentMails = new CopyOnWriteArrayList<>();

    private long branchId;
    private long accountTypeId;
    private String makerKeycloakId;
    private String makerEmail;
    private String checkerKeycloakId;

    @BeforeEach
    void setUp() {
        createBucketIfMissing();
        doAnswer(recordMail()).when(mailSender).send(any(SimpleMailMessage.class));
        branchId = createBranch();
        accountTypeId = jdbcTemplate.queryForObject("INSERT INTO app.account_type (code, name, dormant_after_months)"
                + " VALUES (?, 'Loại test', 12) RETURNING id", Long.class, "M" + SEQUENCE.incrementAndGet());
        makerKeycloakId = UUID.randomUUID().toString();
        makerEmail = "gdv" + SEQUENCE.incrementAndGet() + "@nhdemo.local";
        createEmployee(makerKeycloakId, makerEmail);
        checkerKeycloakId = UUID.randomUUID().toString();
        createEmployee(checkerKeycloakId, "ksv" + SEQUENCE.incrementAndGet() + "@nhdemo.local");
    }

    @Test
    @DisplayName("Duyệt phiếu: khách và người tạo nhận mail qua Kafka, phiếu sang Hoàn tất, quy trình kết thúc ở bước"
            + " Hoàn tất, lịch sử và audit ghi người làm là Hệ thống")
    void approvedTicketSendsMailsAndCompletes() throws Exception {
        // Chuẩn bị
        String customerEmail = "khach" + SEQUENCE.incrementAndGet() + "@nhdemo.local";
        String accountNumber = createAccount(createCustomer(customerEmail));
        CreatedTicket ticket = createTicket(blockJson(accountNumber));

        // Chạy
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker()).with(csrf()))
                .andExpect(status().isOk());

        // Kiểm tra kết quả: phiếu sang Hoàn tất sau khi 2 mail đã gửi
        waitUntil("phiếu " + ticket.code() + " sang Hoàn tất", () -> "COMPLETED".equals(ticketStatus(ticket.id())));
        List<SimpleMailMessage> mails = mailsMentioning(ticket.code());
        assertEquals(2, mails.size());
        assertEquals(List.of(customerEmail), recipientsOf(mails.get(0)));
        assertEquals("Kết quả yêu cầu Phong tỏa", mails.get(0).getSubject());
        assertEquals(List.of(makerEmail), recipientsOf(mails.get(1)));
        assertEquals("Phiếu " + ticket.code() + " đã được duyệt", mails.get(1).getSubject());
        // Lịch sử xử lý và audit: bước Hoàn tất không có người làm, không có IP (Hệ thống, T3)
        assertEquals(1, count("SELECT count(*) FROM app.ticket_history WHERE ticket_id = ? AND action = 'COMPLETED'"
                + " AND from_status = 'APPROVED' AND to_status = 'COMPLETED' AND actor_id IS NULL", ticket.id()));
        assertEquals(1, count("SELECT count(*) FROM app.audit_log WHERE object_type = 'TICKET' AND action = 'COMPLETE'"
                + " AND object_id = ? AND employee_id IS NULL AND ip_address IS NULL AND description = ?",
                ticket.code(), "Đã gửi mail kết quả · Phong tỏa · TK " + accountNumber + " · Hoạt động → Phong tỏa"));
        // Outbox được đánh dấu đã gửi khi lượt gửi commit, có thể sau lúc listener đã xử lý xong, nên cũng phải chờ
        waitUntil("sự kiện của phiếu " + ticket.code() + " được đánh dấu đã gửi",
                () -> count("SELECT count(*) FROM app.outbox_event WHERE aggregate_type = 'TICKET' AND aggregate_id = ?"
                        + " AND published_at IS NULL", String.valueOf(ticket.id())) == 0);
        // Quy trình Camunda đi qua message mailSent tới bước kết thúc Hoàn tất
        HistoricProcessInstance process = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(processInstanceId(ticket.id()))
                .singleResult();
        assertEquals("completed", process.getEndActivityId());
    }

    @Test
    @DisplayName("Sự kiện duyệt tới lần hai (Kafka giao lại): không gửi thêm mail, phiếu chỉ Hoàn tất một lần")
    void duplicateApprovedEventSendsNoMoreMail() throws Exception {
        // Chuẩn bị: phiếu đã duyệt xong và đã Hoàn tất
        String accountNumber = createAccount(createCustomer("khach" + SEQUENCE.incrementAndGet() + "@nhdemo.local"));
        CreatedTicket ticket = createTicket(blockJson(accountNumber));
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker()).with(csrf()))
                .andExpect(status().isOk());
        waitUntil("phiếu " + ticket.code() + " sang Hoàn tất", () -> "COMPLETED".equals(ticketStatus(ticket.id())));

        // Chạy: chép lại sự kiện duyệt như khi Kafka giao lần hai, rồi từ chối một phiếu khác làm mốc. Hai sự kiện
        // cùng topic, topic có 1 partition nên consumer xử lý đúng thứ tự: thấy mail của phiếu mốc nghĩa là sự kiện
        // chép đã xử lý xong.
        jdbcTemplate.update("INSERT INTO app.outbox_event (aggregate_type, aggregate_id, event_type, payload)"
                + " SELECT aggregate_type, aggregate_id, event_type, payload FROM app.outbox_event"
                + " WHERE aggregate_type = 'TICKET' AND aggregate_id = ? AND event_type = 'TICKET_APPROVED'",
                String.valueOf(ticket.id()));
        CreatedTicket marker = createTicket(blockJson(createAccount(
                createCustomer("khach" + SEQUENCE.incrementAndGet() + "@nhdemo.local"))));
        mockMvc.perform(post("/api/tickets/" + marker.id() + "/reject").with(checker()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"Phiếu làm mốc\"}"))
                .andExpect(status().isNoContent());
        waitUntil("mail từ chối phiếu mốc " + marker.code(), () -> !mailsMentioning(marker.code()).isEmpty());

        // Kiểm tra kết quả: vẫn chỉ 2 mail và 1 bước Hoàn tất
        assertEquals(2, mailsMentioning(ticket.code()).size());
        assertEquals(1, count("SELECT count(*) FROM app.ticket_history WHERE ticket_id = ? AND action = 'COMPLETED'",
                ticket.id()));
    }

    @Test
    @DisplayName("Từ chối phiếu: người tạo nhận 1 mail kèm lý do, phiếu giữ Bị từ chối")
    void rejectedTicketSendsReasonToCreator() throws Exception {
        // Chuẩn bị
        String accountNumber = createAccount(createCustomer("khach" + SEQUENCE.incrementAndGet() + "@nhdemo.local"));
        CreatedTicket ticket = createTicket(blockJson(accountNumber));

        // Chạy
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/reject").with(checker()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"Thiếu ảnh CCCD mặt sau\"}"))
                .andExpect(status().isNoContent());

        // Kiểm tra kết quả: mail đi khi listener đã xử lý xong sự kiện, nên lúc thấy mail thì không còn mail nào khác
        waitUntil("mail từ chối phiếu " + ticket.code(), () -> !mailsMentioning(ticket.code()).isEmpty());
        List<SimpleMailMessage> mails = mailsMentioning(ticket.code());
        assertEquals(1, mails.size());
        assertEquals(List.of(makerEmail), recipientsOf(mails.get(0)));
        assertEquals("Phiếu " + ticket.code() + " bị từ chối", mails.get(0).getSubject());
        assertTrue(mails.get(0).getText().contains("bị từ chối với lý do:\nThiếu ảnh CCCD mặt sau"));
        assertEquals("REJECTED", ticketStatus(ticket.id()));
    }

    @Test
    @DisplayName("Mailpit tắt lúc gửi lần đầu: Spring Kafka đọc lại sự kiện và gửi lại, phiếu vẫn sang Hoàn tất")
    void mailIsResentWhenMailServerWasDown() throws Exception {
        // Chuẩn bị: lần gửi đầu tiên lỗi như khi Mailpit tắt, các lần sau gửi được
        doThrow(new MailSendException("Mailpit tắt")).doAnswer(recordMail())
                .when(mailSender).send(any(SimpleMailMessage.class));
        String customerEmail = "khach" + SEQUENCE.incrementAndGet() + "@nhdemo.local";
        CreatedTicket ticket = createTicket(blockJson(createAccount(createCustomer(customerEmail))));

        // Chạy
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker()).with(csrf()))
                .andExpect(status().isOk());

        // Kiểm tra kết quả: lần thử lại gửi đủ cả 2 mail rồi phiếu mới sang Hoàn tất
        waitUntil("phiếu " + ticket.code() + " sang Hoàn tất", () -> "COMPLETED".equals(ticketStatus(ticket.id())));
        List<SimpleMailMessage> mails = mailsMentioning(ticket.code());
        assertEquals(2, mails.size());
        assertEquals(List.of(customerEmail), recipientsOf(mails.get(0)));
    }

    @Test
    @DisplayName("Máy chủ mail từ chối địa chỉ của khách: người tạo được báo, phiếu vẫn sang Hoàn tất, phiếu sau vẫn"
            + " gửi được mail")
    void refusedCustomerAddressDoesNotBlockLaterTickets() throws Exception {
        // Chuẩn bị
        String refusedEmail = "khach" + SEQUENCE.incrementAndGet() + "@nhdemo.local";
        String nextEmail = "khach" + SEQUENCE.incrementAndGet() + "@nhdemo.local";
        refuseMailsTo(refusedEmail);
        CreatedTicket refused = createTicket(blockJson(createAccount(createCustomer(refusedEmail))));
        CreatedTicket next = createTicket(blockJson(createAccount(createCustomer(nextEmail))));

        // Chạy
        for (CreatedTicket ticket : List.of(refused, next)) {
            mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker()).with(csrf()))
                    .andExpect(status().isOk());
        }

        // Kiểm tra kết quả
        waitUntil("phiếu " + refused.code() + " sang Hoàn tất", () -> "COMPLETED".equals(ticketStatus(refused.id())));
        waitUntil("phiếu " + next.code() + " sang Hoàn tất", () -> "COMPLETED".equals(ticketStatus(next.id())));
        List<SimpleMailMessage> mails = mailsMentioning(refused.code());
        assertEquals(1, mails.size());
        assertEquals(List.of(makerEmail), recipientsOf(mails.get(0)));
        assertTrue(mails.get(0).getText().contains("Khách hàng chưa nhận được mail báo kết quả"),
                mails.get(0).getText());
        assertEquals(1, count("SELECT count(*) FROM app.ticket_history WHERE ticket_id = ? AND action = 'COMPLETED'"
                + " AND note = '1 địa chỉ email bị từ chối'", refused.id()));
        assertEquals(1, count("SELECT count(*) FROM app.audit_log WHERE object_type = 'TICKET' AND action = 'COMPLETE'"
                + " AND object_id = ? AND description LIKE 'Gửi mail kết quả, 1 địa chỉ bị từ chối · %'",
                refused.code()));
        assertEquals(1, mailsTo(nextEmail).size());
    }

    @Test
    @DisplayName("Gán role đầu tiên cho người Chờ cấp quyền: mail kích hoạt tài khoản đi qua Kafka tới đúng người đó")
    void firstRoleSendsActivationMailThroughKafka() throws Exception {
        // Chuẩn bị: người tự đăng ký, đã có chi nhánh, chưa có role trên KeyCloak
        String keycloakId = UUID.randomUUID().toString();
        String email = "moi" + SEQUENCE.incrementAndGet() + "@nhdemo.local";
        long employeeId = createEmployee(keycloakId, email);
        when(keycloakUserClient.findAppRoles(keycloakId)).thenReturn(List.of());
        when(keycloakUserClient.findAppRoles(ADMIN_KEYCLOAK_ID)).thenReturn(List.of("ADMIN"));

        // Chạy
        mockMvc.perform(put("/api/employees/" + employeeId + "/roles").with(admin()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"roles\": [\"MAKER\"]}"))
                .andExpect(status().isOk());

        // Kiểm tra kết quả
        waitUntil("mail kích hoạt tới " + email, () -> !mailsTo(email).isEmpty());
        SimpleMailMessage mail = mailsTo(email).get(0);
        assertEquals("Tài khoản đã được kích hoạt", mail.getSubject());
        assertTrue(mail.getText().contains("đã được cấp quyền: Giao dịch viên."));
    }

    @Test
    @DisplayName("Import, test 16: duyệt phiếu lô thì mỗi khách nhận 1 mail tài khoản đã mở, người tạo nhận mail tổng"
            + " kết, mọi dòng có mail_sent_at, phiếu sang Hoàn tất")
    void approvedBatchSendsOneMailPerCustomerThenSummary() throws Exception {
        // Chuẩn bị
        List<ImportTestFiles.Customer> customers = batchCustomers(3);
        long batchId = uploadBatch(customers);
        CreatedTicket ticket = submitBatch(batchId);

        // Chạy
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker()).with(csrf()))
                .andExpect(status().isOk());

        // Kiểm tra kết quả: mail từng khách theo thứ tự dòng, rồi mail tổng kết cho người tạo
        waitUntil("phiếu lô " + ticket.code() + " sang Hoàn tất", () -> "COMPLETED".equals(ticketStatus(ticket.id())));
        List<SimpleMailMessage> mails = mailsMentioning(ticket.code());
        assertEquals(4, mails.size());
        for (int index = 0; index < customers.size(); index++) {
            ImportTestFiles.Customer customer = customers.get(index);
            SimpleMailMessage mail = mails.get(index);
            assertEquals(List.of(customer.email()), recipientsOf(mail));
            assertTrue(mail.getSubject().matches("Tài khoản \\d{10} đã được mở"), mail.getSubject());
            assertTrue(mail.getText().startsWith("Kính gửi Quý khách " + customer.fullName() + ","));
            assertFalse(mail.getText().contains(customer.cccd()));
        }
        SimpleMailMessage summary = mails.get(3);
        assertEquals(List.of(makerEmail), recipientsOf(summary));
        assertEquals("Phiếu " + ticket.code() + " đã được duyệt", summary.getSubject());
        assertTrue(summary.getText().contains("(Mở tài khoản theo lô · 3 khách · " + BATCH_FILE_NAME
                + " · đơn vị đề nghị " + REQUESTING_UNIT + ") đã được duyệt. Hệ thống đã mở 3 tài khoản:\n"
                + "- Loại test: 3\n"), summary.getText());
        assertEquals(0, count("SELECT count(*) FROM app.import_batch_row WHERE import_batch_id = ?"
                + " AND mail_sent_at IS NULL", batchId));
    }

    @Test
    @DisplayName("Import, test 16: gửi mail lỗi ở khách thứ 3 thì lần thử lại gửi tiếp từ khách thứ 3, 2 khách đầu"
            + " không nhận lại")
    void batchMailRetryStartsFromFailedCustomer() throws Exception {
        // Chuẩn bị: lần gửi đầu tới khách thứ 3 lỗi như khi Mailpit tắt, các lần sau gửi được
        List<ImportTestFiles.Customer> customers = batchCustomers(4);
        String thirdEmail = customers.get(2).email();
        AtomicBoolean failed = new AtomicBoolean();
        doAnswer(invocation -> {
            SimpleMailMessage mail = invocation.getArgument(0);
            if (recipientsOf(mail).contains(thirdEmail) && failed.compareAndSet(false, true)) {
                throw new MailSendException("Mailpit tắt");
            }
            sentMails.add(mail);
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));
        long batchId = uploadBatch(customers);
        CreatedTicket ticket = submitBatch(batchId);

        // Chạy
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker()).with(csrf()))
                .andExpect(status().isOk());

        // Kiểm tra kết quả: mỗi khách đúng 1 mail dù sự kiện được xử lý 2 lần
        waitUntil("phiếu lô " + ticket.code() + " sang Hoàn tất", () -> "COMPLETED".equals(ticketStatus(ticket.id())));
        assertTrue(failed.get());
        for (ImportTestFiles.Customer customer : customers) {
            assertEquals(1, mailsTo(customer.email()).size(), customer.email());
        }
        assertEquals(5, mailsMentioning(ticket.code()).size());
        assertEquals(0, count("SELECT count(*) FROM app.import_batch_row WHERE import_batch_id = ?"
                + " AND mail_sent_at IS NULL", batchId));
    }

    @Test
    @DisplayName("Import, test 16: địa chỉ của một khách bị từ chối thì các khách khác vẫn nhận mail, mail tổng kết nêu"
            + " số dòng, phiếu sang Hoàn tất")
    void refusedBatchCustomerIsNamedInSummary() throws Exception {
        // Chuẩn bị: khách thứ hai ở dòng 3 của file, dòng 1 là tiêu đề
        List<ImportTestFiles.Customer> customers = batchCustomers(3);
        refuseMailsTo(customers.get(1).email());
        long batchId = uploadBatch(customers);
        CreatedTicket ticket = submitBatch(batchId);

        // Chạy
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker()).with(csrf()))
                .andExpect(status().isOk());

        // Kiểm tra kết quả
        waitUntil("phiếu lô " + ticket.code() + " sang Hoàn tất", () -> "COMPLETED".equals(ticketStatus(ticket.id())));
        assertEquals(1, mailsTo(customers.get(0).email()).size());
        assertEquals(1, mailsTo(customers.get(2).email()).size());
        List<SimpleMailMessage> summaries = mailsTo(makerEmail);
        assertEquals(1, summaries.size());
        assertTrue(summaries.get(0).getText().contains("Còn 1 khách chưa nhận được mail báo kết quả vì địa chỉ email bị"
                + " từ chối (dòng 3 trong file)"), summaries.get(0).getText());
        assertEquals(1, count("SELECT count(*) FROM app.import_batch_row WHERE import_batch_id = ? AND row_number = 3"
                + " AND mail_sent_at IS NULL", batchId));
        assertEquals(2, count("SELECT count(*) FROM app.import_batch_row WHERE import_batch_id = ?"
                + " AND mail_sent_at IS NOT NULL", batchId));
    }

    @Test
    @DisplayName("Import, test 16: kiểm soát viên từ chối phiếu lô thì người tạo nhận mail kèm lý do")
    void rejectedBatchSendsReasonToCreator() throws Exception {
        // Chuẩn bị
        long batchId = uploadBatch(batchCustomers(2));
        CreatedTicket ticket = submitBatch(batchId);

        // Chạy
        mockMvc.perform(post("/api/tickets/" + ticket.id() + "/reject").with(checker()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"Danh sách thiếu chữ ký\"}"))
                .andExpect(status().isNoContent());

        // Kiểm tra kết quả
        waitUntil("mail từ chối phiếu lô " + ticket.code(), () -> !mailsMentioning(ticket.code()).isEmpty());
        List<SimpleMailMessage> mails = mailsMentioning(ticket.code());
        assertEquals(1, mails.size());
        assertEquals(List.of(makerEmail), recipientsOf(mails.get(0)));
        assertEquals("Phiếu " + ticket.code() + " bị từ chối", mails.get(0).getSubject());
        assertTrue(mails.get(0).getText().contains("(Mở tài khoản theo lô · 2 khách · " + BATCH_FILE_NAME
                + " · đơn vị đề nghị " + REQUESTING_UNIT + ") bị từ chối với lý do:\nDanh sách thiếu chữ ký"),
                mails.get(0).getText());
    }

    @Test
    @DisplayName("Import, test 16: hệ thống trả về phiếu lô thì người tạo nhận mail kèm danh sách dòng hỏng")
    void systemReturnedBatchSendsBrokenRowsToCreator() throws Exception {
        // Chuẩn bị: dòng 3 có hồ sơ khách vừa được tạo, như phiếu lẻ lọt qua đúng lúc lô chờ duyệt
        List<ImportTestFiles.Customer> customers = batchCustomers(2);
        long batchId = uploadBatch(customers);
        CreatedTicket ticket = submitBatch(batchId);
        createCustomerWithCccd(customers.get(1).cccd());

        // Chạy
        MvcResult result = mockMvc.perform(post("/api/tickets/" + ticket.id() + "/approve").with(checker())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andReturn();

        // Kiểm tra kết quả
        assertEquals("REJECTED", JsonPath.read(result.getResponse().getContentAsString(), "$.status"));
        waitUntil("mail trả về phiếu lô " + ticket.code(), () -> !mailsMentioning(ticket.code()).isEmpty());
        List<SimpleMailMessage> mails = mailsMentioning(ticket.code());
        assertEquals(1, mails.size());
        assertEquals(List.of(makerEmail), recipientsOf(mails.get(0)));
        assertTrue(mails.get(0).getText().contains(") được hệ thống trả về vì có dòng không còn hợp lệ lúc duyệt:\n"
                + "Dòng 3: CCCD đã có hồ sơ khách hàng\n"), mails.get(0).getText());
        assertTrue(mailsTo(customers.get(0).email()).isEmpty());
    }

    /** Id và mã của phiếu vừa tạo qua API. */
    private record CreatedTicket(long id, String code) {
    }

    /** Việc mock JavaMailSender làm khi được gọi: ghi mail vào sentMails thay vì gửi thật. */
    private Answer<Void> recordMail() {
        return invocation -> {
            sentMails.add(invocation.getArgument(0));
            return null;
        };
    }

    /** Từ giờ máy chủ mail từ chối hẳn địa chỉ này ở mọi lần gửi, vẫn nhận mail tới các địa chỉ khác. */
    private void refuseMailsTo(String email) {
        doAnswer(invocation -> {
            SimpleMailMessage mail = invocation.getArgument(0);
            if (recipientsOf(mail).contains(email)) {
                throw MailErrors.refusedAddress(email);
            }
            sentMails.add(mail);
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));
    }

    /**
     * Hỏi lại condition mỗi 0,3 giây cho tới khi đúng; quá 60 giây thì test đỏ kèm mô tả việc đang chờ.
     * BooleanSupplier: một hàm không tham số trả true hoặc false, ở đây viết bằng lambda.
     */
    private void waitUntil(String description, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + MAX_WAIT_MILLIS;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                fail("Hết " + MAX_WAIT_MILLIS / 1000 + " giây mà chưa thấy: " + description);
            }
            Thread.sleep(POLL_MILLIS);
        }
    }

    /** Mail có mã phiếu ở tiêu đề hoặc nội dung, theo thứ tự gửi. */
    private List<SimpleMailMessage> mailsMentioning(String ticketCode) {
        List<SimpleMailMessage> mails = new ArrayList<>();
        for (SimpleMailMessage mail : sentMails) {
            if (mail.getSubject().contains(ticketCode) || mail.getText().contains(ticketCode)) {
                mails.add(mail);
            }
        }
        return mails;
    }

    private List<SimpleMailMessage> mailsTo(String email) {
        List<SimpleMailMessage> mails = new ArrayList<>();
        for (SimpleMailMessage mail : sentMails) {
            if (recipientsOf(mail).contains(email)) {
                mails.add(mail);
            }
        }
        return mails;
    }

    private List<String> recipientsOf(SimpleMailMessage mail) {
        return List.of(mail.getTo());
    }

    private String ticketStatus(long ticketId) {
        return jdbcTemplate.queryForObject("SELECT status FROM app.ticket WHERE id = ?", String.class, ticketId);
    }

    private String processInstanceId(long ticketId) {
        return jdbcTemplate.queryForObject("SELECT process_instance_id FROM app.ticket WHERE id = ?", String.class,
                ticketId);
    }

    /** Giao dịch viên tạo phiếu qua API thật. */
    private CreatedTicket createTicket(String json) throws Exception {
        MockMultipartFile data = new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE,
                json.getBytes(StandardCharsets.UTF_8));
        MockMultipartFile file = new MockMultipartFile("files", "giay-to.pdf", "application/pdf", PDF_CONTENT);
        MvcResult result = mockMvc.perform(multipart("/api/tickets").file(data).file(file).with(maker()).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        return new CreatedTicket(id, JsonPath.read(body, "$.code"));
    }

    private String blockJson(String accountNumber) {
        return """
                {"type": "PHONG_TOA", "accountNumber": "%s", "reason": "Khách báo mất thẻ", "confirmed": true}
                """.formatted(accountNumber);
    }

    private RequestPostProcessor maker() {
        return oidcLogin().idToken(token -> token.subject(makerKeycloakId))
                .authorities(new SimpleGrantedAuthority("ROLE_MAKER"));
    }

    private RequestPostProcessor checker() {
        return oidcLogin().idToken(token -> token.subject(checkerKeycloakId))
                .authorities(new SimpleGrantedAuthority("ROLE_CHECKER"));
    }

    private RequestPostProcessor admin() {
        return oidcLogin().idToken(token -> token.subject(ADMIN_KEYCLOAK_ID))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    private long createBranch() {
        int number = SEQUENCE.incrementAndGet();
        return jdbcTemplate.queryForObject("INSERT INTO app.branch (code, name, address, phone)"
                + " VALUES (?, ?, 'Địa chỉ giả', '0280000000') RETURNING id", Long.class, "MF" + number,
                "Chi nhánh test " + number);
    }

    private long createEmployee(String keycloakId, String email) {
        return jdbcTemplate.queryForObject("INSERT INTO app.employee (keycloak_id, email, full_name, branch_id, status)"
                + " VALUES (CAST(? AS uuid), ?, 'Nhân Viên Test', ?, 'ACTIVE') RETURNING id", Long.class, keycloakId,
                email, branchId);
    }

    private long createCustomer(String email) {
        String cccd = "0991" + String.format("%08d", SEQUENCE.incrementAndGet());
        return jdbcTemplate.queryForObject("INSERT INTO app.customer (cccd, full_name, date_of_birth, id_issue_date,"
                + " id_issue_place, phone, email, address, branch_id) VALUES (?, 'Khách Nhận Mail', '1990-01-01',"
                + " '2021-01-01', 'Nơi cấp giả', '0900000001', ?, 'Địa chỉ giả', ?) RETURNING id", Long.class, cccd,
                email, branchId);
    }

    /** Giao dịch viên tải file lô lên qua API thật rồi chờ luồng nền kiểm tra xong; trả id lô. */
    private long uploadBatch(List<ImportTestFiles.Customer> customers) throws Exception {
        String accountTypeCode = jdbcTemplate.queryForObject("SELECT code FROM app.account_type WHERE id = ?",
                String.class, accountTypeId);
        MockMultipartFile file = new MockMultipartFile("file", BATCH_FILE_NAME, XLSX_CONTENT_TYPE,
                ImportTestFiles.validFile(accountTypeCode, customers));
        MvcResult result = mockMvc.perform(multipart("/api/imports").file(file).with(maker()).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn();
        long batchId = ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.id")).longValue();
        waitUntil("lô " + batchId + " kiểm tra xong", () -> !"CHECKING".equals(batchStatus(batchId)));
        assertEquals("CHECKED", batchStatus(batchId));
        return batchId;
    }

    private String batchStatus(long batchId) {
        return jdbcTemplate.queryForObject("SELECT status FROM app.import_batch WHERE id = ?", String.class, batchId);
    }

    /** Gửi lô thành phiếu lô kèm đơn vị đề nghị; trả id và mã phiếu. */
    private CreatedTicket submitBatch(long batchId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/imports/" + batchId + "/submit").with(maker()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestingUnit\": \"" + REQUESTING_UNIT + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        return new CreatedTicket(((Number) JsonPath.read(body, "$.ticketId")).longValue(),
                JsonPath.read(body, "$.ticketCode"));
    }

    /** Các khách mới của một lô: CCCD 0997..., email riêng để biết mail tới đúng người. */
    private List<ImportTestFiles.Customer> batchCustomers(int count) {
        List<ImportTestFiles.Customer> customers = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            int number = SEQUENCE.incrementAndGet();
            customers.add(new ImportTestFiles.Customer("Khách Lô Mail " + number,
                    "0997" + String.format("%08d", number), "lo" + number + "@nhdemo.local"));
        }
        return customers;
    }

    /** Hồ sơ khách có sẵn CCCD của một dòng trong lô. */
    private void createCustomerWithCccd(String cccd) {
        jdbcTemplate.update("INSERT INTO app.customer (cccd, full_name, date_of_birth, id_issue_date, id_issue_place,"
                + " phone, email, address, branch_id) VALUES (?, 'Khách Phiếu Lẻ', '1990-01-01', '2021-01-01',"
                + " 'Nơi cấp giả', '0900000001', 'khach.le@nhdemo.local', 'Địa chỉ giả', ?)", cccd, branchId);
    }

    /** Tài khoản Hoạt động với số không trùng; trả số tài khoản. */
    private String createAccount(long customerId) {
        String accountNumber = "10297" + String.format("%05d", SEQUENCE.incrementAndGet());
        jdbcTemplate.update("INSERT INTO app.account (account_number, customer_id, account_type_id, branch_id,"
                + " status, opened_at, last_transaction_at) VALUES (?, ?, ?, ?, 'ACTIVE', CURRENT_DATE, CURRENT_DATE)",
                accountNumber, customerId, accountTypeId, branchId);
        return accountNumber;
    }

    private int count(String sql, Object... arguments) {
        return jdbcTemplate.queryForObject(sql, Integer.class, arguments);
    }

    /** Bucket giấy tờ của phiếu và bucket file Excel của import theo lô. */
    private void createBucketIfMissing() {
        for (String bucket : List.of("giay-to", "import")) {
            try {
                s3Client.headBucket(builder -> builder.bucket(bucket));
            } catch (NoSuchBucketException missing) {
                s3Client.createBucket(builder -> builder.bucket(bucket));
            }
        }
    }
}