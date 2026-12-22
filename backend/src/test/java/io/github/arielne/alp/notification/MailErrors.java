package io.github.arielne.alp.notification;

import jakarta.mail.SendFailedException;
import java.util.Map;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.springframework.mail.MailSendException;

/** Lỗi gửi mail dựng sẵn cho test dùng JavaMailSender mock. */
final class MailErrors {

    private MailErrors() {
    }

    /**
     * Lỗi khi máy chủ mail từ chối hẳn địa chỉ người nhận, đúng dạng thư viện mail ném ra: MailSendException →
     * SendFailedException → SMTPAddressFailedException có mã 550 (NotificationMailSenderTest kiểm dạng này với kết nối
     * thật).
     */
    static MailSendException refusedAddress(String address) {
        SMTPAddressFailedException refused = new SMTPAddressFailedException(null, "RCPT TO:<" + address + ">", 550,
                "550 5.1.1 User unknown");
        return new MailSendException(Map.of("mail", new SendFailedException("Invalid Addresses", refused)));
    }
}
