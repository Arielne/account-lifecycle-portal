package io.github.arielne.alp.notification;

import org.springframework.mail.MailSendException;

/**
 * Máy chủ mail tạm từ chối địa chỉ người nhận (mã 4xx: hộp thư đầy, máy chủ bận): lát nữa gửi lại có thể được. Tách
 * khỏi MailSendException để phiếu lô biết đây là lỗi của riêng một khách, các khách khác vẫn gửi được.
 */
class RecipientRefusedForNowException extends MailSendException {

    RecipientRefusedForNowException(int refusalCode) {
        super("máy chủ mail tạm từ chối địa chỉ người nhận (mã " + refusalCode + ")");
    }
}
