package io.github.arielne.alp.dashboard;

import lombok.Getter;
import lombok.Setter;

/**
 * Một phiếu Chờ duyệt do người xem tạo, ở phần "Đang chờ duyệt" của khối Phiếu của tôi (CN-06, spec Tổng quan mục 6.6).
 * waitingMinutes và cờ overdue do database tính (V13), React không tự so 24 giờ. Không có CCCD, điện thoại, email (QT-06).
 */
@Getter
@Setter
public class DashboardWaitingTicket {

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
    private int submitCount;
    private int waitingMinutes;
    private boolean overdue;
}