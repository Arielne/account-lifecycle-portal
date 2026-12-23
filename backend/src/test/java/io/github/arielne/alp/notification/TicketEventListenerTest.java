package io.github.arielne.alp.notification;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.arielne.alp.common.BusinessException;
import io.github.arielne.alp.importbatch.ImportBatchService;
import io.github.arielne.alp.ticket.TicketService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailSendException;

/**
 * Test nhanh cho TicketEventListener (spec phiếu mục 9 bước 3, mục 9.1): duyệt thì gửi 2 mail rồi mới Hoàn tất phiếu,
 * từ chối thì gửi 1 mail, sự kiện tới lần hai không gửi lại, gửi lỗi thì ném lỗi để Spring Kafka thử lại, địa chỉ bị
 * từ chối thì vẫn đi tiếp. Phiếu lô (spec import mục 9): mỗi khách 1 mail, đánh dấu ngay sau mỗi mail, rồi mail tổng
 * kết và Hoàn tất.
 * NotificationMapper, TicketResultMailer, TicketService, ImportBatchService là mock; OutboxMessageReader chạy thật,
 * đọc đúng dạng message.
 */
class TicketEventListenerTest {

    private static final String APPROVED_MESSAGE = """
            {"eventType": "TICKET_APPROVED", "payload": {"ticketId": 5, "ticketCode": "PYC-2026-0005"}}""";
    private static final String REJECTED_MESSAGE = """
            {"eventType": "TICKET_REJECTED", "payload": {"ticketId": 5, "ticketCode": "PYC-2026-0005"}}""";
    private static final String BATCH_APPROVED_MESSAGE = """
            {"eventType": "TICKET_BATCH_APPROVED", "payload": {"ticketId": 5, "ticketCode": "PYC-2026-0005"}}""";

    private NotificationMapper notificationMapper;
    private TicketResultMailer ticketResultMailer;
    private TicketService ticketService;
    private ImportBatchService importBatchService;
    private TicketEventListener listener;

    @BeforeEach
    void setUp() {
        notificationMapper = mock(NotificationMapper.class);
        ticketResultMailer = mock(TicketResultMailer.class);
        ticketService = mock(TicketService.class);
        importBatchService = mock(ImportBatchService.class);
        listener = new TicketEventListener(new OutboxMessageReader(new ObjectMapper()), notificationMapper,
                ticketResultMailer, ticketService, importBatchService);
        // Mặc định máy chủ mail nhận mọi mail
        when(ticketResultMailer.sendApprovedToCustomer(any())).thenReturn(true);
        when(ticketResultMailer.sendApprovedToCreator(any(), anyBoolean())).thenReturn(true);
        when(ticketResultMailer.sendBatchAccountOpened(any(), any())).thenReturn(true);
        when(ticketResultMailer.sendBatchApprovedToCreator(any(), any(), any())).thenReturn(true);
    }

    @Test
    @DisplayName("Phiếu được duyệt: gửi mail cho khách, cho người tạo, rồi mới chuyển phiếu sang Hoàn tất")
    void approvedEventSendsTwoMailsThenCompletesTicket() {
        // Chuẩn bị
        TicketMailData ticket = ticket("APPROVED");
        when(notificationMapper.findTicketMail(5L)).thenReturn(ticket);

        // Chạy
        listener.onTicketEvent(APPROVED_MESSAGE);

        // Kiểm tra kết quả
        InOrder inOrder = inOrder(ticketResultMailer, ticketService);
        inOrder.verify(ticketResultMailer).sendApprovedToCustomer(ticket);
        inOrder.verify(ticketResultMailer).sendApprovedToCreator(ticket, true);
        inOrder.verify(ticketService).markMailSent(5L, 0);
    }

    @Test
    @DisplayName("Địa chỉ của khách bị từ chối: mail cho người tạo báo khách chưa nhận, phiếu vẫn sang Hoàn tất")
    void refusedCustomerAddressStillCompletesTicket() {
        // Chuẩn bị
        TicketMailData ticket = ticket("APPROVED");
        when(notificationMapper.findTicketMail(5L)).thenReturn(ticket);
        when(ticketResultMailer.sendApprovedToCustomer(ticket)).thenReturn(false);

        // Chạy
        listener.onTicketEvent(APPROVED_MESSAGE);

        // Kiểm tra kết quả
        verify(ticketResultMailer).sendApprovedToCreator(ticket, false);
        verify(ticketService).markMailSent(5L, 1);
    }

