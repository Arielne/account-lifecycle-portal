package io.github.arielne.alp.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Test nhanh cho file Excel của báo cáo (spec báo cáo mục 6.1, test 5): đọc lại file vừa ghi bằng POI. */
class ExcelReportWriterTest {

    private final ExcelReportWriter writer = new ExcelReportWriter();

    private record Line(String accountNumber, LocalDate openedAt, OffsetDateTime reviewedAt) {
    }

    private static final List<ExcelColumn<Line>> COLUMNS = List.of(
            ExcelColumn.text("Số tài khoản", 16, Line::accountNumber),
            ExcelColumn.date("Ngày mở", 12, Line::openedAt),
            ExcelColumn.dateTime("Duyệt lúc", 18, Line::reviewedAt));

    @Test
    @DisplayName("Test 5: dòng 1 là tiêu đề in đậm, cố định, có bộ lọc; số tài khoản là chữ; ô ngày là kiểu ngày")
    void writesHeaderAndTypedCells() throws IOException {
        // Chuẩn bị: 1 dòng đủ ô, 1 dòng không có ngày mở
        List<Line> lines = List.of(
                new Line("0024118603", LocalDate.of(2026, 10, 1),
                        OffsetDateTime.of(2026, 10, 19, 3, 42, 0, 0, ZoneOffset.UTC)),
                new Line("1024118604", null, null));

        // Chạy
        byte[] content = writer.write("Danh sách tài khoản", COLUMNS, lines);

        // Kiểm tra kết quả
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            assertEquals(1, workbook.getNumberOfSheets());
            XSSFSheet sheet = workbook.getSheet("Danh sách tài khoản");
            Row header = sheet.getRow(0);
            assertEquals("Số tài khoản", header.getCell(0).getStringCellValue());
            assertEquals("Ngày mở", header.getCell(1).getStringCellValue());
            assertEquals("Duyệt lúc", header.getCell(2).getStringCellValue());
            assertTrue(workbook.getFontAt(header.getCell(0).getCellStyle().getFontIndex()).getBold());
            assertEquals(1, sheet.getPaneInformation().getHorizontalSplitPosition());
            assertEquals("A1:C3", sheet.getCTWorksheet().getAutoFilter().getRef());
            assertEquals(16 * 256, sheet.getColumnWidth(0));

            Row first = sheet.getRow(1);
            assertEquals(CellType.STRING, first.getCell(0).getCellType());
            assertEquals("0024118603", first.getCell(0).getStringCellValue());
            Cell openedAt = first.getCell(1);
            assertTrue(DateUtil.isCellDateFormatted(openedAt));
            assertEquals("dd/mm/yyyy", openedAt.getCellStyle().getDataFormatString());
            assertEquals(LocalDateTime.of(2026, 10, 1, 0, 0), openedAt.getLocalDateTimeCellValue());
            Cell reviewedAt = first.getCell(2);
            assertEquals("dd/mm/yyyy hh:mm", reviewedAt.getCellStyle().getDataFormatString());
            assertEquals(LocalDateTime.of(2026, 10, 19, 10, 42), reviewedAt.getLocalDateTimeCellValue());

            Row second = sheet.getRow(2);
            assertEquals(CellType.BLANK, second.getCell(1).getCellType());
            assertEquals(CellType.BLANK, second.getCell(2).getCellType());
        }
    }

    @Test
    @DisplayName("Mục 6.1: ghi xong không còn file tạm của SXSSF")
    void removesTemporaryFiles() throws IOException {
        // Chuẩn bị: POI để file tạm trong thư mục poifiles của thư mục tạm hệ thống
        Path poiFiles = Path.of(System.getProperty("java.io.tmpdir"), "poifiles");
        Set<String> before = sheetTempFiles(poiFiles);

        // Chạy
        writer.write("Tạm", COLUMNS, List.of(new Line("1024118603", null, null)));

        // Kiểm tra kết quả
        assertEquals(before, sheetTempFiles(poiFiles));
    }

    private static Set<String> sheetTempFiles(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return Set.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(file -> file.getFileName().toString())
                    .filter(name -> name.startsWith("poi-sxssf-sheet"))
                    .collect(Collectors.toSet());
        }
    }
}
