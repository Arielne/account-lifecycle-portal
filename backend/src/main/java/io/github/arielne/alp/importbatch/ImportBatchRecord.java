package io.github.arielne.alp.importbatch;

import lombok.Getter;
import lombok.Setter;

/**
 * Một lô mới để INSERT (ImportBatchMapper.insertBatch): trạng thái Đang kiểm tra, các số đếm khác bằng 0.
 * Có setter để MyBatis gán lại id database sinh.
 */
@Getter
@Setter
public class ImportBatchRecord {

    private Long id;
    private String fileName;
    /** Tên file trên Storage (UUID), khác tên gốc người dùng tải lên (QT-10). */
    private String storageKey;
    private int totalRows;
    private Long createdBy;
}
