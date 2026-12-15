package io.github.arielne.alp.notification;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;

/**
 * Mapper MyBatis của notification (CN-05, CN-24): chỉ đọc chéo bảng của module khác (ticket, account, customer,
 * employee) để có dữ liệu gửi mail. Câu SQL nằm trong NotificationMapper.xml. notification không ghi bảng nào: phiếu
 * sang Hoàn tất thì gọi TicketService của ticket.
 */
@Mapper
public interface NotificationMapper {

    /** Dữ liệu để gửi mail kết quả của một phiếu; không có phiếu thì null. */
    TicketMailData findTicketMail(Long ticketId);

    /**
     * Các dòng đã tạo tài khoản của một lô mà khách chưa nhận mail (spec import mục 9 bước 2), theo thứ tự dòng: lần
     * nhận sự kiện sau chỉ gửi cho dòng còn thiếu.
     */
    List<BatchMailRow> findBatchMailRows(Long importBatchId);

    /** Số tài khoản đã tạo của một lô theo từng loại tài khoản, cho mail tổng kết gửi người tạo phiếu (I12). */
    List<BatchMailTypeCount> countBatchAccountsByType(Long importBatchId);

    /** Họ tên, email của nhân viên; không có thì null. */
    EmployeeMailData findEmployeeMail(Long employeeId);
}