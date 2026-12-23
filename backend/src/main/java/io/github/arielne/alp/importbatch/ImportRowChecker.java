package io.github.arielne.alp.importbatch;

import io.github.arielne.alp.common.TextNormalizer;
import io.github.arielne.alp.ticket.NewCustomerRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Kiểm từng dòng của file import (spec import mục 6.4 bước 2–4) và kiểm lại dòng hợp lệ lúc gửi (mục 7), lúc duyệt
 * (mục 8.1). Luật của từng ô lấy từ Bean Validation của NewCustomerRequest, cùng luật với màn Tạo phiếu (IT9).
 * Kiểm theo cả file mỗi loại 1 câu SQL cho mọi số CCCD (IT4).
 */
@Component
@RequiredArgsConstructor
public class ImportRowChecker {

    static final String EXISTING_CUSTOMER = "CCCD đã có hồ sơ khách hàng — dùng Mở thêm tài khoản";
    private static final String TEXT_CELL_HINT = " (ô cần kiểu Text để giữ số 0 ở đầu)";
    /** Cột error_reason dài tối đa 255 ký tự (V4). */
    private static final int REASON_MAX_LENGTH = 255;
    /** Ngày dạng chữ phải đúng dd/MM/yyyy; STRICT để 31/02/2000 là sai chứ không tự lùi về 29/02. */
    private static final DateTimeFormatter DATE_TEXT = DateTimeFormatter.ofPattern("dd/MM/uuuu")
            .withResolverStyle(ResolverStyle.STRICT);
    /** Tên thuộc tính của NewCustomerRequest ứng với cột Excel, để xếp lý do theo thứ tự cột và để ô sai lưu rỗng. */
    private static final Map<String, Integer> COLUMN_OF_PROPERTY = Map.ofEntries(
            Map.entry("fullName", ImportColumns.FULL_NAME),
            Map.entry("dateOfBirth", ImportColumns.DATE_OF_BIRTH),
            Map.entry("oldEnough", ImportColumns.DATE_OF_BIRTH),
            Map.entry("gender", ImportColumns.GENDER),
            Map.entry("cccd", ImportColumns.CCCD),
            Map.entry("idIssueDate", ImportColumns.ID_ISSUE_DATE),
            Map.entry("issueDateAfterBirth", ImportColumns.ID_ISSUE_DATE),
            Map.entry("idIssuePlace", ImportColumns.ID_ISSUE_PLACE),
            Map.entry("phone", ImportColumns.PHONE),
            Map.entry("email", ImportColumns.EMAIL),
            Map.entry("address", ImportColumns.ADDRESS));

    private final Validator validator;
    private final ImportBatchMapper importBatchMapper;

    /**
     * Kiểm mọi dòng của file, trả các dòng để ghi theo thứ tự trong file: dòng có lý do là ERROR (ô sai để rỗng, lý do
     * nối bằng "; " theo thứ tự cột), còn lại là VALID.
     */
    public List<ImportRowRecord> check(Long batchId, List<ImportSourceRow> sourceRows) {
        List<CheckedRow> rows = new ArrayList<>();
        for (ImportSourceRow source : sourceRows) {
            rows.add(checkCells(source));
        }
        checkDuplicates(rows);
        checkAgainstDatabase(rows);
        List<ImportRowRecord> records = new ArrayList<>();
        for (CheckedRow row : rows) {
            ImportRowRecord record = row.record;
            record.setImportBatchId(batchId);
            if (row.reasons.isEmpty()) {
                record.setResult(ImportRowResult.VALID.name());
            } else {
                record.setResult(ImportRowResult.ERROR.name());
                record.setErrorReason(row.joinedReasons());
            }
            records.add(record);
        }
        return records;
    }

