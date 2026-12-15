package io.github.arielne.alp.importbatch;

import lombok.Getter;
import lombok.Setter;

/**
 * Phiếu lô theo mã, cho bước tạo cả lô lúc duyệt (BatchAccountCreator): biến quy trình chỉ có mã phiếu. Đọc chéo bảng
 * ticket. reviewedBy là người vừa bấm Duyệt (ghi trước khi Camunda chạy service task).
 */
@Getter
@Setter
public class ImportTicketRef {

    private Long ticketId;
    private Long batchId;
    private Long branchId;
    private Long reviewedBy;
}
