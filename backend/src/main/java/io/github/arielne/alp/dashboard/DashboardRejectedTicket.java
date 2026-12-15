package io.github.arielne.alp.dashboard;

import java.time.OffsetDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * Một phiếu Bị từ chối do người xem tạo, ở khối 1 "Phiếu bị trả lại, cần sửa" của Tổng quan (CN-06, spec Tổng quan
 * mục 6.3): có lý do từ chối, người và lúc từ chối. Không có CCCD, điện thoại, email của khách (QT-06).
 */
@Getter
@Setter
public class DashboardRejectedTicket {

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
    private OffsetDateTime lastSubmittedAt;
    private String rejectReason;
    private String reviewedByName;
    private OffsetDateTime reviewedAt;
}