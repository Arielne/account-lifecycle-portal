package io.github.arielne.alp.importbatch;

import io.github.arielne.alp.common.TextNormalizer;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.xml.parsers.ParserConfigurationException;
import org.apache.poi.ooxml.POIXMLTypeLoader;
import org.apache.poi.openxml4j.exceptions.OpenXML4JException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.model.SharedStrings;
import org.apache.poi.xssf.model.StylesTable;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFRichTextString;
import org.apache.xmlbeans.XmlException;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTWorkbookPr;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.WorkbookDocument;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Đọc sheet đầu tiên của file .xlsx theo luồng (spec import mục 6.2): đọc xong dòng nào thì giao dòng đó cho nơi gọi
 * rồi bỏ đi, nên file dài bao nhiêu cũng chỉ tốn chừng ấy bộ nhớ. XSSFWorkbook của POI dựng cả file thành object trước
 * khi đọc: một file chưa tới 2 MB nhưng nén mạnh đủ làm backend hết bộ nhớ.
 * Sheet trong file .xlsx là XML: <row r="2"><c r="A2" s="1" t="s"><v>0</v></c></row>. r là số dòng, tên ô; s là số thứ
 * tự định dạng; t là kiểu ô; v là giá trị (kiểu s thì v là số thứ tự trong bảng chữ dùng chung).
 * DefaultHandler: thư viện đọc XML từ đầu tới cuối, gặp thẻ mở, chữ, thẻ đóng thì gọi startElement, characters,
 * endElement.
 */
final class ImportSheetReader extends DefaultHandler {

    private static final DateTimeFormatter DATE_TEXT = DateTimeFormatter.ofPattern("dd/MM/uuuu");
    /** Excel giữ tối đa 32.767 ký tự mỗi ô; dài hơn nhiều như vậy là file cố tình làm hỏng. */
    private static final int MAX_CELL_LENGTH = 300_000;

    private final StylesTable styles;
    private final SharedStrings sharedStrings;
    private final boolean date1904;
    private final Consumer<ImportSourceRow> onRow;
    /** Định dạng ô nào là ngày, theo số thứ tự; tính một lần cho mỗi định dạng vì rất nhiều ô chung một định dạng. */
    private final Map<Integer, Boolean> dateStyles = new HashMap<>();

    private int rowNumber;
    private List<ImportCell> cells = emptyCells();
    private int column;
    private String cellType;
    private int cellStyle;
    private final StringBuilder cellText = new StringBuilder();
    private boolean readingText;
    private boolean inPhoneticGuide;

    private ImportSheetReader(StylesTable styles, SharedStrings sharedStrings, boolean date1904,
                              Consumer<ImportSourceRow> onRow) {
        this.styles = styles;
        this.sharedStrings = sharedStrings;
        this.date1904 = date1904;
        this.onRow = onRow;
    }

    /** Giao từng dòng của sheet đầu tiên cho onRow, cả dòng trống, theo thứ tự trong file; mỗi dòng đủ 10 ô đầu. */
    static void read(byte[] content, Consumer<ImportSourceRow> onRow)
            throws IOException, OpenXML4JException, ParserConfigurationException, SAXException, XmlException {
        try (OPCPackage file = OPCPackage.open(new LimitedZipSource(content))) {
            XSSFReader reader = new XSSFReader(file);
            Iterator<InputStream> sheets = reader.getSheetsData();
            if (!sheets.hasNext()) {
                throw new IOException("File không có sheet nào");
            }
            // false: bỏ phần chú âm của chữ Nhật, chữ Trung, không phải nội dung ô.
            SharedStrings sharedStrings = new ReadOnlySharedStringsTable(file, false);
            XMLReader xmlReader = XMLHelper.newXMLReader();
            xmlReader.setContentHandler(new ImportSheetReader(reader.getStylesTable(), sharedStrings,
                    usesDate1904(reader), onRow));
            try (InputStream sheet = sheets.next()) {
                xmlReader.parse(new InputSource(sheet));
            }
        }
    }

    /** File của Excel cũ trên máy Mac đếm ngày từ năm 1904 thay vì 1900; bỏ qua thì mọi ngày lệch hơn 4 năm. */
    private static boolean usesDate1904(XSSFReader reader) throws IOException, OpenXML4JException, XmlException {
        try (InputStream workbook = reader.getWorkbookData()) {
            CTWorkbookPr properties = WorkbookDocument.Factory
                    .parse(workbook, POIXMLTypeLoader.DEFAULT_XML_OPTIONS).getWorkbook().getWorkbookPr();
            return properties != null && properties.getDate1904();
        }
    }

