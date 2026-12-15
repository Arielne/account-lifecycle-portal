package io.github.arielne.alp.notification;

import io.github.arielne.alp.account.AccountStatus;
import io.github.arielne.alp.ticket.TicketType;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * Mail kết quả phiếu (CN-24, spec phiếu mục 9 bước 3), gửi bằng Spring Mail tới Mailpit. Mail không có số CCCD.
 * Gửi lỗi (Mailpit tắt...) thì ném lỗi ra ngoài để Spring Kafka đọc lại sự kiện và gửi lại sau.
 * Tên loại phiếu và trạng thái lấy từ enum TicketType, AccountStatus, để mail ghi đúng chữ như trên màn hình.
 */
@Component
@RequiredArgsConstructor
public class TicketResultMailer {

    private final JavaMailSender mailSender;

    /** Mail cho khách: yêu cầu đã được duyệt, tài khoản hiện ở trạng thái mới. */
    public void sendApprovedToCustomer(TicketMailData ticket) {
        String body = "Kính gửi Quý khách " + ticket.getCustomerName() + ",\n\n"
                + "Yêu cầu " + typeLabel(ticket) + " của Quý khách đã được duyệt. Tài khoản "
                + ticket.getAccountNumber() + " hiện ở trạng thái " + statusLabel(ticket.getToStatus()) + ".\n"
                + "Mã yêu cầu: " + ticket.getCode() + "\n\n"
                + NotificationMail.SIGNATURE;
        send(ticket.getCustomerEmail(), "Kết quả yêu cầu " + typeLabel(ticket), body);
    }

    /** Mail cho người tạo phiếu: phiếu đã được duyệt, tài khoản đã chuyển trạng thái, khách đã nhận mail. */
    public void sendApprovedToCreator(TicketMailData ticket) {
        String body = "Chào " + ticket.getCreatorName() + ",\n\n"
                + "Phiếu " + ticket.getCode() + " (" + typeLabel(ticket) + ", tài khoản " + ticket.getAccountNumber()
                + ") đã được duyệt. Tài khoản đã chuyển " + statusLabel(ticket.getFromStatus()) + " → "
                + statusLabel(ticket.getToStatus()) + ". Hệ thống đã gửi mail báo kết quả cho khách hàng.\n\n"
                + NotificationMail.SIGNATURE;
        send(ticket.getCreatorEmail(), "Phiếu " + ticket.getCode() + " đã được duyệt", body);
    }

    /**
     * Mail cho người tạo phiếu: phiếu bị từ chối kèm lý do, cần sửa và gửi lại hoặc hủy phiếu. Phiếu lô ghi tên file,
     * số khách; phiếu lô do hệ thống trả về (spec import mục 8.2) thì lý do là danh sách dòng hỏng.
     */
    public void sendRejectedToCreator(TicketMailData ticket) {
        if (ticket.isBatch()) {
            sendBatchRejectedToCreator(ticket);
            return;
        }
        String body = "Chào " + ticket.getCreatorName() + ",\n\n"
                + "Phiếu " + ticket.getCode() + " (" + typeLabel(ticket) + ", tài khoản " + ticket.getAccountNumber()
                + ") bị từ chối với lý do:\n" + ticket.getRejectReason() + "\n\n"
                + "Vui lòng sửa và gửi lại phiếu, hoặc hủy phiếu trên Admin Portal.\n\n"
                + NotificationMail.SIGNATURE;
        send(ticket.getCreatorEmail(), "Phiếu " + ticket.getCode() + " bị từ chối", body);
    }

    /** Mail cho một khách của phiếu lô (spec import mục 9 bước 3): tài khoản đã mở, không có CCCD. */
    public void sendBatchAccountOpened(BatchMailRow row, String ticketCode) {
        String body = "Kính gửi Quý khách " + row.getCustomerName() + ",\n\n"
                + "Tài khoản " + row.getAccountNumber() + " (" + row.getAccountTypeName() + ") của Quý khách đã được mở"
                + " và đang ở trạng thái " + AccountStatus.ACTIVE.getLabel() + ".\n"
                + "Mã yêu cầu: " + ticketCode + "\n\n"
                + NotificationMail.SIGNATURE;
        send(row.getCustomerEmail(), "Tài khoản " + row.getAccountNumber() + " đã được mở", body);
    }

    /**
     * Mail tổng kết cho người tạo phiếu lô (spec import mục 9 bước 4, I12): mã phiếu, tên file, đơn vị đề nghị, số tài
     * khoản đã tạo theo từng loại.
     */
    public void sendBatchApprovedToCreator(TicketMailData ticket, List<BatchMailTypeCount> accountTypes) {
        long total = 0;
        StringBuilder lines = new StringBuilder();
        for (BatchMailTypeCount accountType : accountTypes) {
            total += accountType.getCount();
            lines.append("- ").append(accountType.getName()).append(": ").append(accountType.getCount()).append('\n');
        }
        String body = "Chào " + ticket.getCreatorName() + ",\n\n"
                + "Phiếu " + ticket.getCode() + " (" + batchSummary(ticket) + ") đã được duyệt. Hệ thống đã mở "
                + total + " tài khoản:\n" + lines
                + "Hệ thống đã gửi mail báo kết quả cho từng khách hàng.\n\n"
                + NotificationMail.SIGNATURE;
        send(ticket.getCreatorEmail(), "Phiếu " + ticket.getCode() + " đã được duyệt", body);
    }

    private void sendBatchRejectedToCreator(TicketMailData ticket) {
        String reason;
        if (ticket.isRejectedBySystem()) {
            reason = ") được hệ thống trả về vì có dòng không còn hợp lệ lúc duyệt:\n";
        } else {
            reason = ") bị từ chối với lý do:\n";
        }
        String body = "Chào " + ticket.getCreatorName() + ",\n\n"
                + "Phiếu " + ticket.getCode() + " (" + batchSummary(ticket) + reason + ticket.getRejectReason()
                + "\n\n"
                + "Vui lòng xem lại danh sách khách của phiếu, bỏ dòng cần bỏ rồi gửi lại, hoặc hủy phiếu trên"
                + " Admin Portal.\n\n"
                + NotificationMail.SIGNATURE;
        send(ticket.getCreatorEmail(), "Phiếu " + ticket.getCode() + " bị từ chối", body);
    }

    /** "Mở tài khoản theo lô · 186 khách · danh-sach.xlsx", thêm đơn vị đề nghị nếu có. */
    private String batchSummary(TicketMailData ticket) {
        String summary = typeLabel(ticket) + " · " + ticket.getBatchRowCount() + " khách · "
                + ticket.getBatchFileName();
        if (ticket.getRequestingUnit() != null) {
            summary += " · đơn vị đề nghị " + ticket.getRequestingUnit();
        }
        return summary;
    }

    private void send(String to, String subject, String body) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(NotificationMail.FROM_ADDRESS);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(body);
        mailSender.send(message);
    }

    /**
     * Tên loại phiếu như trên màn: Gỡ phong tỏa cho tài khoản Ngủ đông gọi là "Kích hoạt lại". Phiếu lô không có
     * trạng thái đầu.
     */
    private String typeLabel(TicketMailData ticket) {
        AccountStatus fromStatus = null;
        if (ticket.getFromStatus() != null) {
            fromStatus = AccountStatus.valueOf(ticket.getFromStatus());
        }
        return TicketType.valueOf(ticket.getType()).labelFor(fromStatus);
    }

    private String statusLabel(String status) {
        return AccountStatus.valueOf(status).getLabel();
    }
}