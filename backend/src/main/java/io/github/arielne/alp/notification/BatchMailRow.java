package io.github.arielne.alp.notification;

import lombok.Getter;
import lombok.Setter;

/**
 * Một khách của phiếu lô cần nhận mail "tài khoản đã được mở" (spec import mục 9), đọc bằng
 * NotificationMapper.findBatchMailRows. Có email đầy đủ vì phải gửi mail tới đó; chỉ dùng ở backend.
 */
@Getter
@Setter
public class BatchMailRow {

    private Long rowId;
    /** Số dòng trong file Excel, để báo người tạo dòng nào có địa chỉ bị từ chối. */
    private Integer rowNumber;
    private String customerName;
    private String customerEmail;
    private String accountNumber;
    private String accountTypeName;
}
