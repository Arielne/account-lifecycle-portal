package io.github.arielne.alp.importbatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.arielne.alp.common.BusinessException;
import io.github.arielne.alp.common.TextNormalizer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.crypt.EncryptionMode;
import org.apache.poi.poifs.crypt.Encryptor;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Test nhanh cho ImportFileReader (spec import mục 14, test 2, 3): kiểm tra nhanh lúc tải lên và cách đọc từng ô.
 * File dựng bằng POI ngay trong test, không có file mẫu nào trong repo.
 */
class ImportFileReaderTest {

    private static final String UNREADABLE =
            "Không đọc được file Excel: file hỏng, có mật khẩu hoặc không phải file .xlsx";

    private final ImportFileReader reader = new ImportFileReader();

    @Test
    @DisplayName("Test 2: file .xls, file .csv đổi đuôi, file Word đổi tên, file có mật khẩu đều 400")
    void rejectsFilesThatAreNotPlainXlsx() throws Exception {
        // Chuẩn bị
        byte[] xls = xlsFile();
        byte[] csv = "Họ tên,Ngày sinh\nNguyễn Văn A,01/01/1990\n".getBytes(StandardCharsets.UTF_8);
        byte[] word = wordFile();
        byte[] encrypted = encrypt(ImportTestFiles.withHeaders()
                .row(ImportTestFiles.validRow("Nguyễn Văn An", "079090000001")).build());

        // Chạy, kiểm tra kết quả
        for (byte[] content : List.of(xls, csv, word, encrypted)) {
            BusinessException exception = assertThrows(BusinessException.class, () -> reader.inspect(content));
            assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
            assertEquals(UNREADABLE, exception.getMessage());
        }
    }

    @Test
    @DisplayName("Test 2: sai 1 tiêu đề thì 400 nêu đúng cột; tiêu đề NFD có khoảng trắng hai đầu vẫn đúng")
    void checksHeadersInOrder() {
        // Chuẩn bị
        List<String> wrong = new ArrayList<>(ImportColumns.HEADERS);
        wrong.set(ImportColumns.CCCD, "CCCD");
        List<String> decomposed = new ArrayList<>();
        for (String header : ImportColumns.HEADERS) {
            decomposed.add("  " + Normalizer.normalize(header, Normalizer.Form.NFD) + " ");
        }
        byte[] wrongFile = ImportTestFiles.withHeaders().headers(wrong)
                .row(ImportTestFiles.validRow("Nguyễn Văn An", "079090000001")).build();
        byte[] decomposedFile = ImportTestFiles.withHeaders().headers(decomposed)
                .row(ImportTestFiles.validRow("Nguyễn Văn An", "079090000001")).build();

        // Chạy
        BusinessException exception = assertThrows(BusinessException.class, () -> reader.inspect(wrongFile));

        // Kiểm tra kết quả
        assertEquals("Dòng tiêu đề khác file mẫu: cột 4 phải là Số CCCD", exception.getMessage());
        assertEquals(1, reader.inspect(decomposedFile));
    }

    @Test
    @DisplayName("Test 2: 0 dòng, 1.001 dòng thì 400; dòng trống ở giữa không bị đếm, số dòng Excel giữ nguyên")
    void countsDataRows() {
        // Chuẩn bị
        byte[] empty = ImportTestFiles.withHeaders().blankRow().build();
        ImportTestFiles tooMany = ImportTestFiles.withHeaders();
        for (int index = 0; index < 1001; index++) {
            tooMany.row(ImportTestFiles.validRow("Khách Số " + index, String.format("0790%08d", index)));
        }
        byte[] withGap = ImportTestFiles.withHeaders()
                .row(ImportTestFiles.validRow("Nguyễn Văn An", "079090000001"))
                .blankRow()
                .row(ImportTestFiles.validRow("Trần Thị Bình", "079090000002"))
                .build();
        byte[] tooManyFile = tooMany.build();

        // Chạy
        BusinessException noRows = assertThrows(BusinessException.class, () -> reader.inspect(empty));
        BusinessException overLimit = assertThrows(BusinessException.class, () -> reader.inspect(tooManyFile));
        List<ImportSourceRow> rows = reader.readRows(withGap);

        // Kiểm tra kết quả
        assertEquals("File không có dòng dữ liệu nào", noRows.getMessage());
        assertEquals("File có 1.001 dòng, tối đa 1.000", overLimit.getMessage());
        assertEquals(2, reader.inspect(withGap));
        assertEquals(List.of(2, 4), List.of(rows.get(0).rowNumber(), rows.get(1).rowNumber()));
    }