    /**
     * Kiểm lại lúc gửi (I2): CCCD vừa có hồ sơ khách hàng, hoặc vừa vào phiếu lô khác chưa xử lý xong. Trả lý do theo
     * id dòng; rỗng là mọi dòng còn hợp lệ.
     */
    public Map<Long, String> recheckForSubmit(List<ImportRecheckRow> validRows) {
        String[] cccds = cccdsOf(validRows);
        Set<String> existing = new HashSet<>(importBatchMapper.findExistingCustomerCccds(cccds));
        Map<String, String> holders = holdersOf(cccds);
        Map<Long, String> broken = new LinkedHashMap<>();
        for (ImportRecheckRow row : validRows) {
            if (existing.contains(row.getCccd())) {
                broken.put(row.getId(), EXISTING_CUSTOMER);
            } else if (holders.containsKey(row.getCccd())) {
                broken.put(row.getId(), inOpenBatch(holders.get(row.getCccd())));
            }
        }
        return broken;
    }

    /**
     * Kiểm lại lần cuối lúc duyệt (CN-18): CCCD đã có hồ sơ (phiếu lẻ tạo trong lúc lô chờ duyệt), mã loại tài khoản
     * không còn trong danh mục. Trả lý do theo id dòng; rỗng là tạo được cả lô.
     */
    public Map<Long, String> recheckForApproval(List<ImportRecheckRow> validRows) {
        Set<String> existing = new HashSet<>(importBatchMapper.findExistingCustomerCccds(cccdsOf(validRows)));
        Set<String> accountTypeCodes = new HashSet<>(importBatchMapper.findAccountTypeCodes());
        Map<Long, String> broken = new LinkedHashMap<>();
        for (ImportRecheckRow row : validRows) {
            if (existing.contains(row.getCccd())) {
                broken.put(row.getId(), "CCCD đã có hồ sơ khách hàng");
            } else if (!accountTypeCodes.contains(row.getAccountTypeCode())) {
                broken.put(row.getId(), unknownAccountType(row.getAccountTypeCode()));
            }
        }
        return broken;
    }

    /** Bước 2, 3: đổi ô thành giá trị rồi kiểm bằng Bean Validation; ô sai để rỗng. */
    private CheckedRow checkCells(ImportSourceRow source) {
        CheckedRow row = new CheckedRow(source.rowNumber());
        ImportRowRecord record = row.record;
        record.setFullName(text(source.cell(ImportColumns.FULL_NAME)));
        record.setDateOfBirth(date(source, ImportColumns.DATE_OF_BIRTH, "Ngày sinh", row));
        record.setGender(text(source.cell(ImportColumns.GENDER)));
        record.setCccd(source.cell(ImportColumns.CCCD).text().trim());
        record.setIdIssueDate(date(source, ImportColumns.ID_ISSUE_DATE, "Ngày cấp", row));
        record.setIdIssuePlace(text(source.cell(ImportColumns.ID_ISSUE_PLACE)));
        record.setPhone(source.cell(ImportColumns.PHONE).text().trim());
        // Email lưu chữ thường như hồ sơ của phiếu lẻ (CustomerService), vì lúc duyệt hồ sơ được chép thẳng từ
        // dòng này.
        record.setEmail(emptyToNull(source.cell(ImportColumns.EMAIL).text().trim().toLowerCase(Locale.ROOT)));
        record.setAddress(text(source.cell(ImportColumns.ADDRESS)));
        NewCustomerRequest request = new NewCustomerRequest(record.getFullName(), record.getDateOfBirth(),
                record.getGender(), emptyToNull(record.getCccd()), record.getIdIssueDate(), record.getIdIssuePlace(),
                emptyToNull(record.getPhone()), record.getEmail(), record.getAddress());
        for (ConstraintViolation<NewCustomerRequest> violation : validator.validate(request)) {
            Integer column = COLUMN_OF_PROPERTY.get(violation.getPropertyPath().toString());
            if (column == null || row.hasFormatError(column)) {
                // Ô ngày sai định dạng đã có lý do riêng, không báo thêm "Vui lòng nhập ngày sinh".
                continue;
            }
            row.addReason(column, violation.getMessage() + textCellHint(source, column));
            clearColumn(record, column);
        }
        checkAccountTypeCode(source, row);
        return row;
    }

