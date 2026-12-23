package io.github.arielne.alp.importbatch;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Dựng file xlsx cho test import: dòng 1 là 10 tiêu đề của file mẫu, các dòng sau theo thứ tự thêm vào. Giá trị kiểu
 * String ghi thành ô chữ, Number thành ô số, LocalDate thành ô ngày, null bỏ trống ô.
 */
public final class ImportTestFiles {

    private final List<Object[]> rows = new ArrayList<>();
    private List<String> headers = ImportColumns.HEADERS;

    /** Một khách cho validFile: họ tên, CCCD 12 số, email nhận thông báo. */
    public record Customer(String fullName, String cccd, String email) {
    }

    static ImportTestFiles withHeaders() {
        return new ImportTestFiles();
    }

    /** Dòng hợp lệ đủ 10 cột; cccd khác nhau cho mỗi khách. */
    static Object[] validRow(String fullName, String cccd) {
        return new Object[] {fullName, "15/03/1990", "Nữ", cccd, "20/05/2021", "Cục Cảnh sát QLHC về TTXH",
            "0901234567", "khach" + cccd.substring(8) + "@example.com", "12 Lê Lợi, Quận 1, TP.HCM", "TTCN"};
    }

    /**
     * File của các khách hợp lệ, cùng một mã loại tài khoản. Dùng cho test ở package khác (MailFlowIT), nơi không
     * thấy thứ tự cột của ImportColumns.
     */
    public static byte[] validFile(String accountTypeCode, List<Customer> customers) {
        ImportTestFiles file = withHeaders();
        for (Customer customer : customers) {
            Object[] row = validRow(customer.fullName(), customer.cccd());
            row[ImportColumns.EMAIL] = customer.email();
            row[ImportColumns.ACCOUNT_TYPE_CODE] = accountTypeCode;
            file.row(row);
        }
        return file.build();
    }

    /**
     * File có đủ dòng tiêu đề, còn các dòng dữ liệu là XML viết tay (rowsXml): dùng cho các cách ghi ô mà POI không tự
     * ghi ra, hoặc file rất nhiều dòng.
     */
    static byte[] withSheetXml(String rowsXml) {
        String endOfRows = "</sheetData>";
        return replacePart(withHeaders().build(), "xl/worksheets/sheet1.xml", (sheet, output) -> {
            String xml = new String(sheet.readAllBytes(), StandardCharsets.UTF_8);
            output.write(xml.replace(endOfRows, rowsXml + endOfRows).getBytes(StandardCharsets.UTF_8));
        });
    }

    /** Thêm khoảng trắng vào cuối một phần của file .xlsx: nén lại thì nhỏ, giải nén ra thì dài thêm extraBytes. */
    static byte[] padPart(byte[] xlsx, String partName, long extraBytes) {
        byte[] spaces = " ".repeat(1024 * 1024).getBytes(StandardCharsets.UTF_8);
        return replacePart(xlsx, partName, (part, output) -> {
            part.transferTo(output);
            for (long written = 0; written < extraBytes; written += spaces.length) {
                output.write(spaces);
            }
        });
    }

    /** Chép file .xlsx (là file ZIP), riêng phần partName thì ghi lại bằng rewriter. */
    private static byte[] replacePart(byte[] xlsx, String partName, PartRewriter rewriter) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipInputStream source = new ZipInputStream(new ByteArrayInputStream(xlsx));
             ZipOutputStream target = new ZipOutputStream(bytes)) {
            ZipEntry entry;
            while ((entry = source.getNextEntry()) != null) {
                target.putNextEntry(new ZipEntry(entry.getName()));
                if (entry.getName().equals(partName)) {
                    rewriter.rewrite(source, target);
                } else {
                    source.transferTo(target);
                }
                target.closeEntry();
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return bytes.toByteArray();
    }

    @FunctionalInterface
    private interface PartRewriter {
        void rewrite(InputStream part, OutputStream output) throws IOException;
    }

    ImportTestFiles headers(List<String> customHeaders) {
        this.headers = customHeaders;
        return this;
    }

    ImportTestFiles row(Object... values) {
        rows.add(values);
        return this;
    }

    /** Dòng không có ô nào: Excel vẫn lưu dòng này (có định dạng) nhưng không có chữ. */
    ImportTestFiles blankRow() {
        rows.add(new Object[] {"", " ", null});
        return this;
    }

    byte[] build() {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            CellStyle dateStyle = workbook.createCellStyle();
            dateStyle.setDataFormat(workbook.createDataFormat().getFormat("dd/mm/yyyy"));
            Sheet sheet = workbook.createSheet("Danh sách");
            Row header = sheet.createRow(0);
            for (int column = 0; column < headers.size(); column++) {
                header.createCell(column).setCellValue(headers.get(column));
            }
            for (int index = 0; index < rows.size(); index++) {
                Row row = sheet.createRow(index + 1);
                Object[] values = rows.get(index);
                for (int column = 0; column < values.length; column++) {
                    write(row, column, values[column], dateStyle);
                }
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private void write(Row row, int column, Object value, CellStyle dateStyle) {
        if (value == null) {
            return;
        }
        Cell cell = row.createCell(column);
        if (value instanceof Number number) {
            cell.setCellValue(number.doubleValue());
        } else if (value instanceof LocalDate date) {
            cell.setCellValue(date);
            cell.setCellStyle(dateStyle);
        } else {
            cell.setCellValue(value.toString());
        }
    }
}
