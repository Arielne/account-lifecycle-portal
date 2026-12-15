package io.github.arielne.alp.dashboard;

import java.time.OffsetDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * Một phiếu Đã duyệt hoặc Hoàn tất do người xem tạo, ở phần "Xong gần đây" của khối Phiếu của tôi (CN-06, spec Tổng
 * quan mục 6.6, E5). Không có CCCD, điện thoại, email (QT-06).
 */
@Getter
@Setter
public class DashboardDoneTicket {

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
    private String status;
    private OffsetDateTime reviewedAt;
}