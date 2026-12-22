package io.github.arielne.alp.importbatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.arielne.alp.catalog.AccountType;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Test nhanh cho ImportExcelWriter (spec import mục 14, test 5, 6): file mẫu khớp phần đọc file, file lỗi giữ đúng chữ
 * người dùng đã gõ.
 */
class ImportExcelWriterTest {

    private final ImportExcelWriter writer = new ImportExcelWriter();
    private final ImportFileReader reader = new ImportFileReader();

    @Test
    @DisplayName("Test 5: file mẫu có đúng tiêu đề của phần đọc file, cột CCCD và Điện thoại kiểu Text, sheet Hướng dẫn"
            + " có mã loại tài khoản")
    void templateMatchesReader() throws IOException {
        // Chuẩn bị
        AccountType payment = new AccountType();
        payment.setCode("TTCN");
        payment.setName("Thanh toán cá nhân");

        // Chạy
        byte[] template = writer.template(List.of(payment));

        // Kiểm tra kết quả
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(template))) {
            Sheet data = workbook.getSheet(ImportExcelWriter.DATA_SHEET);
            List<String> headers = new ArrayList<>();
            for (int column = 0; column < ImportColumns.COUNT; column++) {
                headers.add(data.getRow(0).getCell(column).getStringCellValue());
            }
            assertEquals(ImportColumns.HEADERS, headers);
            assertEquals("@", data.getColumnStyle(ImportColumns.CCCD).getDataFormatString());
            assertEquals("@", data.getColumnStyle(ImportColumns.PHONE).getDataFormatString());
            assertEquals("dd/mm/yyyy", data.getColumnStyle(ImportColumns.DATE_OF_BIRTH).getDataFormatString());
            assertEquals(1, data.getDataValidations().size());
            assertTrue(guideText(workbook.getSheet(ImportExcelWriter.GUIDE_SHEET)).contains("TTCN"));
        }
    }

    @Test
    @DisplayName("Test 6: file lỗi có đúng các dòng lỗi, giữ chữ gốc (cả số 0 ở đầu), thêm cột Lý do lỗi")
    void errorFileKeepsOriginalText() throws IOException {
        // Chuẩn bị: dòng 3 lỗi CCCD (gõ thiếu số), dòng 4 có ngày ở ô kiểu ngày
        Object[] wrongCccd = ImportTestFiles.validRow("Trần Thị Bình", "079090000002");
        wrongCccd[ImportColumns.CCCD] = "07909000000";
        Object[] dateCell = ImportTestFiles.validRow("Lê Văn Cường", "079090000003");
        dateCell[ImportColumns.DATE_OF_BIRTH] = LocalDate.of(1990, 3, 15);
        byte[] original = ImportTestFiles.withHeaders()
                .row(ImportTestFiles.validRow("Nguyễn Văn An", "079090000001"))
                .row(wrongCccd)
                .row(dateCell)
                .build();

        // Chạy
        byte[] errorFile = writer.errorFile(reader.readRows(original),
                Map.of(3, "Số CCCD phải đủ 12 chữ số", 4, "Lý do khác"));

        // Kiểm tra kết quả
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(errorFile))) {
            Sheet sheet = workbook.getSheet(ImportExcelWriter.ERROR_SHEET);
            assertEquals(2, sheet.getLastRowNum());
            assertEquals(ImportExcelWriter.REASON_HEADER, sheet.getRow(0).getCell(ImportColumns.COUNT)
                    .getStringCellValue());
            Row first = sheet.getRow(1);
            assertEquals("Trần Thị Bình", first.getCell(ImportColumns.FULL_NAME).getStringCellValue());
            assertEquals("07909000000", first.getCell(ImportColumns.CCCD).getStringCellValue());
            assertEquals("Số CCCD phải đủ 12 chữ số", first.getCell(ImportColumns.COUNT).getStringCellValue());
            assertEquals(LocalDate.of(1990, 3, 15), sheet.getRow(2).getCell(ImportColumns.DATE_OF_BIRTH)
                    .getLocalDateTimeCellValue().toLocalDate());
        }
        // Tải lại file lỗi sau khi sửa vẫn qua được bước kiểm tra nhanh (cột Lý do lỗi bị bỏ qua)
        assertEquals(2, reader.inspect(errorFile));
    }

    private String guideText(Sheet sheet) {
        StringBuilder text = new StringBuilder();
        for (Row row : sheet) {
            row.forEach(cell -> text.append(cell.getStringCellValue()).append('|'));
        }
        return text.toString();
    }
}