    @Test
    @DisplayName("Địa chỉ của cả khách và người tạo bị từ chối: phiếu vẫn sang Hoàn tất")
    void refusedCreatorAddressStillCompletesTicket() {
        // Chuẩn bị
        TicketMailData ticket = ticket("APPROVED");
        when(notificationMapper.findTicketMail(5L)).thenReturn(ticket);
        when(ticketResultMailer.sendApprovedToCustomer(ticket)).thenReturn(false);
        when(ticketResultMailer.sendApprovedToCreator(ticket, false)).thenReturn(false);

        // Chạy
        listener.onTicketEvent(APPROVED_MESSAGE);

        // Kiểm tra kết quả
        verify(ticketService).markMailSent(5L, 2);
    }

    @Test
    @DisplayName("Sự kiện duyệt tới lần hai, phiếu đã Hoàn tất: không gửi mail lần nữa")
    void approvedEventForCompletedTicketIsSkipped() {
        // Chuẩn bị
        when(notificationMapper.findTicketMail(5L)).thenReturn(ticket("COMPLETED"));

        // Chạy
        listener.onTicketEvent(APPROVED_MESSAGE);

        // Kiểm tra kết quả
        verifyNoInteractions(ticketResultMailer, ticketService);
    }

    @Test
    @DisplayName("Phiếu vừa đổi trạng thái nên Hoàn tất báo 409: bỏ qua, không ném lỗi để Kafka thử lại")
    void conflictWhenCompletingIsIgnored() {
        // Chuẩn bị
        when(notificationMapper.findTicketMail(5L)).thenReturn(ticket("APPROVED"));
        doThrow(new BusinessException(HttpStatus.CONFLICT, "Phiếu PYC-2026-0005 không còn Đã duyệt"))
                .when(ticketService).markMailSent(5L, 0);

        // Chạy
        listener.onTicketEvent(APPROVED_MESSAGE);

        // Kiểm tra kết quả: 2 mail đã gửi, lỗi không đi ra ngoài
        verify(ticketResultMailer).sendApprovedToCustomer(any());
        verify(ticketResultMailer).sendApprovedToCreator(any(), anyBoolean());
    }

    @Test
    @DisplayName("Gửi mail lỗi (Mailpit tắt): ném lỗi ra để Spring Kafka thử lại, phiếu chưa sang Hoàn tất")
    void mailErrorIsThrownSoKafkaRetries() {
        // Chuẩn bị
        TicketMailData ticket = ticket("APPROVED");
        when(notificationMapper.findTicketMail(5L)).thenReturn(ticket);
        doThrow(new MailSendException("Mailpit tắt")).when(ticketResultMailer).sendApprovedToCustomer(ticket);

        // Chạy
        assertThrows(MailSendException.class, () -> listener.onTicketEvent(APPROVED_MESSAGE));

        // Kiểm tra kết quả
        verify(ticketService, never()).markMailSent(anyLong(), anyInt());
    }

    @Test
    @DisplayName("Mail cho người tạo lỗi, Spring Kafka gọi lại nhiều lần: khách chỉ nhận mail một lần; phiếu sau vẫn"
            + " gửi cho khách bình thường")
    void retryForCreatorDoesNotMailCustomerAgain() {
        // Chuẩn bị: mail cho người tạo lỗi 2 lần đầu
        TicketMailData ticket = ticket("APPROVED");
        TicketMailData nextTicket = ticket("APPROVED");
        nextTicket.setId(6L);
        when(notificationMapper.findTicketMail(5L)).thenReturn(ticket);
        when(notificationMapper.findTicketMail(6L)).thenReturn(nextTicket);
        when(ticketResultMailer.sendApprovedToCreator(ticket, true)).thenThrow(new MailSendException("Mailpit tắt"))
                .thenThrow(new MailSendException("Mailpit tắt")).thenReturn(true);

        // Chạy
        assertThrows(MailSendException.class, () -> listener.onTicketEvent(APPROVED_MESSAGE));
        assertThrows(MailSendException.class, () -> listener.onTicketEvent(APPROVED_MESSAGE));
        listener.onTicketEvent(APPROVED_MESSAGE);
        listener.onTicketEvent(APPROVED_MESSAGE.replace("5,", "6,"));

        // Kiểm tra kết quả
        verify(ticketResultMailer, times(1)).sendApprovedToCustomer(ticket);
        verify(ticketService).markMailSent(5L, 0);
        verify(ticketResultMailer, times(1)).sendApprovedToCustomer(nextTicket);
        verify(ticketService).markMailSent(6L, 0);
    }

    @Test
    @DisplayName("Phiếu bị từ chối: chỉ gửi mail cho người tạo, phiếu giữ Bị từ chối")
    void rejectedEventSendsMailToCreator() {
        // Chuẩn bị
        TicketMailData ticket = ticket("REJECTED");
        when(notificationMapper.findTicketMail(5L)).thenReturn(ticket);

        // Chạy
        listener.onTicketEvent(REJECTED_MESSAGE);

        // Kiểm tra kết quả
        verify(ticketResultMailer).sendRejectedToCreator(ticket);
        verify(ticketResultMailer, never()).sendApprovedToCustomer(any());
        verifyNoInteractions(ticketService);
    }

