package io.github.arielne.alp.importbatch;

import java.time.OffsetDateTime;
import lombok.Getter;
import lombok.Setter;

/**
 * Một lô kèm người tải lên và phiếu lô (nếu đã gửi), đọc chéo employee, ticket (ImportBatchMapper.findBatch,
 * lockBatch). ticketId rỗng khi lô chưa gửi.
 */
@Getter
@Setter
public class ImportBatchRow {

    private Long id;
    private String fileName;
    private String storageKey;
    private String requestingUnit;
    private String status;
    private int totalRows;
    private int checkedRows;
    private int validRows;
    private int errorRows;
    /** Người tải lên (employee.id): chỉ dùng nội bộ để kiểm quyền, không trả về trình duyệt. */
    private Long createdBy;
    private String creatorName;
    private OffsetDateTime createdAt;
    private OffsetDateTime checkedAt;
    private String failureReason;
    private Long ticketId;
    private String ticketCode;
    private String ticketStatus;
}
