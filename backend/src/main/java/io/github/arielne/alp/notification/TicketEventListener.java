package io.github.arielne.alp.notification;

import io.github.arielne.alp.common.BusinessException;
import io.github.arielne.alp.common.KafkaTopics;
import io.github.arielne.alp.common.OutboxEvents;
import io.github.arielne.alp.common.OutboxMessage;
import io.github.arielne.alp.importbatch.ImportBatchService;
import io.github.arielne.alp.ticket.TicketService;
import io.github.arielne.alp.ticket.TicketStatus;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Component;

/**
 * Nhận sự kiện về phiếu từ Kafka (topic ticket-events, group alp-notification trong application.yml) và gửi mail kết
 * quả (CN-24, spec phiếu mục 9 bước 3, mục 9.1).
 * @KafkaListener: Spring Kafka tự đọc topic trong một luồng riêng và gọi method này cho từng message, lần lượt theo
 * thứ tự. Method ném lỗi thì Spring Kafka đọc lại đúng message đó và gọi lại sau (NotificationKafkaConfig).
 * Địa chỉ người nhận bị từ chối thì bỏ qua mail đó, phiếu vẫn sang Hoàn tất (NotificationMailSender).
 * Kafka giao "ít nhất một lần": phiếu đã Hoàn tất thì bỏ qua sự kiện duyệt tới lần hai, không gửi mail lần nữa.
 * Phiếu lô (spec import mục 9): sự kiện TICKET_BATCH_APPROVED, mỗi khách 1 mail, người tạo 1 mail tổng kết.
 * notification chỉ đọc bảng của module khác (NotificationMapper) và gọi TicketService để ghi kết quả, không tự ghi bảng của module khác.
 */
@Component
@RequiredArgsConstructor
public class TicketEventListener {

    private static final Logger log = LoggerFactory.getLogger(TicketEventListener.class);

    private final OutboxMessageReader messageReader;
    private final NotificationMapper notificationMapper;
    private final TicketResultMailer ticketResultMailer;
    private final TicketService ticketService;
    private final ImportBatchService importBatchService;
    /**
     * Phiếu gần nhất đã gửi xong mail cho khách. Mail cho người tạo lỗi thì Spring Kafka gọi lại đúng sự kiện đó, nên
     * nhớ một phiếu là đủ để khách không nhận thêm mail giống hệt ở mỗi lần thử. Chỉ giữ trong bộ nhớ: backend tắt giữa
     * 2 mail thì lần sau gửi lại cả 2, chấp nhận (spec phiếu mục 9 bước 4).
     */
    private Long customerMailedTicketId;

    @KafkaListener(topics = KafkaTopics.TICKET_EVENTS)
    public void onTicketEvent(String message) {
        OutboxMessage event = messageReader.read(KafkaTopics.TICKET_EVENTS, message);
        if (event == null) {
            return;
        }
        long ticketId = event.payload().path("ticketId").asLong();
        TicketMailData ticket = notificationMapper.findTicketMail(ticketId);
        if (ticket == null) {
            log.warn("Sự kiện {} trỏ tới phiếu {} không có, bỏ qua", event.eventType(), ticketId);
            return;
        }
        try {
            handle(event.eventType(), ticket);
        } catch (MailException exception) {
            log.warn("Chưa gửi được mail của phiếu {}, Spring Kafka sẽ thử lại: {}", ticket.getCode(),
                    exception.getMessage());
            throw exception;
        }
    }

    private void handle(String eventType, TicketMailData ticket) {
        if (OutboxEvents.TICKET_APPROVED.equals(eventType)) {
            handleApproved(ticket);
            return;
        }
        if (OutboxEvents.TICKET_BATCH_APPROVED.equals(eventType)) {
            handleBatchApproved(ticket);
            return;
        }
        if (OutboxEvents.TICKET_REJECTED.equals(eventType)) {
            // Phiếu giữ Bị từ chối; không có gì để ghi thêm (spec phiếu mục 9 bước 3).
            ticketResultMailer.sendRejectedToCreator(ticket);
            return;
        }
        log.warn("Loại sự kiện {} của phiếu {} chưa có cách xử lý, bỏ qua", eventType, ticket.getCode());
    }

