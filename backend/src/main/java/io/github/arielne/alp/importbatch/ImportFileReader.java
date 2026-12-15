package io.github.arielne.alp.importbatch;

import io.github.arielne.alp.common.BusinessException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Đọc file Excel import (CN-18) bằng Apache POI: kiểm tra nhanh trong request (spec import mục 6.2, bước 2–5) và đọc
 * mọi dòng dữ liệu cho phần kiểm tra chạy nền (mục 6.4 bước 1, 2). Chỉ đọc sheet đầu tiên, 10 cột đầu; cột sau cột
 * 10 bỏ qua, nhờ vậy tải lại file lỗi (có thêm cột "Lý do lỗi") sau khi sửa vẫn được.
 * Giữ kiểm tra zip bomb mặc định của POI: file nén bất thường bị từ chối ngay lúc mở.
 */
@Component
public class ImportFileReader {

    /** Tối đa 1.000 dòng dữ liệu mỗi file (CN-18). */
    static final int MAX_ROWS = 1000;

    private static final DateTimeFormatter DATE_TEXT = DateTimeFormatter.ofPattern("dd/MM/uuuu");
    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi-VN");

    /**
     * Kiểm tra nhanh: file là ZIP (vỏ của xlsx), POI mở được, dòng 1 đúng 10 tiêu đề, có 1–1.000 dòng dữ liệu.
     * Trả số dòng dữ liệu; sai bước nào thì 400 kèm câu nói rõ lý do.
     */
    public int inspect(byte[] content) {
        requireZip(content);
        try (XSSFWorkbook workbook = open(content)) {
            Sheet sheet = workbook.getSheetAt(0);
            requireHeaders(sheet);
            int count = 0;
            for (Row row : sheet) {
                if (row.getRowNum() > 0 && !isBlank(row)) {
                    count++;
                }
            }
            if (count == 0) {
                throw badFile("File không có dòng dữ liệu nào");
            }
            if (count > MAX_ROWS) {
                throw badFile("File có " + formatCount(count) + " dòng, tối đa " + formatCount(MAX_ROWS));
            }
            return count;
        } catch (IOException exception) {
            throw unreadable();
        }
    }

    /**
     * Mọi dòng dữ liệu theo thứ tự trong file, bỏ dòng không có ô nào có chữ. File đã qua inspect lúc tải lên,
     * nên lỗi ở đây (file trên Storage bị đổi) là lỗi hệ thống: lô sang Lỗi kiểm tra.
     */
    public List<ImportSourceRow> readRows(byte[] content) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            List<ImportSourceRow> rows = new ArrayList<>();
            for (Row row : workbook.getSheetAt(0)) {
                if (row.getRowNum() > 0 && !isBlank(row)) {
                    rows.add(new ImportSourceRow(row.getRowNum() + 1, cellsOf(row)));
                }
            }
            return rows;
        } catch (IOException exception) {
            throw new IllegalStateException("Không đọc được file của lô", exception);
        }
    }

    /**
     * Giá trị một ô: ô chữ lấy nguyên chuỗi; ô số lấy đủ chữ số (Excel đã bỏ số 0 ở đầu nên vẫn ghi numeric để báo
     * lỗi rõ hơn); ô ngày đọc thẳng ra ngày; ô công thức lấy giá trị Excel đã tính sẵn, không tự tính lại.
     */
    static ImportCell toCell(Cell cell) {
        if (cell == null) {
            return ImportCell.EMPTY;
        }
        CellType type = cell.getCellType();
        if (type == CellType.FORMULA) {
            type = cell.getCachedFormulaResultType();
        }
        switch (type) {
            case STRING:
                return new ImportCell(cell.getStringCellValue(), false, null);
            case NUMERIC:
                if (DateUtil.isCellDateFormatted(cell)) {
                    LocalDate date = cell.getLocalDateTimeCellValue().toLocalDate();
                    return new ImportCell(DATE_TEXT.format(date), true, date);
                }
                return new ImportCell(plainNumber(cell.getNumericCellValue()), true, null);
            case BOOLEAN:
                return new ImportCell(String.valueOf(cell.getBooleanCellValue()).toUpperCase(Locale.ROOT), false, null);
            default:
                return ImportCell.EMPTY;
        }
    }

    /** Số viết đủ chữ số, không có ".0" ở cuối: 79012345678.0 thành "79012345678". */
    private static String plainNumber(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private List<ImportCell> cellsOf(Row row) {
        List<ImportCell> cells = new ArrayList<>();
        for (int column = 0; column < ImportColumns.COUNT; column++) {
            cells.add(toCell(row.getCell(column)));
        }
        return cells;
    }

    private boolean isBlank(Row row) {
        for (int column = 0; column < ImportColumns.COUNT; column++) {
            if (!toCell(row.getCell(column)).isBlank()) {
                return false;
            }
        }
        return true;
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

    /**
     * POI mở được file thì mới đọc tiếp. File Word đổi tên, file hỏng, file nén bất thường làm POI báo nhiều loại lỗi
     * khác nhau (cả lỗi runtime), nên bắt chung và đổi thành 1 câu báo cho người dùng.
     */
    private XSSFWorkbook open(byte[] content) {
        try {
            XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content));
            if (workbook.getNumberOfSheets() == 0) {
                workbook.close();
                throw unreadable();
            }
            return workbook;
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof BusinessException businessException) {
                throw businessException;
            }
            throw unreadable();
        }
    }

    /** Dòng 1 đúng 10 tiêu đề, đúng thứ tự; so sau khi bỏ khoảng trắng hai đầu và đưa về Unicode NFC. */
    private void requireHeaders(Sheet sheet) {
        Row header = sheet.getRow(0);
        for (int column = 0; column < ImportColumns.COUNT; column++) {
            String expected = ImportColumns.HEADERS.get(column);
            String actual = "";
            if (header != null) {
                actual = Normalizer.normalize(toCell(header.getCell(column)).text(), Normalizer.Form.NFC).trim();
            }
            if (!expected.equals(actual)) {
                throw badFile("Dòng tiêu đề khác file mẫu: cột " + (column + 1) + " phải là " + expected);
            }
        }
    }

    /** 1240 thành "1.240" (cách viết số của tiếng Việt). */
    static String formatCount(int count) {
        return String.format(VIETNAMESE, "%,d", count);
    }

    private BusinessException unreadable() {
        return badFile("Không đọc được file Excel: file hỏng, có mật khẩu hoặc không phải file .xlsx");
    }

    private BusinessException badFile(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, message);
    }
}