    /** Mã loại tài khoản: bắt buộc, tối đa 10 ký tự (cột của V4); có trong danh mục hay không kiểm theo cả file. */
    private void checkAccountTypeCode(ImportSourceRow source, CheckedRow row) {
        String code = source.cell(ImportColumns.ACCOUNT_TYPE_CODE).text().trim().toUpperCase(Locale.ROOT);
        if (code.isEmpty()) {
            row.addReason(ImportColumns.ACCOUNT_TYPE_CODE, "Vui lòng nhập mã loại tài khoản");
        } else if (code.length() > 10) {
            row.addReason(ImportColumns.ACCOUNT_TYPE_CODE, unknownAccountType(code));
        } else {
            row.record.setAccountTypeCode(code);
        }
    }

    /** I3: CCCD lặp trong file thì mọi dòng có số đó đều lỗi, kèm các dòng còn lại có cùng số. */
    private void checkDuplicates(List<CheckedRow> rows) {
        Map<String, List<Integer>> rowNumbersByCccd = new HashMap<>();
        for (CheckedRow row : rows) {
            String cccd = row.record.getCccd();
            if (cccd != null) {
                rowNumbersByCccd.computeIfAbsent(cccd, key -> new ArrayList<>()).add(row.rowNumber);
            }
        }
        for (CheckedRow row : rows) {
            String cccd = row.record.getCccd();
            if (cccd == null || rowNumbersByCccd.get(cccd).size() < 2) {
                continue;
            }
            List<String> others = new ArrayList<>();
            for (Integer rowNumber : rowNumbersByCccd.get(cccd)) {
                if (rowNumber != row.rowNumber) {
                    others.add(String.valueOf(rowNumber));
                }
            }
            row.addReason(ImportColumns.CCCD, "CCCD lặp với dòng " + String.join(", ", others));
        }
    }

    /** Bước 4: CCCD đã có hồ sơ (I4), CCCD đang nằm trong phiếu lô chưa xử lý xong (QT-13), mã loại tài khoản. */
    private void checkAgainstDatabase(List<CheckedRow> rows) {
        Set<String> cccdSet = new LinkedHashSet<>();
        for (CheckedRow row : rows) {
            if (row.record.getCccd() != null) {
                cccdSet.add(row.record.getCccd());
            }
        }
        String[] cccds = cccdSet.toArray(new String[0]);
        Set<String> existing = new HashSet<>();
        Map<String, String> holders = new HashMap<>();
        if (cccds.length > 0) {
            existing.addAll(importBatchMapper.findExistingCustomerCccds(cccds));
            holders = holdersOf(cccds);
        }
        Set<String> accountTypeCodes = new HashSet<>(importBatchMapper.findAccountTypeCodes());
        for (CheckedRow row : rows) {
            String cccd = row.record.getCccd();
            if (existing.contains(cccd)) {
                row.addReason(ImportColumns.CCCD, EXISTING_CUSTOMER);
            } else if (holders.containsKey(cccd)) {
                row.addReason(ImportColumns.CCCD, inOpenBatch(holders.get(cccd)));
            }
            String code = row.record.getAccountTypeCode();
            if (code != null && !accountTypeCodes.contains(code)) {
                row.addReason(ImportColumns.ACCOUNT_TYPE_CODE, unknownAccountType(code));
                row.record.setAccountTypeCode(null);
            }
        }
    }

    private Map<String, String> holdersOf(String[] cccds) {
        Map<String, String> holders = new HashMap<>();
        if (cccds.length == 0) {
            return holders;
        }
        for (ImportCccdHolder holder : importBatchMapper.findOpenBatchHolders(cccds)) {
            holders.put(holder.getCccd(), holder.getTicketCode());
        }
        return holders;
    }

    private String[] cccdsOf(List<ImportRecheckRow> rows) {
        String[] cccds = new String[rows.size()];
        for (int index = 0; index < rows.size(); index++) {
            cccds[index] = rows.get(index).getCccd();
        }
        return cccds;
    }

