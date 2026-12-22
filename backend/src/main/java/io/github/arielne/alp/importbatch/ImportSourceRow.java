package io.github.arielne.alp.importbatch;

import java.util.List;

/**
 * Một dòng dữ liệu đọc từ file Excel: số dòng như Excel hiện (dòng 2 là dòng dữ liệu đầu tiên, để báo "Dòng 12")
 * và 10 ô theo thứ tự của ImportColumns.
 */
record ImportSourceRow(int rowNumber, List<ImportCell> cells) {

    ImportCell cell(int column) {
        return cells.get(column);
    }

    /** Dòng không có ô nào có chữ (dòng trống ở giữa, dòng chỉ có kẻ viền). */
    boolean isBlank() {
        for (ImportCell cell : cells) {
            if (!cell.isBlank()) {
                return false;
            }
        }
        return true;
    }
}