    @Test
    @DisplayName("Import, test 16: phiếu lô được duyệt thì mỗi khách 1 mail, đánh dấu ngay, rồi tổng kết, Hoàn tất")
    void batchApprovedEventSendsOneMailPerRowThenSummary() {
        // Chuẩn bị
        TicketMailData ticket = batchTicket("APPROVED");
        BatchMailRow first = batchRow(31L, "1030000001");
        BatchMailRow second = batchRow(32L, "1030000002");
        List<BatchMailTypeCount> accountTypes = List.of(new BatchMailTypeCount());
        when(notificationMapper.findTicketMail(5L)).thenReturn(ticket);
        when(notificationMapper.findBatchMailRows(9L)).thenReturn(List.of(first, second));
        when(notificationMapper.countBatchAccountsByType(9L)).thenReturn(accountTypes);

        // Chạy
        listener.onTicketEvent(BATCH_APPROVED_MESSAGE);

        // Kiểm tra kết quả
        InOrder inOrder = inOrder(ticketResultMailer, importBatchService, ticketService);
        inOrder.verify(ticketResultMailer).sendBatchAccountOpened(first, "PYC-2026-0005");
        inOrder.verify(importBatchService).markRowMailSent(31L);
        inOrder.verify(ticketResultMailer).sendBatchAccountOpened(second, "PYC-2026-0005");
        inOrder.verify(importBatchService).markRowMailSent(32L);
        inOrder.verify(ticketResultMailer).sendBatchApprovedToCreator(ticket, accountTypes, List.of());
        inOrder.verify(ticketService).markMailSent(5L, 0);
        verify(ticketResultMailer, never()).sendApprovedToCustomer(any());
    }

    @Test
    @DisplayName("Phiếu lô có địa chỉ bị từ chối: dòng đó không đánh dấu, khách sau vẫn nhận mail, mail tổng kết nêu số"
            + " dòng, phiếu sang Hoàn tất")
    void refusedBatchAddressIsReportedInSummary() {
        // Chuẩn bị
        TicketMailData ticket = batchTicket("APPROVED");
        BatchMailRow first = batchRow(31L, "1030000001");
        BatchMailRow second = batchRow(32L, "1030000002");
        List<BatchMailTypeCount> accountTypes = List.of(new BatchMailTypeCount());
        when(notificationMapper.findTicketMail(5L)).thenReturn(ticket);
        when(notificationMapper.findBatchMailRows(9L)).thenReturn(List.of(first, second));
        when(notificationMapper.countBatchAccountsByType(9L)).thenReturn(accountTypes);
        when(ticketResultMailer.sendBatchAccountOpened(first, "PYC-2026-0005")).thenReturn(false);

        // Chạy
        listener.onTicketEvent(BATCH_APPROVED_MESSAGE);

        // Kiểm tra kết quả: dòng 31 của bảng là dòng 2 trong file (xem batchRow)
        verify(importBatchService, never()).markRowMailSent(31L);
        verify(importBatchService).markRowMailSent(32L);
        verify(ticketResultMailer).sendBatchApprovedToCreator(ticket, accountTypes, List.of(2));
        verify(ticketService).markMailSent(5L, 1);
    }

    @Test
    @DisplayName("Import, test 16: mail khách thứ hai lỗi thì dòng đầu đã đánh dấu, dòng sau chưa, phiếu chưa Hoàn tất")
    void batchMailErrorKeepsSentRowsMarked() {
        // Chuẩn bị
        BatchMailRow first = batchRow(31L, "1030000001");
        BatchMailRow second = batchRow(32L, "1030000002");
        when(notificationMapper.findTicketMail(5L)).thenReturn(batchTicket("APPROVED"));
        when(notificationMapper.findBatchMailRows(9L)).thenReturn(List.of(first, second));
        doThrow(new MailSendException("Mailpit tắt")).when(ticketResultMailer)
                .sendBatchAccountOpened(second, "PYC-2026-0005");

        // Chạy
        assertThrows(MailSendException.class, () -> listener.onTicketEvent(BATCH_APPROVED_MESSAGE));

        // Kiểm tra kết quả: lần Kafka đọc lại, findBatchMailRows chỉ còn dòng 32
        verify(importBatchService).markRowMailSent(31L);
        verify(importBatchService, never()).markRowMailSent(32L);
        verify(ticketResultMailer, never()).sendBatchApprovedToCreator(any(), any(), any());
        verify(ticketService, never()).markMailSent(anyLong(), anyInt());
    }

