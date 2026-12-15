package io.github.arielne.alp.importbatch;

import lombok.Getter;
import lombok.Setter;

/**
 * Điều kiện của ImportBatchMapper.findRows, countRows: các kết quả cần lấy (null là mọi dòng), từ khóa họ tên (so
 * không dấu) hoặc 4 số cuối CCCD, và phân trang. Trường để null là không lọc theo điều kiện đó.
 */
@Getter
@Setter
public class ImportRowFilter {

    private Long batchId;
    private String[] results;
    private String nameKeyword;
    private String cccdSuffix;
    private long offset;
    private int size;
}