    @Test
    @DisplayName("Test 3: ô số ghi đủ chữ số và đánh dấu là ô số; ô ngày đọc ra ngày; ô công thức lấy giá trị đã tính")
    void readsCellValues() throws Exception {
        // Chuẩn bị
        byte[] file;
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(
                ImportTestFiles.withHeaders().row("Nguyễn Văn An").build()))) {
            Row row = workbook.getSheetAt(0).getRow(1);
            row.createCell(3).setCellValue(79090000001d);
            Cell date = row.createCell(1);
            date.setCellValue(LocalDate.of(1990, 3, 15));
            date.setCellStyle(dateStyle(workbook));
            Cell formula = row.createCell(2);
            formula.setCellFormula("\"Nam\"");
            Cell sum = row.createCell(6);
            sum.setCellFormula("900000000+1234567");
            Cell brokenFormula = row.createCell(7);
            brokenFormula.setCellFormula("1/0");
            workbook.getCreationHelper().createFormulaEvaluator().evaluateAll();
            row.createCell(8).setCellValue(true);
            file = toBytes(workbook);
        }

        // Chạy
        ImportSourceRow row = reader.readRows(file).getFirst();

        // Kiểm tra kết quả
        assertEquals("Nguyễn Văn An", row.cell(0).text());
        assertEquals("79090000001", row.cell(3).text());
        assertTrue(row.cell(3).numeric());
        assertEquals(LocalDate.of(1990, 3, 15), row.cell(1).date());
        assertEquals("15/03/1990", row.cell(1).text());
        assertEquals("Nam", row.cell(2).text());
        assertFalse(row.cell(2).numeric());
        assertEquals("901234567", row.cell(6).text());
        assertTrue(row.cell(7).isBlank());
        assertEquals("TRUE", row.cell(8).text());
        assertTrue(row.cell(9).isBlank());
    }

    @Test
    @DisplayName("File đếm ngày từ năm 1904 (Excel cũ trên máy Mac) vẫn ra đúng ngày")
    void readsDatesOfOldMacFiles() throws Exception {
        // Chuẩn bị
        byte[] file;
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(
                ImportTestFiles.withHeaders().row("Nguyễn Văn An").build()))) {
            workbook.getCTWorkbook().addNewWorkbookPr().setDate1904(true);
            Cell date = workbook.getSheetAt(0).getRow(1).createCell(1);
            date.setCellValue(LocalDate.of(1990, 3, 15));
            date.setCellStyle(dateStyle(workbook));
            file = toBytes(workbook);
        }

        // Chạy
        ImportSourceRow row = reader.readRows(file).getFirst();

        // Kiểm tra kết quả
        assertEquals(LocalDate.of(1990, 3, 15), row.cell(1).date());
    }

    @Test
    @DisplayName("Ký tự rỗng, xuống dòng và khoảng trắng không ngắt trong ô thành khoảng trắng thường; ô chữ ghi thẳng"
            + " trong sheet và dòng, ô không ghi vị trí vẫn đọc đúng")
    void cleansUnusualCharacters() {
        // Chuẩn bị: _x0000_ là cách file .xlsx ghi ký tự rỗng, _x005F_ là dấu gạch dưới
        String nonBreakingSpace = "\u00A0";
        byte[] file = ImportTestFiles.withSheetXml("""
                <row><c t="inlineStr"><is><t>Nguyễn_x0000_Văn</t></is></c>
                <c t="str"><v>15/03/1990</v></c>
                <c/><c r="D2" t="inlineStr"><is><r><t>0790900</t></r><r><t>00001%s</t></r>
                <rPh><t>phiên âm</t></rPh></is></c>
                <c r="I2" t="inlineStr"><is><t>12 Lê Lợi_x000D_
                Quận 1</t></is></c><c t="inlineStr"><is><t>_x005F_x0000_</t></is></c></row>
                """.formatted(nonBreakingSpace));

        // Chạy
        ImportSourceRow row = reader.readRows(file).getFirst();

        // Kiểm tra kết quả
        assertEquals(1, reader.inspect(file));
        assertEquals(2, row.rowNumber());
        assertEquals("Nguyễn Văn", row.cell(0).text());
        assertEquals("15/03/1990", row.cell(1).text());
        assertEquals("079090000001", row.cell(3).text().trim());
        assertEquals("12 Lê Lợi Quận 1", TextNormalizer.normalize(row.cell(8).text()));
        assertEquals("_x0000_", row.cell(9).text());
    }

    @Test
    @DisplayName("File kẻ viền tới dòng 200.000 mà chỉ có 1 khách thì vẫn nhận, đếm đúng 1 dòng")
    void acceptsLongBorderedArea() {
        // Chuẩn bị
        StringBuilder rows = new StringBuilder("<row r=\"2\"><c r=\"A2\" t=\"str\"><v>Nguyễn Văn An</v></c></row>");
        for (int rowNumber = 3; rowNumber <= 200_000; rowNumber++) {
            rows.append("<row r=\"").append(rowNumber).append("\">");
            for (char column = 'A'; column <= 'J'; column++) {
                rows.append("<c r=\"").append(column).append(rowNumber).append("\" s=\"0\"/>");
            }
            rows.append("</row>");
        }
        byte[] file = ImportTestFiles.withSheetXml(rows.toString());

        // Chạy, kiểm tra kết quả
        assertEquals(1, reader.inspect(file));
        assertEquals(1, reader.readRows(file).size());
    }

    @Test
    @DisplayName("File nén mạnh, giải nén ra quá giới hạn (sheet 200 MB, phần khác 10 MB) thì 400, không đọc hết")
    void rejectsZipBombs() throws IOException {
        // Chuẩn bị
        byte[] valid = ImportTestFiles.withHeaders()
                .row(ImportTestFiles.validRow("Nguyễn Văn An", "079090000001")).build();
        byte[] hugeSheet = ImportTestFiles.padPart(valid, "xl/worksheets/sheet1.xml",
                LimitedZipSource.MAX_SHEET_BYTES);
        byte[] hugeStrings = ImportTestFiles.padPart(valid, "xl/sharedStrings.xml", LimitedZipSource.MAX_OTHER_BYTES);
        byte[] hugeStyles = ImportTestFiles.padPart(valid, "xl/styles.xml", LimitedZipSource.MAX_OTHER_BYTES);

        // Chạy, kiểm tra kết quả
        for (byte[] content : List.of(hugeSheet, hugeStrings, hugeStyles)) {
            assertTrue(content.length < 2 * 1024 * 1024, "File thử phải nhỏ như file người dùng tải lên được");
            BusinessException exception = assertThrows(BusinessException.class, () -> reader.inspect(content));
            assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
            assertEquals(LimitedZipSource.TOO_MUCH_CONTENT, exception.getMessage());
        }
    }

    private CellStyle dateStyle(XSSFWorkbook workbook) {
        CellStyle style = workbook.createCellStyle();
        style.setDataFormat(workbook.createDataFormat().getFormat("dd/mm/yyyy"));
        return style;
    }

    private byte[] toBytes(XSSFWorkbook workbook) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        workbook.write(output);
        return output.toByteArray();
    }

    private byte[] xlsFile() throws IOException {
        try (HSSFWorkbook workbook = new HSSFWorkbook()) {
            Row header = workbook.createSheet().createRow(0);
            for (int column = 0; column < ImportColumns.COUNT; column++) {
                header.createCell(column).setCellValue(ImportColumns.HEADERS.get(column));
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private byte[] wordFile() throws IOException {
        try (XWPFDocument document = new XWPFDocument()) {
            document.createParagraph().createRun().setText("Danh sách khách hàng");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.write(output);
            return output.toByteArray();
        }
    }

    /** Mã hóa file như Excel làm khi đặt mật khẩu mở file (Agile Encryption, vỏ OLE2). */
    private byte[] encrypt(byte[] xlsx) throws Exception {
        try (POIFSFileSystem fileSystem = new POIFSFileSystem()) {
            Encryptor encryptor = new EncryptionInfo(EncryptionMode.agile).getEncryptor();
            encryptor.confirmPassword("mat-khau-test");
            try (OPCPackage opc = OPCPackage.open(new ByteArrayInputStream(xlsx));
                 OutputStream output = encryptor.getDataStream(fileSystem)) {
                opc.save(output);
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            fileSystem.writeFilesystem(output);
            return output.toByteArray();
        }
    }
}
