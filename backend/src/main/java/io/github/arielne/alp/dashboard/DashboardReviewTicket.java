package io.github.arielne.alp.dashboard;

import java.time.OffsetDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * Một phiếu đang chờ người xem duyệt ở khối 2 của Tổng quan (CN-06, spec Tổng quan mục 5). Dùng làm cả kết quả MyBatis
 * lẫn JSON trả về vì không có dữ liệu phải che: không có CCCD, điện thoại, email (QT-06). waitingMinutes do database
 * tính (V13). accountNumber, customerName rỗng với phiếu lô (không gắn tài khoản).
 */
@Getter
@Setter
public class DashboardReviewTicket {

    private Long id;
    private String code;
    private String type;
    private String fromStatus;
    private boolean newCustomer;
    private String accountNumber;
    private String customerName;
    /** Phiếu lô: tên file và số khách còn trong phiếu; phiếu lẻ là null (spec import mục 10.4). */
    private String batchFileName;
    private Integer batchRowCount;
    private String createdByName;
    private OffsetDateTime lastSubmittedAt;
    private int waitingMinutes;
}