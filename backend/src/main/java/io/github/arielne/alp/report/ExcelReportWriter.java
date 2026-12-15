package io.github.arielne.alp.report;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Component;

/**
 * Ghi file Excel của báo cáo bằng Apache POI (spec báo cáo mục 6.1, RT1): 1 sheet, dòng 1 là tiêu đề cột in đậm, cố
 * định và có bộ lọc của Excel, sau đó là dữ liệu. SXSSFWorkbook chỉ giữ 100 dòng trong bộ nhớ, phần đã ghi đẩy ra file
 * tạm; close() của workbook (cuối khối try) xóa luôn file tạm đó.
 */
@Component
public class ExcelReportWriter {

    private static final int ROWS_IN_MEMORY = 100;
    // Excel tính độ rộng cột theo 1/256 độ rộng một ký tự.
    private static final int CHARACTER_WIDTH = 256;

    <T> byte[] write(String sheetName, List<ExcelColumn<T>> columns, List<T> rows) {
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(ROWS_IN_MEMORY);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            SXSSFSheet sheet = workbook.createSheet(sheetName);
            Styles styles = new Styles(workbook);
            Row header = sheet.createRow(0);
            for (int index = 0; index < columns.size(); index++) {
                ExcelColumn<T> column = columns.get(index);
                Cell cell = header.createCell(index);
                cell.setCellValue(column.header());
                cell.setCellStyle(styles.header);
                sheet.setColumnWidth(index, column.width() * CHARACTER_WIDTH);
            }
            int rowIndex = 1;
            for (T row : rows) {
                Row excelRow = sheet.createRow(rowIndex++);
                for (int index = 0; index < columns.size(); index++) {
                    writeCell(excelRow.createCell(index), columns.get(index), row, styles);
                }
            }
            sheet.createFreezePane(0, 1);
            sheet.setAutoFilter(new CellRangeAddress(0, rows.size(), 0, columns.size() - 1));
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException("Không tạo được file Excel của báo cáo", exception);
        }
    }

    /** Ô rỗng khi không có giá trị (ví dụ tài khoản không có ngày chuyển Ngủ đông). */
    private <T> void writeCell(Cell cell, ExcelColumn<T> column, T row, Styles styles) {
        Object value = column.value().apply(row);
        if (value == null) {
            return;
        }
        switch (column.kind()) {
            case TEXT -> cell.setCellValue((String) value);
            case DATE -> {
                cell.setCellValue((LocalDate) value);
                cell.setCellStyle(styles.date);
            }
            case DATE_TIME -> {
                cell.setCellValue(((OffsetDateTime) value).atZoneSameInstant(ReportTexts.VIETNAM).toLocalDateTime());
                cell.setCellStyle(styles.dateTime);
            }
        }
    }

    /** Kiểu ô dùng chung cho cả file: Excel giới hạn số kiểu ô trong 1 file nên không tạo mới cho từng ô. */
    private static final class Styles {
        private final CellStyle header;
        private final CellStyle date;
        private final CellStyle dateTime;

        private Styles(SXSSFWorkbook workbook) {
            Font bold = workbook.createFont();
            bold.setBold(true);
            header = workbook.createCellStyle();
            header.setFont(bold);
            date = workbook.createCellStyle();
            date.setDataFormat(workbook.createDataFormat().getFormat("dd/mm/yyyy"));
            dateTime = workbook.createCellStyle();
            dateTime.setDataFormat(workbook.createDataFormat().getFormat("dd/mm/yyyy hh:mm"));
        }
    }
}
