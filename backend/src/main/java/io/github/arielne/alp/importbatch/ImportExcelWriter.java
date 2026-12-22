package io.github.arielne.alp.importbatch;

import io.github.arielne.alp.catalog.AccountType;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataValidation;
import org.apache.poi.ss.usermodel.DataValidationConstraint;
import org.apache.poi.ss.usermodel.DataValidationHelper;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

/**
 * Tạo file Excel cho màn Import (CN-18) bằng Apache POI: file mẫu (spec import mục 6.1) và file các dòng lỗi
 * (mục 6.6). Tạo mỗi lần tải (IT8): tiêu đề dùng chung ImportColumns với phần kiểm tra, bảng mã loại tài khoản luôn
 * mới. Không lưu file nào lên Storage.
 */
@Component
public class ImportExcelWriter {

    static final String DATA_SHEET = "Danh sách";
    static final String GUIDE_SHEET = "Hướng dẫn";
    static final String ERROR_SHEET = "Dòng lỗi";
    static final String REASON_HEADER = "Lý do lỗi";
    /** Số dòng có sẵn ô chọn Giới tính (bằng số dòng tối đa của một file). */
    private static final int PREPARED_ROWS = ImportFileReader.MAX_ROWS;
    private static final int[] COLUMN_WIDTHS = {24, 13, 10, 15, 13, 28, 14, 28, 40, 18};
    private static final List<String> COLUMN_RULES = List.of(
            "Bắt buộc, 2–100 ký tự, ít nhất 2 từ",
            "Bắt buộc, dạng dd/MM/yyyy, ở quá khứ",
            "Nam, Nữ hoặc để trống",
            "Bắt buộc, đủ 12 chữ số; ô kiểu Text để giữ số 0 ở đầu; chưa có hồ sơ khách hàng",
            "Bắt buộc, dạng dd/MM/yyyy, không sau hôm nay, không trước ngày sinh",
            "Bắt buộc, tối đa 100 ký tự",
            "Bắt buộc, 10–11 chữ số; ô kiểu Text để giữ số 0 ở đầu",
            "Bắt buộc, đúng dạng email, không có dấu, tối đa 150 ký tự",
            "Bắt buộc, tối đa 255 ký tự",
            "Bắt buộc, một mã trong bảng Mã loại tài khoản bên dưới");

