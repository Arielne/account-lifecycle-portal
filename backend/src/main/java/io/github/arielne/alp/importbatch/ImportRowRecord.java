package io.github.arielne.alp.importbatch;

import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/**
 * Một dòng app.import_batch_row để INSERT sau khi kiểm tra (ImportBatchMapper.insertRow). Ô sai để rỗng, lý do nối
 * bằng "; " ở errorReason (comment của V4). Họ tên, nơi cấp, địa chỉ đã chuẩn hóa (TextNormalizer), vì lúc duyệt hồ
 * sơ khách được tạo thẳng bằng SQL từ bảng này (spec import mục 6.4 bước 2).
 */
@Getter
@Setter
public class ImportRowRecord {

    private Long importBatchId;
    private int rowNumber;
    private String fullName;
    private LocalDate dateOfBirth;
    private String gender;
    private String cccd;
    private LocalDate idIssueDate;
    private String idIssuePlace;
    private String phone;
    private String email;
    private String address;
    private String accountTypeCode;
    private String result;
    private String errorReason;
}
