package io.github.arielne.alp.importbatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Test nhanh cho ImportRowChecker (spec import mục 14, test 3, 4): đọc ô thành giá trị, mỗi lỗi ở CN-18 bước 4, CCCD
 * lặp, CCCD đã có hồ sơ hoặc đang nằm trong phiếu lô. Bean Validation chạy thật; ImportBatchMapper là mock, chạy thật
 * trên database ở ImportBatchIT.
 */
class ImportRowCheckerTest {

    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

    private ValidatorFactory validatorFactory;
    private ImportBatchMapper importBatchMapper;
    private ImportRowChecker checker;

    @BeforeEach
    void setUp() {
        // "Hôm nay" tính theo giờ Việt Nam như app thật, để test không lệch ngày khi máy chạy giờ UTC.
        validatorFactory = Validation.byDefaultProvider().configure()
                .clockProvider(() -> Clock.system(VIETNAM))
                .buildValidatorFactory();
        Validator validator = validatorFactory.getValidator();
        importBatchMapper = mock(ImportBatchMapper.class);
        when(importBatchMapper.findAccountTypeCodes()).thenReturn(List.of("TTCN", "TKL"));
        when(importBatchMapper.findExistingCustomerCccds(any())).thenReturn(List.of());
        when(importBatchMapper.findOpenBatchHolders(any())).thenReturn(List.of());
        checker = new ImportRowChecker(validator, importBatchMapper);
    }

    @AfterEach
    void tearDown() {
        validatorFactory.close();
    }

    @Test
    @DisplayName("Test 3: dòng đủ ô hợp lệ; ngày ô kiểu ngày và ô chữ dd/MM/yyyy đều đọc được; họ tên NFD ra NFC")
    void validRowIsNormalized() {
        // Chuẩn bị
        ImportSourceRow textDates = source(2, ImportTestFiles.validRow(
                Normalizer.normalize("  Nguyễn   Văn An ", Normalizer.Form.NFD), "079090000001"));
        ImportSourceRow cellDates = source(3, ImportTestFiles.validRow("Trần Thị Bình", "079090000002"));
        cellDates.cells().set(ImportColumns.DATE_OF_BIRTH,
                new ImportCell("15/03/1990", true, LocalDate.of(1990, 3, 15)));
        cellDates.cells().set(ImportColumns.EMAIL, new ImportCell(" Binh.Tran@Example.com ", false, null));
        cellDates.cells().set(ImportColumns.ACCOUNT_TYPE_CODE, new ImportCell("tkl", false, null));

        // Chạy
        List<ImportRowRecord> rows = checker.check(9L, List.of(textDates, cellDates));

        // Kiểm tra kết quả
        assertEquals("VALID", rows.get(0).getResult());
        assertEquals("Nguyễn Văn An", rows.get(0).getFullName());
        assertEquals(LocalDate.of(1990, 3, 15), rows.get(0).getDateOfBirth());
        assertEquals(9L, rows.get(0).getImportBatchId());
        assertEquals("VALID", rows.get(1).getResult());
        assertEquals(LocalDate.of(1990, 3, 15), rows.get(1).getDateOfBirth());
        assertEquals("binh.tran@example.com", rows.get(1).getEmail());
        assertEquals("TKL", rows.get(1).getAccountTypeCode());
    }

    @Test
    @DisplayName("Test 3: CCCD ở ô số mất số 0 thì lỗi kèm nhắc kiểu Text; 31/02/2000 là sai định dạng,"
            + " không báo thiếu")
    void numericCccdAndImpossibleDate() {
        // Chuẩn bị
        ImportSourceRow source = source(2, ImportTestFiles.validRow("Nguyễn Văn An", "079090000001"));
        source.cells().set(ImportColumns.CCCD, new ImportCell("79090000001", true, null));
        source.cells().set(ImportColumns.DATE_OF_BIRTH, new ImportCell("31/02/2000", false, null));

        // Chạy
        ImportRowRecord row = checker.check(9L, List.of(source)).get(0);

        // Kiểm tra kết quả: lý do theo thứ tự cột, ô sai lưu rỗng
        assertEquals("ERROR", row.getResult());
        assertEquals("Ngày sinh sai định dạng, cần dd/MM/yyyy; Số CCCD phải đủ 12 chữ số (ô cần kiểu Text để giữ"
                + " số 0 ở đầu)", row.getErrorReason());
        assertNull(row.getCccd());
        assertNull(row.getDateOfBirth());
        assertEquals("Nguyễn Văn An", row.getFullName());
    }

