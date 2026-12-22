package io.github.arielne.alp.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.time.Duration;
import java.util.Properties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * Thời gian chờ máy chủ mail trong application.yml (spec phiếu mục 9.1). Không có thì máy chủ mail nhận kết nối rồi im
 * lặng sẽ giữ luồng đọc Kafka đứng mãi. contextRunner nạp application.yml thật và chỉ tạo phần gửi mail của Spring
 * Boot, không cần database hay Kafka.
 */
class MailTimeoutTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class));

    @Test
    @DisplayName("application.yml đặt thời gian chờ khi nối, khi chờ trả lời và khi ghi")
    void applicationSetsEveryTimeout() {
        contextRunner.run(context -> {
            Properties properties = context.getBean(JavaMailSenderImpl.class).getJavaMailProperties();
            assertEquals("5000", properties.getProperty("mail.smtp.connectiontimeout"));
            assertEquals("30000", properties.getProperty("mail.smtp.timeout"));
            assertEquals("30000", properties.getProperty("mail.smtp.writetimeout"));
        });
    }

    @Test
    @DisplayName("Máy chủ mail nhận kết nối rồi im lặng: hết giờ chờ thì báo lỗi để Spring Kafka gửi lại")
    void silentServerFailsAfterTimeout() throws IOException {
        try (FakeSmtpServer server = FakeSmtpServer.silent()) {
            // Rút thời gian chờ trả lời xuống 0,3 giây để test chạy nhanh
            contextRunner.withPropertyValues("spring.mail.host=" + server.host(), "spring.mail.port=" + server.port(),
                    "spring.mail.properties.mail.smtp.timeout=300").run(context -> {
                        NotificationMailSender mailSender = new NotificationMailSender(
                                context.getBean(JavaMailSenderImpl.class));
                        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> assertThrows(MailSendException.class,
                                () -> mailSender.send("khach.binh@example.com", "Tiêu đề", "Nội dung", "thử")));
                    });
        }
    }
}
