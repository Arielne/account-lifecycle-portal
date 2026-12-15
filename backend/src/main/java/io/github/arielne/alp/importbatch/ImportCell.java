package io.github.arielne.alp.importbatch;

import java.time.LocalDate;

/**
 * Giá trị một ô Excel đã đọc (ImportFileReader).
 * text: chữ của ô; ô số là số viết đủ các chữ số (không theo kiểu "7,9E+11" Excel hiện), ô ngày là dd/MM/yyyy.
 * numeric: ô kiểu số, tức Excel đã bỏ số 0 ở đầu của CCCD, điện thoại. date: ngày khi ô là ô ngày, không thì null.
 */
record ImportCell(String text, boolean numeric, LocalDate date) {

    static final ImportCell EMPTY = new ImportCell("", false, null);

    boolean isBlank() {
        return date == null && text.isBlank();
    }
}
