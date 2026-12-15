package io.github.arielne.alp.importbatch;

import java.util.List;

/**
 * 10 cột của file import, đúng thứ tự CN-18 bước 1. File mẫu (ImportExcelWriter) và phần đọc file (ImportFileReader)
 * dùng chung danh sách này, nên tiêu đề của file mẫu luôn khớp phần kiểm tra (spec import mục 6.1).
 */
final class ImportColumns {

    static final int FULL_NAME = 0;
    static final int DATE_OF_BIRTH = 1;
    static final int GENDER = 2;
    static final int CCCD = 3;
    static final int ID_ISSUE_DATE = 4;
    static final int ID_ISSUE_PLACE = 5;
    static final int PHONE = 6;
    static final int EMAIL = 7;
    static final int ADDRESS = 8;
    static final int ACCOUNT_TYPE_CODE = 9;

    static final List<String> HEADERS = List.of("Họ tên", "Ngày sinh", "Giới tính", "Số CCCD", "Ngày cấp", "Nơi cấp",
            "Điện thoại", "Email nhận thông báo", "Địa chỉ thường trú", "Mã loại tài khoản");

    static final int COUNT = HEADERS.size();

    private ImportColumns() {
    }
}