    @Override
    public void startElement(String uri, String localName, String qName, Attributes attributes) {
        switch (localName) {
            case "row" -> startRow(attributes);
            case "c" -> startCell(attributes);
            // Ô chữ ghi thẳng trong sheet (t="inlineStr") để chữ ở thẻ <t>, các kiểu ô khác để giá trị ở thẻ <v>.
            case "v", "t" -> readingText = isImportColumn() && !inPhoneticGuide;
            case "rPh" -> inPhoneticGuide = true;
            default -> {
            }
        }
    }

    @Override
    public void characters(char[] chars, int start, int length) throws SAXException {
        if (!readingText) {
            return;
        }
        cellText.append(chars, start, length);
        if (cellText.length() > MAX_CELL_LENGTH) {
            throw new SAXException("Ô ở dòng " + rowNumber + " dài quá giới hạn của Excel");
        }
    }

    @Override
    public void endElement(String uri, String localName, String qName) {
        switch (localName) {
            case "row" -> onRow.accept(new ImportSourceRow(rowNumber, cells));
            case "c" -> endCell();
            case "v", "t" -> readingText = false;
            case "rPh" -> inPhoneticGuide = false;
            default -> {
            }
        }
    }

    /** Dòng, ô không ghi vị trí (thuộc tính r) thì đứng ngay sau dòng, ô trước đó. */
    private void startRow(Attributes attributes) {
        String number = attributes.getValue("r");
        rowNumber = number == null ? rowNumber + 1 : Integer.parseInt(number);
        cells = emptyCells();
        column = -1;
    }

    private void startCell(Attributes attributes) {
        String reference = attributes.getValue("r");
        column = reference == null ? column + 1 : columnOf(reference);
        String type = attributes.getValue("t");
        cellType = type == null ? "n" : type;
        String style = attributes.getValue("s");
        cellStyle = style == null ? 0 : Integer.parseInt(style);
        cellText.setLength(0);
    }

    private void endCell() {
        if (isImportColumn()) {
            cells.set(column, toCell(cellText.toString()));
        }
    }

    /** Chỉ đọc 10 cột đầu; cột sau cột 10 (cột "Lý do lỗi" của file lỗi) bỏ qua. */
    private boolean isImportColumn() {
        return column >= 0 && column < ImportColumns.COUNT;
    }

    /**
     * Giá trị một ô: ô chữ lấy nguyên chuỗi; ô số lấy đủ chữ số (Excel đã bỏ số 0 ở đầu nên vẫn ghi numeric để báo
     * lỗi rõ hơn); ô ngày đọc thẳng ra ngày; ô công thức lấy giá trị Excel đã tính sẵn, không tự tính lại.
     */
    private ImportCell toCell(String value) {
        if (value.isEmpty()) {
            return ImportCell.EMPTY;
        }
        return switch (cellType) {
            case "n" -> numberCell(Double.parseDouble(value));
            case "s" -> textCell(sharedStrings.getItemAt(Integer.parseInt(value)).getString());
            case "b" -> new ImportCell("1".equals(value) ? "TRUE" : "FALSE", false, null);
            case "e" -> ImportCell.EMPTY;
            default -> textCell(new XSSFRichTextString(value).getString());
        };
    }

    /**
     * Khoảng trắng không ngắt (hay có khi chép từ web, Word) và ký tự điều khiển đổi thành khoảng trắng thường: nhìn
     * trên Excel giống hệt nhau, còn ký tự rỗng thì Postgres không lưu được.
     */
    private ImportCell textCell(String text) {
        return new ImportCell(TextNormalizer.plainSpaces(text), false, null);
    }

    private ImportCell numberCell(double value) {
        if (DateUtil.isValidExcelDate(value) && dateStyles.computeIfAbsent(cellStyle, this::isDateStyle)) {
            LocalDate date = DateUtil.getLocalDateTime(value, date1904).toLocalDate();
            return new ImportCell(DATE_TEXT.format(date), true, date);
        }
        // Số viết đủ chữ số, không có ".0" ở cuối: 79012345678.0 thành "79012345678".
        return new ImportCell(BigDecimal.valueOf(value).stripTrailingZeros().toPlainString(), true, null);
    }

    private boolean isDateStyle(int styleIndex) {
        XSSFCellStyle style = styles == null ? null : styles.getStyleAt(styleIndex);
        return style != null && DateUtil.isADateFormat(style.getDataFormat(), style.getDataFormatString());
    }

    /** Tên ô "C12" thành số cột 2 (tính từ 0). */
    private static int columnOf(String reference) {
        int number = 0;
        for (int index = 0; index < reference.length() && Character.isLetter(reference.charAt(index)); index++) {
            number = number * 26 + reference.charAt(index) - 'A' + 1;
        }
        return number - 1;
    }

    private static List<ImportCell> emptyCells() {
        return new ArrayList<>(Collections.nCopies(ImportColumns.COUNT, ImportCell.EMPTY));
    }
}