    /**
     * Phiếu được duyệt: gửi mail cho khách và người tạo, rồi nhờ ticket chuyển phiếu sang Hoàn tất. Phiếu không còn
     * Đã duyệt (đã Hoàn tất vì sự kiện tới lần hai) thì bỏ qua, không gửi mail. markMailSent trả 409 (phiếu vừa đổi
     * trạng thái) thì cũng bỏ qua: thử lại không làm phiếu quay về Đã duyệt được.
     */
    private void handleApproved(TicketMailData ticket) {
        if (!TicketStatus.APPROVED.name().equals(ticket.getStatus())) {
            log.info("Phiếu {} không còn Đã duyệt, bỏ qua sự kiện duyệt tới lần nữa", ticket.getCode());
            return;
        }
        boolean customerMailed = ticket.getId().equals(customerMailedTicketId)
                || ticketResultMailer.sendApprovedToCustomer(ticket);
        if (customerMailed) {
            customerMailedTicketId = ticket.getId();
        }
        boolean creatorMailed = ticketResultMailer.sendApprovedToCreator(ticket, customerMailed);
        int refusedMails = 0;
        if (!customerMailed) {
            refusedMails++;
        }
        if (!creatorMailed) {
            refusedMails++;
        }
        completeTicket(ticket, refusedMails);
    }

    /**
     * Phiếu lô được duyệt (spec import mục 9): gửi mail cho từng khách chưa nhận, đánh dấu ngay sau mỗi mail để lần
     * nhận sự kiện sau (gửi lỗi giữa chừng, Spring Kafka thử lại) chỉ gửi cho khách còn thiếu; rồi gửi mail tổng kết
     * cho người tạo và chuyển phiếu sang Hoàn tất. Mail tổng kết không có cờ riêng: lỗi sau bước đó thì người tạo có
     * thể nhận 2 lần, như mail của phiếu lẻ. Dòng có địa chỉ bị từ chối không được đánh dấu vì khách chưa có mail.
     * Địa chỉ bị tạm từ chối thì vẫn gửi cho các khách sau rồi mới báo lỗi để thử lại: những khách bị tạm từ chối cùng
     * chờ một lượt, không chờ nối đuôi nhau.
     */
    private void handleBatchApproved(TicketMailData ticket) {
        if (!TicketStatus.APPROVED.name().equals(ticket.getStatus())) {
            log.info("Phiếu {} không còn Đã duyệt, bỏ qua sự kiện duyệt tới lần nữa", ticket.getCode());
            return;
        }
        List<Integer> refusedRowNumbers = new ArrayList<>();
        RecipientRefusedForNowException refusedForNow = null;
        for (BatchMailRow row : notificationMapper.findBatchMailRows(ticket.getImportBatchId())) {
            try {
                if (ticketResultMailer.sendBatchAccountOpened(row, ticket.getCode())) {
                    importBatchService.markRowMailSent(row.getRowId());
                } else {
                    refusedRowNumbers.add(row.getRowNumber());
                }
            } catch (RecipientRefusedForNowException exception) {
                refusedForNow = exception;
            }
        }
        if (refusedForNow != null) {
            throw refusedForNow;
        }
        boolean creatorMailed = ticketResultMailer.sendBatchApprovedToCreator(ticket,
                notificationMapper.countBatchAccountsByType(ticket.getImportBatchId()), refusedRowNumbers);
        int refusedMails = refusedRowNumbers.size();
        if (!creatorMailed) {
            refusedMails++;
        }
        completeTicket(ticket, refusedMails);
    }

    /** Phiếu sang Hoàn tất; trả 409 (phiếu vừa đổi trạng thái) thì bỏ qua, thử lại cũng không đổi được. */
    private void completeTicket(TicketMailData ticket, int refusedMails) {
        try {
            ticketService.markMailSent(ticket.getId(), refusedMails);
        } catch (BusinessException exception) {
            log.info("Không chuyển được phiếu {} sang Hoàn tất: {}", ticket.getCode(), exception.getMessage());
        }
    }
}