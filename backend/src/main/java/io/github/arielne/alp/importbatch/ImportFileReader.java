package io.github.arielne.alp.importbatch;

import io.github.arielne.alp.common.BusinessException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Đọc file Excel import (CN-18) bằng Apache POI: kiểm tra nhanh trong request (spec import mục 6.2, bước 2–5) và đọc
 * mọi dòng dữ liệu cho phần kiểm tra chạy nền (mục 6.4 bước 1, 2). Chỉ đọc sheet đầu tiên, 10 cột đầu; cột sau cột
 * 10 bỏ qua, nhờ vậy tải lại file lỗi (có thêm cột "Lý do lỗi") sau khi sửa vẫn được.
 * Đọc theo luồng (ImportSheetReader), không dựng cả file trong bộ nhớ; file nén bất thường thì từ chối
 * (LimitedZipSource).
 */
@Component
public class ImportFileReader {

    /** Tối đa 1.000 dòng dữ liệu mỗi file (CN-18). */
    static final int MAX_ROWS = 1000;

    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi-VN");
    /** Thay cho dòng tiêu đề khi dòng 1 của sheet không có ô nào. */
    private static final ImportSourceRow EMPTY_ROW =
            new ImportSourceRow(1, Collections.nCopies(ImportColumns.COUNT, ImportCell.EMPTY));

    /**
     * Kiểm tra nhanh: file là ZIP (vỏ của xlsx), POI mở được, dòng 1 đúng 10 tiêu đề, có 1–1.000 dòng dữ liệu.
     * Trả số dòng dữ liệu; sai bước nào thì 400 kèm câu nói rõ lý do.
     */
    public int inspect(byte[] content) {
        requireZip(content);
        DataRows dataRows = new DataRows();
        try {
            ImportSheetReader.read(content, dataRows);
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            // File Word đổi tên, file hỏng làm POI báo nhiều loại lỗi khác nhau (cả lỗi runtime), nên bắt chung và đổi
            // thành 1 câu báo cho người dùng.
            throw unreadable();
        }
        if (!dataRows.headerChecked) {
            requireHeaders(EMPTY_ROW);
        }
        if (dataRows.count == 0) {
            throw badFile("File không có dòng dữ liệu nào");
        }
        if (dataRows.count > MAX_ROWS) {
            throw badFile("File có " + formatCount(dataRows.count) + " dòng, tối đa " + formatCount(MAX_ROWS));
        }
        return dataRows.count;
    }

    /**
     * Mọi dòng dữ liệu theo thứ tự trong file, bỏ dòng không có ô nào có chữ. File đã qua inspect lúc tải lên,
     * nên lỗi ở đây (file trên Storage bị đổi) là lỗi hệ thống: lô sang Lỗi kiểm tra.
     */
    public List<ImportSourceRow> readRows(byte[] content) {
        DataRows dataRows = new DataRows();
        try {
            ImportSheetReader.read(content, dataRows);
        } catch (Exception exception) {
            throw new IllegalStateException("Không đọc được file của lô", exception);
        }
        return dataRows.rows;
    }

    /**
     * 4 byte đầu của file xlsx luôn là 50 4B 03 04 (file ZIP). File .xls, .csv đổi đuôi dừng ở đây; file xlsx có mật
     * khẩu cũng vậy, vì Excel bọc file đã mã hóa trong vỏ OLE2 như file .xls, nên câu báo nhắc cả 3 trường hợp.
     */
    private void requireZip(byte[] content) {
        boolean zip = content.length >= 4 && content[0] == 0x50 && content[1] == 0x4B && content[2] == 0x03
                && content[3] == 0x04;
        if (!zip) {
            throw unreadable();
        }
    }

    /** Dòng 1 đúng 10 tiêu đề, đúng thứ tự; so sau khi bỏ khoảng trắng hai đầu và đưa về Unicode NFC. */
    private static void requireHeaders(ImportSourceRow header) {
        for (int column = 0; column < ImportColumns.COUNT; column++) {
            String expected = ImportColumns.HEADERS.get(column);
            String actual = Normalizer.normalize(header.cell(column).text(), Normalizer.Form.NFC).trim();
            if (!expected.equals(actual)) {
                throw badFile("Dòng tiêu đề khác file mẫu: cột " + (column + 1) + " phải là " + expected);
            }
        }
    }

    /** 1240 thành "1.240" (cách viết số của tiếng Việt). */
    static String formatCount(int count) {
        return String.format(VIETNAMESE, "%,d", count);
    }

    private static BusinessException unreadable() {
        return badFile("Không đọc được file Excel: file hỏng, có mật khẩu hoặc không phải file .xlsx");
    }

    private static BusinessException badFile(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, message);
    }

    /**
     * Nhận từng dòng của sheet: dòng đầu tiên phải là dòng tiêu đề; dòng không có ô nào có chữ thì bỏ qua. Đếm hết các
     * dòng dữ liệu để câu báo quá giới hạn nêu đúng số dòng, nhưng chỉ giữ tối đa 1.000 dòng.
     */
    private static final class DataRows implements Consumer<ImportSourceRow> {

        private final List<ImportSourceRow> rows = new ArrayList<>();
        private int count;
        private boolean headerChecked;

        @Override
        public void accept(ImportSourceRow row) {
            if (!headerChecked) {
                requireHeaders(row.rowNumber() == 1 ? row : EMPTY_ROW);
                headerChecked = true;
                return;
            }
            if (row.isBlank()) {
                return;
            }
            count++;
            if (count <= MAX_ROWS) {
                rows.add(row);
            }
        }
    }
}