    /**
     * Ô ngày: ô kiểu ngày đọc thẳng; ô chữ phải đúng dd/MM/yyyy; khác thì lý do định dạng. Ô trống trả null để
     * Bean Validation báo "Vui lòng nhập ...".
     */
    private LocalDate date(ImportSourceRow source, int column, String label, CheckedRow row) {
        ImportCell cell = source.cell(column);
        if (cell.date() != null) {
            return cell.date();
        }
        String text = cell.text().trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(text, DATE_TEXT);
        } catch (DateTimeParseException exception) {
            row.addFormatError(column, label + " sai định dạng, cần dd/MM/yyyy");
            return null;
        }
    }

    /** CCCD, điện thoại sai mà ô là kiểu số: Excel đã bỏ số 0 ở đầu, nên nhắc đổi ô sang kiểu Text. */
    private String textCellHint(ImportSourceRow source, int column) {
        boolean digitColumn = column == ImportColumns.CCCD || column == ImportColumns.PHONE;
        if (digitColumn && source.cell(column).numeric()) {
            return TEXT_CELL_HINT;
        }
        return "";
    }

    private void clearColumn(ImportRowRecord record, int column) {
        switch (column) {
            case ImportColumns.FULL_NAME -> record.setFullName(null);
            case ImportColumns.DATE_OF_BIRTH -> record.setDateOfBirth(null);
            case ImportColumns.GENDER -> record.setGender(null);
            case ImportColumns.CCCD -> record.setCccd(null);
            case ImportColumns.ID_ISSUE_DATE -> record.setIdIssueDate(null);
            case ImportColumns.ID_ISSUE_PLACE -> record.setIdIssuePlace(null);
            case ImportColumns.PHONE -> record.setPhone(null);
            case ImportColumns.EMAIL -> record.setEmail(null);
            case ImportColumns.ADDRESS -> record.setAddress(null);
            default -> {
            }
        }
    }

    /** Họ tên, giới tính, nơi cấp, địa chỉ: chuẩn hóa như hồ sơ của phiếu lẻ (NFC, gộp khoảng trắng); trống là null. */
    private String text(ImportCell cell) {
        return emptyToNull(TextNormalizer.normalize(cell.text()));
    }

    private String emptyToNull(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        return text;
    }

    static String inOpenBatch(String ticketCode) {
        return "CCCD đang nằm trong phiếu lô " + ticketCode + " chưa xử lý xong";
    }

    private static String unknownAccountType(String code) {
        return "Mã loại tài khoản " + code + " không tồn tại";
    }

    /** Một dòng đang kiểm: giá trị đã đổi và lý do lỗi theo cột. */
    private static final class CheckedRow {

        private final int rowNumber;
        private final ImportRowRecord record = new ImportRowRecord();
        private final List<Reason> reasons = new ArrayList<>();
        private final Set<Integer> formatErrorColumns = new HashSet<>();

        private CheckedRow(int rowNumber) {
            this.rowNumber = rowNumber;
            record.setRowNumber(rowNumber);
        }

        private void addReason(int column, String text) {
            reasons.add(new Reason(column, text));
        }

        private void addFormatError(int column, String text) {
            formatErrorColumns.add(column);
            addReason(column, text);
        }

        private boolean hasFormatError(int column) {
            return formatErrorColumns.contains(column);
        }

        /** Lý do theo thứ tự cột (cùng cột thì theo chữ, để lần chạy nào cũng ra cùng một câu), cắt còn 255 ký tự. */
        private String joinedReasons() {
            List<Reason> sorted = new ArrayList<>(reasons);
            sorted.sort(Comparator.comparingInt(Reason::column).thenComparing(Reason::text));
            List<String> texts = new ArrayList<>();
            for (Reason reason : sorted) {
                texts.add(reason.text());
            }
            String joined = String.join("; ", texts);
            if (joined.length() > REASON_MAX_LENGTH) {
                return joined.substring(0, REASON_MAX_LENGTH);
            }
            return joined;
        }
    }

    private record Reason(int column, String text) {
    }
}