package io.github.arielne.alp.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * Test nhanh cho NotificationMailSender (spec phiếu mục 9 bước 4, 5): địa chỉ bị từ chối thì bỏ qua, lỗi khác thì ném
 * ra để Spring Kafka thử lại. JavaMailSender chạy thật với máy chủ SMTP giả, để kiểm đúng loại lỗi thư viện mail ném.
 */
@ExtendWith(OutputCaptureExtension.class)
class NotificationMailSenderTest {

    private static final String RECIPIENT = "khach.binh@example.com";
    private static final String MAIL_NAME = "phiếu PYC-2026-0005 gửi khách";

    @Test
    @DisplayName("Máy chủ mail nhận mail: trả true")
    void acceptedMailReturnsTrue() throws IOException {
        try (FakeSmtpServer server = FakeSmtpServer.accepting()) {
            assertTrue(send(server, RECIPIENT));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"550 5.1.1 <khach.binh@example.com>: User unknown",
            "501 5.1.3 Bad recipient address syntax", "552 5.2.2 Mailbox full", "554 5.7.1 Recipient refused"})
    @DisplayName("Địa chỉ người nhận bị từ chối hẳn (5xx): trả false, không ném lỗi, log có mã phiếu, không có địa chỉ")
    void refusedRecipientIsSkipped(String reply, CapturedOutput output) throws IOException {
        try (FakeSmtpServer server = FakeSmtpServer.refusingRecipient(reply)) {
            assertFalse(send(server, RECIPIENT));
        }
        assertTrue(output.getAll().contains("Bỏ qua mail " + MAIL_NAME
                + ": máy chủ mail từ chối địa chỉ người nhận (mã " + reply.substring(0, 3) + ")"), output.getAll());
        assertFalse(output.getAll().contains(RECIPIENT));
    }

    @Test
    @DisplayName("Địa chỉ sai dạng, thư viện mail không đọc được: trả false, không ném lỗi")
    void unreadableAddressIsSkipped() throws IOException {
        try (FakeSmtpServer server = FakeSmtpServer.accepting()) {
            assertFalse(send(server, "khach binh@@example.com"));
        }
    }

    @Test
    @DisplayName("Địa chỉ bị tạm từ chối (4xx): ném lỗi để Spring Kafka gửi lại sau; lỗi ném ra không kèm địa chỉ, vì"
            + " Spring Kafka ghi nó vào log")
    void temporaryRefusalIsRetriedWithoutAddress() throws IOException {
        try (FakeSmtpServer server = FakeSmtpServer.refusingRecipient(
                "450 4.2.1 <khach.binh@example.com>: Recipient address rejected: try again later")) {
            MailSendException exception = assertThrows(RecipientRefusedForNowException.class,
                    () -> send(server, RECIPIENT));

            assertEquals("máy chủ mail tạm từ chối địa chỉ người nhận (mã 450)", exception.getMessage());
            assertFalse(stackTraceOf(exception).contains(RECIPIENT));
        }
    }

    @Test
    @DisplayName("Địa chỉ bị tạm từ chối 20 lần (khoảng 15 phút): bỏ qua mail đó để các mail sau đi tiếp; máy chủ nhận"
            + " được một lần thì đếm lại từ đầu")
    void endlessTemporaryRefusalIsSkipped() throws IOException {
        JavaMailSenderImpl connection = new JavaMailSenderImpl();
        NotificationMailSender mailSender = new NotificationMailSender(connection);
        try (FakeSmtpServer refusing = FakeSmtpServer.refusingRecipient("452 4.2.2 Mailbox full");
                FakeSmtpServer accepting = FakeSmtpServer.accepting()) {
            connect(connection, refusing);
            for (int attempt = 1; attempt < NotificationMailSender.MAX_TEMPORARY_REFUSALS; attempt++) {
                assertThrows(RecipientRefusedForNowException.class, () -> send(mailSender, RECIPIENT));
            }

            // Từ lần thứ 20 thì bỏ qua, kể cả khi Spring Kafka còn gọi lại vì một mail khác của cùng phiếu
            assertFalse(send(mailSender, RECIPIENT));
            assertFalse(send(mailSender, RECIPIENT));

            connect(connection, accepting);
            assertTrue(send(mailSender, RECIPIENT));
            connect(connection, refusing);
            assertThrows(RecipientRefusedForNowException.class, () -> send(mailSender, RECIPIENT));
        }
    }

    @Test
    @DisplayName("Máy chủ mail từ chối người gửi (cấu hình sai, không phải do khách): ném lỗi để gửi lại khi đã sửa")
    void refusedSenderIsRetried() throws IOException {
        try (FakeSmtpServer server = FakeSmtpServer.refusingSender("553 5.7.1 Sender not allowed")) {
            MailSendException exception = assertThrows(MailSendException.class, () -> send(server, RECIPIENT));

            assertFalse(stackTraceOf(exception).contains(RECIPIENT));
        }
    }

    @Test
    @DisplayName("Không nối được máy chủ mail: ném lỗi để Spring Kafka gửi lại sau")
    void unreachableServerIsRetried() throws IOException {
        // Chuẩn bị: máy chủ đã tắt, cổng không còn ai nghe
        FakeSmtpServer server = FakeSmtpServer.accepting();
        server.close();

        // Chạy và kiểm tra kết quả: vẫn nói được là lỗi kết nối
        MailSendException exception = assertThrows(MailSendException.class, () -> send(server, RECIPIENT));
        assertEquals("máy chủ mail chưa nhận mail (ConnectException)", exception.getMessage());
    }

    private boolean send(FakeSmtpServer server, String to) {
        JavaMailSenderImpl connection = new JavaMailSenderImpl();
        connect(connection, server);
        return send(new NotificationMailSender(connection), to);
    }

    private boolean send(NotificationMailSender mailSender, String to) {
        return mailSender.send(to, "Kết quả yêu cầu Phong tỏa", "Nội dung", MAIL_NAME);
    }

    private void connect(JavaMailSenderImpl connection, FakeSmtpServer server) {
        connection.setHost(server.host());
        connection.setPort(server.port());
    }

    /** Mọi dòng log sẽ có khi ghi exception này, kể cả các lỗi nguyên nhân bên trong. */
    private String stackTraceOf(Exception exception) {
        StringWriter text = new StringWriter();
        exception.printStackTrace(new PrintWriter(text));
        return text.toString();
    }
}
