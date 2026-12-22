package io.github.arielne.alp.notification;

import lombok.RequiredArgsConstructor;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * Gửi từng mail cho cả module notification, tách 2 loại lỗi (spec phiếu mục 9 bước 4, 5):
 * - Địa chỉ người nhận bị từ chối: gửi lại bao nhiêu lần cũng vậy, nên ghi log rồi bỏ qua mail đó. Ném lỗi ở đây thì
 *   Spring Kafka đọc lại mãi một sự kiện, mọi mail xếp sau không đi được.
 * - Lỗi khác (không nối được máy chủ mail, sai mật khẩu, máy chủ báo bận): ném ra để Spring Kafka thử lại sau.
 */
@Component
@RequiredArgsConstructor
public class NotificationMailSender {

    private static final Logger log = LoggerFactory.getLogger(NotificationMailSender.class);
    /** Mã trả lời SMTP từ 500 là từ chối hẳn; mã 4xx là tạm từ chối (máy chủ bận), gửi lại sau có thể được. */
    private static final int PERMANENT_REFUSAL = 500;

    private final JavaMailSender mailSender;

    /**
     * Trả true khi máy chủ mail đã nhận mail, false khi địa chỉ bị từ chối và mail được bỏ qua. mailName là cách gọi
     * mail trong log, chỉ gồm mã phiếu hoặc id. Không ghi địa chỉ và câu trả lời của máy chủ mail vào log, vì câu đó
     * thường nhắc lại địa chỉ (spec phiếu mục 11.3).
     */
    public boolean send(String to, String subject, String body, String mailName) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(NotificationMail.FROM_ADDRESS);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(body);
        try {
            mailSender.send(message);
            return true;
        } catch (MailParseException exception) {
            log.warn("Bỏ qua mail {}: địa chỉ người nhận sai dạng", mailName);
            return false;
        } catch (MailSendException exception) {
            Integer refusalCode = refusalCodeOf(exception);
            if (refusalCode == null) {
                throw exception;
            }
            log.warn("Bỏ qua mail {}: máy chủ mail từ chối địa chỉ người nhận (mã {})", mailName, refusalCode);
            return false;
        }
    }

    /**
     * Mã máy chủ mail trả về khi từ chối hẳn địa chỉ người nhận; null khi lỗi không phải do địa chỉ. Lỗi về địa chỉ
     * (SMTPAddressFailedException của thư viện mail) nằm trong chuỗi nguyên nhân của MailSendException.
     */
    private Integer refusalCodeOf(MailSendException exception) {
        for (Exception failure : exception.getMessageExceptions()) {
            Throwable cause = failure;
            while (cause != null) {
                if (cause instanceof SMTPAddressFailedException refused
                        && refused.getReturnCode() >= PERMANENT_REFUSAL) {
                    return refused.getReturnCode();
                }
                cause = cause.getCause();
            }
        }
        return null;
    }
}
