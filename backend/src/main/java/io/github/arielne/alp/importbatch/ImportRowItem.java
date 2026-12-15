package io.github.arielne.alp.importbatch;

import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/**
 * Một dòng của bảng kết quả ở màn Import (3.11) và bảng khách trong lô ở trang 2.4, dùng làm cả kết quả MyBatis lẫn
 * JSON. Database trả CCCD đầy đủ; ImportBatchService che trước khi trả về (QT-05, QT-06). Không có điện thoại, email.
 * accountId, accountNumber có giá trị khi dòng đã tạo tài khoản (CREATED).
 */
@Getter
@Setter
public class ImportRowItem {

    private Long id;
    private int rowNumber;
    private String fullName;
    private String cccd;
    private LocalDate dateOfBirth;
    private String accountTypeCode;
    private String accountTypeName;
    private String result;
    private String errorReason;
    private Long accountId;
    private String accountNumber;
}