    @Test
    @DisplayName("Test 4: mỗi lỗi ở CN-18 bước 4 ra đúng lý do")
    void eachRuleHasItsReason() {
        // Chuẩn bị
        List<ImportSourceRow> sources = new ArrayList<>();
        sources.add(withCell(2, ImportColumns.ID_ISSUE_PLACE, ""));
        sources.add(withCell(3, ImportColumns.CCCD, "07909000000"));
        sources.add(withCell(4, ImportColumns.PHONE, "09012"));
        sources.add(withCell(5, ImportColumns.EMAIL, "khach.example.com"));
        sources.add(withCell(6, ImportColumns.DATE_OF_BIRTH, "01/01/2099"));
        sources.add(withCell(7, ImportColumns.ACCOUNT_TYPE_CODE, "XYZ"));
        sources.add(withCell(8, ImportColumns.GENDER, "Khác"));
        sources.add(withCell(9, ImportColumns.ACCOUNT_TYPE_CODE, ""));

        // Chạy
        List<ImportRowRecord> rows = checker.check(9L, sources);

        // Kiểm tra kết quả
        assertEquals(List.of("Vui lòng nhập nơi cấp", "Số CCCD phải đủ 12 chữ số", "Số điện thoại gồm 10 đến 11 chữ số",
                "Email chưa đúng dạng", "Ngày sinh phải ở quá khứ; Ngày cấp không được trước ngày sinh",
                "Mã loại tài khoản XYZ không tồn tại",
                "Giới tính là Nam hoặc Nữ", "Vui lòng nhập mã loại tài khoản"), reasonsOf(rows));
        assertNull(rows.get(5).getAccountTypeCode());
    }

    @Test
    @DisplayName("Test 4: ngày sinh là hôm nay hoặc ngày mai, ngày cấp trước ngày sinh 1 ngày thì lỗi, ô sai lưu rỗng;"
            + " ngày cấp trùng ngày sinh thì hợp lệ")
    void birthDateAndIssueDateAreChecked() {
        // Chuẩn bị
        LocalDate today = LocalDate.now(VIETNAM);
        LocalDate birthDate = LocalDate.of(1990, 3, 15);
        List<ImportSourceRow> sources = List.of(
                withDates(2, today, today),
                withDates(3, today.plusDays(1), today),
                withDates(4, birthDate, birthDate.minusDays(1)),
                withDates(5, birthDate, birthDate));

        // Chạy
        List<ImportRowRecord> rows = checker.check(9L, sources);

        // Kiểm tra kết quả
        assertEquals(Arrays.asList("Ngày sinh phải ở quá khứ",
                "Ngày sinh phải ở quá khứ; Ngày cấp không được trước ngày sinh",
                "Ngày cấp không được trước ngày sinh", null), reasonsOf(rows));
        assertNull(rows.get(0).getDateOfBirth());
        assertNull(rows.get(2).getIdIssueDate());
        assertEquals("VALID", rows.get(3).getResult());
    }

    @Test
    @DisplayName("Test 4: khách mai mới đủ 15 tuổi thì lỗi, ô ngày sinh lưu rỗng; hôm nay vừa đủ 15 tuổi, 17 tuổi thì"
            + " hợp lệ (QT-14)")
    void customerMustBeAtLeast15() {
        // Chuẩn bị
        LocalDate fifteenToday = LocalDate.now(VIETNAM).minusYears(15);
        List<ImportSourceRow> sources = List.of(
                withDates(2, fifteenToday.plusDays(1), fifteenToday.plusDays(1)),
                withDates(3, fifteenToday, fifteenToday),
                withDates(4, fifteenToday.minusYears(2), fifteenToday));

        // Chạy
        List<ImportRowRecord> rows = checker.check(9L, sources);

        // Kiểm tra kết quả
        assertEquals(Arrays.asList("Khách hàng phải từ đủ 15 tuổi", null, null), reasonsOf(rows));
        assertNull(rows.get(0).getDateOfBirth());
        assertEquals(fifteenToday, rows.get(1).getDateOfBirth());
    }

    @Test
    @DisplayName("Test 4: email có dấu ở phần tên hoặc tên miền, có ký tự ẩn thì là dòng lỗi")
    void emailWithAccentIsError() {
        // Chuẩn bị: \u200b là ký tự không nhìn thấy, hay dính theo khi chép từ trang web
        List<ImportSourceRow> sources = List.of(
                withCell(2, ImportColumns.EMAIL, "tên.khách@example.com"),
                withCell(3, ImportColumns.EMAIL, "khach@exámple.com"),
                withCell(4, ImportColumns.EMAIL, "khach\u200b@example.com"));

        // Chạy
        List<ImportRowRecord> rows = checker.check(9L, sources);

        // Kiểm tra kết quả
        for (ImportRowRecord row : rows) {
            assertEquals("ERROR", row.getResult());
            assertEquals("Email không được có dấu hoặc ký tự lạ", row.getErrorReason());
            assertNull(row.getEmail());
        }
    }