    /**
     * File mẫu: sheet "Danh sách" có 10 tiêu đề, cột Số CCCD và Điện thoại kiểu Text, 2 cột ngày dạng dd/mm/yyyy, cột
     * Giới tính có danh sách chọn Nam, Nữ; sheet "Hướng dẫn" có luật từng cột và bảng mã loại tài khoản đang có.
     */
    public byte[] template(List<AccountType> accountTypes) {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Styles styles = new Styles(workbook);
            Sheet sheet = workbook.createSheet(DATA_SHEET);
            writeHeader(sheet, ImportColumns.HEADERS, styles.header);
            prepareColumns(sheet, styles);
            addGenderChoices(sheet);
            writeGuide(workbook.createSheet(GUIDE_SHEET), accountTypes, styles);
            return toBytes(workbook);
        } catch (IOException exception) {
            throw new IllegalStateException("Không tạo được file mẫu", exception);
        }
    }

    /**
     * File lỗi: dòng tiêu đề và các dòng lỗi chép từ file gốc (giữ chữ người dùng đã gõ, vì database lưu ô sai là
     * rỗng), thêm cột cuối "Lý do lỗi". reasonsByRowNumber: lý do theo số dòng Excel của file gốc.
     */
    public byte[] errorFile(byte[] original, Map<Integer, String> reasonsByRowNumber) {
        try (XSSFWorkbook source = new XSSFWorkbook(new ByteArrayInputStream(original));
             XSSFWorkbook workbook = new XSSFWorkbook()) {
            Styles styles = new Styles(workbook);
            Sheet sheet = workbook.createSheet(ERROR_SHEET);
            List<String> headers = new ArrayList<>(ImportColumns.HEADERS);
            headers.add(REASON_HEADER);
            writeHeader(sheet, headers, styles.header);
            prepareColumns(sheet, styles);
            sheet.setColumnWidth(ImportColumns.COUNT, 60 * 256);
            int targetIndex = 1;
            for (Row sourceRow : source.getSheetAt(0)) {
                String reason = reasonsByRowNumber.get(sourceRow.getRowNum() + 1);
                if (reason == null) {
                    continue;
                }
                Row row = sheet.createRow(targetIndex);
                targetIndex++;
                for (int column = 0; column < ImportColumns.COUNT; column++) {
                    copyCell(ImportFileReader.toCell(sourceRow.getCell(column)), row.createCell(column), column,
                            styles);
                }
                row.createCell(ImportColumns.COUNT).setCellValue(reason);
            }
            return toBytes(workbook);
        } catch (IOException exception) {
            throw new IllegalStateException("Không tạo được file lỗi", exception);
        }
    }

    /** Ô ngày giữ là ngày; ô khác chép thành chữ như đã đọc (CCCD, điện thoại kiểu Text để sửa thêm số 0 được). */
    private void copyCell(ImportCell value, Cell cell, int column, Styles styles) {
        if (value.date() != null) {
            cell.setCellValue(value.date());
            cell.setCellStyle(styles.date);
            return;
        }
        if (value.isBlank()) {
            cell.setCellStyle(styleOfColumn(column, styles));
            return;
        }
        cell.setCellValue(value.text());
        cell.setCellStyle(styleOfColumn(column, styles));
    }

    /** Kiểu mặc định của cả cột: Excel dùng kiểu này cho ô người dùng gõ vào sau. */
    private void prepareColumns(Sheet sheet, Styles styles) {
        for (int column = 0; column < ImportColumns.COUNT; column++) {
            sheet.setColumnWidth(column, COLUMN_WIDTHS[column] * 256);
            sheet.setDefaultColumnStyle(column, styleOfColumn(column, styles));
        }
        sheet.createFreezePane(0, 1);
    }

    private CellStyle styleOfColumn(int column, Styles styles) {
        if (column == ImportColumns.CCCD || column == ImportColumns.PHONE) {
            return styles.text;
        }
        if (column == ImportColumns.DATE_OF_BIRTH || column == ImportColumns.ID_ISSUE_DATE) {
            return styles.date;
        }
        return styles.plain;
    }

    /** Ô Giới tính của 1.000 dòng dữ liệu chỉ chọn được Nam hoặc Nữ (để trống vẫn được). */
    private void addGenderChoices(Sheet sheet) {
        DataValidationHelper helper = sheet.getDataValidationHelper();
        DataValidationConstraint constraint = helper.createExplicitListConstraint(new String[] {"Nam", "Nữ"});
        CellRangeAddressList range = new CellRangeAddressList(1, PREPARED_ROWS, ImportColumns.GENDER,
                ImportColumns.GENDER);
        DataValidation validation = helper.createValidation(constraint, range);
        validation.setShowErrorBox(true);
        validation.setEmptyCellAllowed(true);
        sheet.addValidationData(validation);
    }

    private void writeGuide(Sheet sheet, List<AccountType> accountTypes, Styles styles) {
        sheet.setColumnWidth(0, 24 * 256);
        sheet.setColumnWidth(1, 80 * 256);
        int rowIndex = 0;
        sheet.createRow(rowIndex).createCell(0).setCellValue(
                "Điền từ dòng 2 của sheet Danh sách, tối đa 1.000 dòng; file .xlsx tối đa 5 MB. "
                        + "Không đổi tên, thứ tự cột ở dòng 1.");
        rowIndex += 2;
        writeRow(sheet, rowIndex, "Cột", "Cách điền", styles.header);
        rowIndex++;
        for (int column = 0; column < ImportColumns.COUNT; column++) {
            writeRow(sheet, rowIndex, ImportColumns.HEADERS.get(column), COLUMN_RULES.get(column), styles.plain);
            rowIndex++;
        }
        rowIndex++;
        writeRow(sheet, rowIndex, "Mã loại tài khoản", "Tên loại tài khoản", styles.header);
        rowIndex++;
        for (AccountType accountType : accountTypes) {
            writeRow(sheet, rowIndex, accountType.getCode(), accountType.getName(), styles.plain);
            rowIndex++;
        }
    }

    private void writeRow(Sheet sheet, int rowIndex, String first, String second, CellStyle style) {
        Row row = sheet.createRow(rowIndex);
        Cell firstCell = row.createCell(0);
        firstCell.setCellValue(first);
        firstCell.setCellStyle(style);
        Cell secondCell = row.createCell(1);
        secondCell.setCellValue(second);
        secondCell.setCellStyle(style);
    }

    private void writeHeader(Sheet sheet, List<String> headers, CellStyle style) {
        Row row = sheet.createRow(0);
        for (int column = 0; column < headers.size(); column++) {
            Cell cell = row.createCell(column);
            cell.setCellValue(headers.get(column));
            cell.setCellStyle(style);
        }
    }

    private byte[] toBytes(Workbook workbook) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        workbook.write(output);
        return output.toByteArray();
    }

    /** Các kiểu ô dùng chung trong một workbook (POI giới hạn số kiểu ô, nên tạo 1 lần rồi dùng lại). */
    private static final class Styles {

        private final CellStyle header;
        private final CellStyle plain;
        private final CellStyle text;
        private final CellStyle date;

        private Styles(Workbook workbook) {
            Font bold = workbook.createFont();
            bold.setBold(true);
            header = workbook.createCellStyle();
            header.setFont(bold);
            header.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            header.setBorderBottom(BorderStyle.THIN);
            plain = workbook.createCellStyle();
            text = workbook.createCellStyle();
            // Định dạng "@" là kiểu Text của Excel: giữ nguyên số 0 ở đầu của CCCD, điện thoại.
            text.setDataFormat(workbook.createDataFormat().getFormat("@"));
            date = workbook.createCellStyle();
            date.setDataFormat(workbook.createDataFormat().getFormat("dd/mm/yyyy"));
        }
    }
}