    @Test
    @DisplayName("Phiếu lô có địa chỉ bị tạm từ chối: các khách sau vẫn nhận mail ngay, lần thử lại chỉ gửi cho khách"
            + " còn thiếu rồi mới tổng kết")
    void temporaryRefusalDoesNotDelayOtherCustomers() {
        // Chuẩn bị: khách đầu bị tạm từ chối ở lần gửi đầu
        TicketMailData ticket = batchTicket("APPROVED");
        BatchMailRow first = batchRow(31L, "1030000001");
        BatchMailRow second = batchRow(32L, "1030000002");
        when(notificationMapper.findTicketMail(5L)).thenReturn(ticket);
        when(notificationMapper.findBatchMailRows(9L)).thenReturn(List.of(first, second)).thenReturn(List.of(first));
        when(ticketResultMailer.sendBatchAccountOpened(first, "PYC-2026-0005"))
                .thenThrow(new RecipientRefusedForNowException(450)).thenReturn(true);

        // Chạy, kiểm tra kết quả: lần đầu
        assertThrows(MailSendException.class, () -> listener.onTicketEvent(BATCH_APPROVED_MESSAGE));
        verify(importBatchService).markRowMailSent(32L);
        verify(importBatchService, never()).markRowMailSent(31L);
        verify(ticketResultMailer, never()).sendBatchApprovedToCreator(any(), any(), any());

        // Lần thử lại
        listener.onTicketEvent(BATCH_APPROVED_MESSAGE);
        verify(ticketResultMailer, times(1)).sendBatchAccountOpened(second, "PYC-2026-0005");
        verify(importBatchService).markRowMailSent(31L);
        verify(ticketService).markMailSent(5L, 0);
    }

    @Test
    @DisplayName("Sự kiện duyệt phiếu lô tới lần hai, phiếu đã Hoàn tất: không gửi mail nào")
    void batchApprovedEventForCompletedTicketIsSkipped() {
        // Chuẩn bị
        when(notificationMapper.findTicketMail(5L)).thenReturn(batchTicket("COMPLETED"));

        // Chạy
        listener.onTicketEvent(BATCH_APPROVED_MESSAGE);

        // Kiểm tra kết quả
        verify(notificationMapper, never()).findBatchMailRows(anyLong());
        verifyNoInteractions(ticketResultMailer, ticketService, importBatchService);
    }

    @Test
    @DisplayName("Message không phải JSON đúng dạng, hoặc trỏ tới phiếu không có: bỏ qua, không ném lỗi")
    void brokenMessageOrMissingTicketIsSkipped() {
        // Chuẩn bị
        when(notificationMapper.findTicketMail(5L)).thenReturn(null);

        // Chạy
        listener.onTicketEvent("không phải JSON");
        listener.onTicketEvent("{\"eventType\": \"TICKET_APPROVED\"}");
        listener.onTicketEvent(APPROVED_MESSAGE);

        // Kiểm tra kết quả: chỉ message đúng dạng mới đi tới bước đọc phiếu
        verify(notificationMapper).findTicketMail(5L);
        verifyNoInteractions(ticketResultMailer, ticketService);
    }

    private TicketMailData ticket(String status) {
        TicketMailData ticket = new TicketMailData();
        ticket.setId(5L);
        ticket.setCode("PYC-2026-0005");
        ticket.setType("PHONG_TOA");
        ticket.setStatus(status);
        ticket.setFromStatus("ACTIVE");
        ticket.setToStatus("BLOCKED");
        ticket.setAccountNumber("1020000050");
        return ticket;
    }

    private TicketMailData batchTicket(String status) {
        TicketMailData ticket = new TicketMailData();
        ticket.setId(5L);
        ticket.setCode("PYC-2026-0005");
        ticket.setType("MO_TK_THEO_LO");
        ticket.setStatus(status);
        ticket.setToStatus("ACTIVE");
        ticket.setImportBatchId(9L);
        ticket.setBatchFileName("danh-sach.xlsx");
        ticket.setBatchRowCount(2);
        return ticket;
    }

    /** Dòng có id 31 là dòng 2 trong file Excel, id 32 là dòng 3 (dòng 1 của file là tiêu đề). */
    private BatchMailRow batchRow(Long rowId, String accountNumber) {
        BatchMailRow row = new BatchMailRow();
        row.setRowId(rowId);
        row.setRowNumber(rowId.intValue() - 29);
        row.setCustomerName("Khách " + rowId);
        row.setCustomerEmail("khach" + rowId + "@example.com");
        row.setAccountNumber(accountNumber);
        row.setAccountTypeName("Thanh toán");
        return row;
    }
}