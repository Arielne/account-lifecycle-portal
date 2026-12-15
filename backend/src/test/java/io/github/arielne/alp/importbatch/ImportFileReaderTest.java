package io.github.arielne.alp.importbatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.arielne.alp.common.BusinessException;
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
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Row row = workbook.createSheet().createRow(0);
            row.createCell(0).setCellValue(79090000001d);
            Cell date = row.createCell(1);
            date.setCellValue(LocalDate.of(1990, 3, 15));
            date.setCellStyle(dateStyle(workbook));
            Cell formula = row.createCell(2);
            formula.setCellFormula("\"Nam\"");
            workbook.getCreationHelper().createFormulaEvaluator().evaluateFormulaCell(formula);

            // Chạy
            ImportCell number = ImportFileReader.toCell(row.getCell(0));
            ImportCell dateCell = ImportFileReader.toCell(row.getCell(1));
            ImportCell formulaCell = ImportFileReader.toCell(row.getCell(2));

            // Kiểm tra kết quả
            assertEquals("79090000001", number.text());
            assertTrue(number.numeric());
            assertEquals(LocalDate.of(1990, 3, 15), dateCell.date());
            assertEquals("15/03/1990", dateCell.text());
            assertEquals("Nam", formulaCell.text());
            assertFalse(formulaCell.numeric());
            assertTrue(ImportFileReader.toCell(null).isBlank());
        }
    }

    private CellStyle dateStyle(XSSFWorkbook workbook) {
        CellStyle style = workbook.createCellStyle();
        style.setDataFormat(workbook.createDataFormat().getFormat("dd/mm/yyyy"));
        return style;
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