    @Test
    @DisplayName("Test 4, I3: CCCD lặp trong file thì mọi dòng có số đó đều lỗi, kèm các dòng còn lại")
    void duplicateCccdMarksEveryRow() {
        // Chuẩn bị
        List<ImportSourceRow> sources = List.of(
                source(2, ImportTestFiles.validRow("Nguyễn Văn An", "079090000001")),
                source(5, ImportTestFiles.validRow("Trần Thị Bình", "079090000001")),
                source(6, ImportTestFiles.validRow("Lê Văn Cường", "079090000002")),
                source(7, ImportTestFiles.validRow("Phạm Thị Dung", "079090000001")));

        // Chạy
        List<ImportRowRecord> rows = checker.check(9L, sources);

        // Kiểm tra kết quả
        assertEquals(Arrays.asList("CCCD lặp với dòng 5, 7", "CCCD lặp với dòng 2, 7", null,
                "CCCD lặp với dòng 2, 5"), reasonsOf(rows));
        assertEquals("079090000001", rows.get(0).getCccd());
    }

    @Test
    @DisplayName("Test 4, I4, QT-13: CCCD đã có hồ sơ, hoặc đang nằm trong phiếu lô chưa xử lý xong, thì lỗi")
    void cccdKnownToDatabaseIsError() {
        // Chuẩn bị
        ImportCccdHolder holder = new ImportCccdHolder();
        holder.setCccd("079090000002");
        holder.setTicketCode("PYC-2026-0040");
        when(importBatchMapper.findExistingCustomerCccds(any())).thenReturn(List.of("079090000001"));
        when(importBatchMapper.findOpenBatchHolders(any())).thenReturn(List.of(holder));
        List<ImportSourceRow> sources = List.of(
                source(2, ImportTestFiles.validRow("Nguyễn Văn An", "079090000001")),
                source(3, ImportTestFiles.validRow("Trần Thị Bình", "079090000002")));

        // Chạy
        List<ImportRowRecord> rows = checker.check(9L, sources);

        // Kiểm tra kết quả
        assertEquals(List.of("CCCD đã có hồ sơ khách hàng — dùng Mở thêm tài khoản",
                "CCCD đang nằm trong phiếu lô PYC-2026-0040 chưa xử lý xong"), reasonsOf(rows));
    }

    @Test
    @DisplayName("Kiểm lại lúc duyệt: CCCD vừa có hồ sơ, mã loại tài khoản không còn thì ra lý do theo id dòng")
    void recheckForApprovalNamesBrokenRows() {
        // Chuẩn bị
        when(importBatchMapper.findExistingCustomerCccds(any())).thenReturn(List.of("079090000001"));
        List<ImportRecheckRow> rows = List.of(recheck(31L, "079090000001", "TTCN"), recheck(32L, "079090000002", "OLD"),
                recheck(33L, "079090000003", "TKL"));

        // Chạy
        Map<Long, String> broken = checker.recheckForApproval(rows);

        // Kiểm tra kết quả
        assertEquals(Map.of(31L, "CCCD đã có hồ sơ khách hàng", 32L, "Mã loại tài khoản OLD không tồn tại"), broken);
    }

    private ImportSourceRow withCell(int rowNumber, int column, String value) {
        ImportSourceRow source = source(rowNumber, ImportTestFiles.validRow("Nguyễn Văn An",
                String.format("0790900%05d", rowNumber)));
        source.cells().set(column, new ImportCell(value, false, null));
        return source;
    }

    /** Dòng hợp lệ, riêng 2 ô ngày là ô kiểu ngày của Excel. */
    private ImportSourceRow withDates(int rowNumber, LocalDate dateOfBirth, LocalDate idIssueDate) {
        ImportSourceRow source = withCell(rowNumber, ImportColumns.GENDER, "Nữ");
        source.cells().set(ImportColumns.DATE_OF_BIRTH, new ImportCell(dateOfBirth.toString(), true, dateOfBirth));
        source.cells().set(ImportColumns.ID_ISSUE_DATE, new ImportCell(idIssueDate.toString(), true, idIssueDate));
        return source;
    }

    private ImportSourceRow source(int rowNumber, Object[] values) {
        List<ImportCell> cells = new ArrayList<>();
        for (Object value : values) {
            cells.add(new ImportCell(value.toString(), false, null));
        }
        return new ImportSourceRow(rowNumber, cells);
    }

    private ImportRecheckRow recheck(Long id, String cccd, String accountTypeCode) {
        ImportRecheckRow row = new ImportRecheckRow();
        row.setId(id);
        row.setCccd(cccd);
        row.setAccountTypeCode(accountTypeCode);
        return row;
    }

    private List<String> reasonsOf(List<ImportRowRecord> rows) {
        List<String> reasons = new ArrayList<>();
        for (ImportRowRecord row : rows) {
            reasons.add(row.getErrorReason());
        }
        return reasons;
    }
}