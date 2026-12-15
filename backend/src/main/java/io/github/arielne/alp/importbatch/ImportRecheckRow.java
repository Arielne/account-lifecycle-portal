package io.github.arielne.alp.importbatch;

import lombok.Getter;
import lombok.Setter;

/**
 * Một dòng hợp lệ của lô, đủ để kiểm lại lúc gửi (spec import mục 7) và lúc duyệt (mục 8.1): CCCD, mã loại tài
 * khoản, cùng số dòng và họ tên để ghi lý do "Dòng 12 Nguyễn Văn A: ...".
 */
@Getter
@Setter
public class ImportRecheckRow {

    private Long id;
    private int rowNumber;
    private String fullName;
    private String cccd;
    private String accountTypeCode;
}
