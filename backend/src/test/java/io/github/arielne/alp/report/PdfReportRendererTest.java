package io.github.arielne.alp.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import io.github.arielne.alp.account.AccountStatus;
import io.github.arielne.alp.ticket.TicketType;
import java.io.IOException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Test nhanh cho 3 mẫu PDF (spec báo cáo mục 6.2, test 12): vẽ bằng mẫu thật và font Be Vietnam Pro của app, đọc lại
 * chữ từng trang bằng OpenPDF (đã gộp khoảng trắng). Ô hẹp hơn giá trị thì Jasper cắt bớt (ô không xuống dòng) hoặc
 * tách giá trị giữa chừng (ô được xuống dòng); cả 2 cách, chữ đọc lại không còn nguyên giá trị. Giá trị thử dùng chữ số
 * rộng nhất của font (0 và 4). Không cần Spring hay database; 3 mẫu biên dịch 1 lần cho cả lớp.
 */
class PdfReportRendererTest {

    private static final PdfReportRenderer RENDERER = new PdfReportRenderer(new ReportTemplates());
    private static final String EXPORTER = "Nguyễn Thị Lan · Giao dịch viên · Chi nhánh Tân Phú";
    private static final String ACCOUNT_PREFIX = "1020000";
    private static final String WIDE_ACCOUNT_NUMBER = "1044444444";
    private static final LocalDate WIDE_DATE = LocalDate.of(2026, 4, 24);
    private static final OffsetDateTime WIDE_DATE_TIME = OffsetDateTime.of(2026, 4, 24, 14, 44, 0, 0,
            ZoneOffset.ofHours(7));

    @Test
    @DisplayName("Test 12: Danh sách tài khoản in nguyên tiêu đề STT, số tài khoản, CCCD đã che, ngày mở đủ năm")
    void accountReportKeepsWholeValues() throws IOException {
        // Chuẩn bị
        AccountReportRow row = account(WIDE_ACCOUNT_NUMBER, AccountStatus.ACTIVE);
        row.setCccd("0444****4444");
        row.setOpenedAt(WIDE_DATE);

        // Chạy
        String text = accountPages(List.of(row)).get(0);

        // Kiểm tra kết quả
        assertTrue(text.contains("STT"), text);
        assertTrue(text.contains(WIDE_ACCOUNT_NUMBER), text);
        assertTrue(text.contains("0444****4444"), text);
        assertTrue(text.contains("24/04/2026"), text);
    }

    @Test
    @DisplayName("Test 12: Tài khoản ngủ đông in nguyên tiêu đề STT, số tài khoản, 2 cột ngày đủ năm")
    void dormantReportKeepsWholeDates() throws IOException {
        // Chuẩn bị
        DormantReportRow row = dormant(WIDE_ACCOUNT_NUMBER);
        row.setLastTransactionAt(WIDE_DATE);
        row.setDormantSince(WIDE_DATE);

        // Chạy
        String text = dormantPages(List.of(row)).get(0);

        // Kiểm tra kết quả
        assertTrue(text.contains("STT"), text);
        assertTrue(text.contains(WIDE_ACCOUNT_NUMBER), text);
        assertEquals(2, occurrences(text, "24/04/2026"), text);
    }

    @Test
    @DisplayName("Test 12: Phiếu đã duyệt in nguyên tiêu đề STT, mã phiếu, số tài khoản; Duyệt lúc chỉ xuống dòng ở dấu"
            + " cách giữa ngày và giờ")
    void approvedTicketReportKeepsWholeValues() throws IOException {
        // Chuẩn bị
        ApprovedTicketReportRow row = ticket("PYC-2026-4444", WIDE_ACCOUNT_NUMBER);
        row.setReviewedAt(WIDE_DATE_TIME);

        // Chạy
        String text = ticketPages(List.of(row)).get(0);

        // Kiểm tra kết quả: khoảng trắng đã gộp, nên ngày ở dòng trên, giờ ở dòng dưới vẫn đọc ra "24/04/2026 14:44"
        assertTrue(text.contains("STT"), text);
        assertTrue(text.contains("PYC-2026-4444"), text);
        assertTrue(text.contains(WIDE_ACCOUNT_NUMBER), text);
        assertTrue(text.contains("24/04/2026 14:44"), text);
    }

    @Test
    @DisplayName("Test 12: PDF tối đa 2.000 dòng, cột STT in nguyên số 2000")
    void numberColumnFitsLastRowOfLargestPdf() throws IOException {
        // Chuẩn bị
        List<DormantReportRow> rows = new ArrayList<>();
        for (int index = 0; index < ReportFormat.PDF.getMaxRows(); index++) {
            rows.add(dormant(accountNumber(index)));
        }

        // Chạy
        List<String> pages = dormantPages(rows);

        // Kiểm tra kết quả: "2000" đứng riêng, không lẫn với số tài khoản hay "2.000" của dòng tổng
        String lastPage = pages.get(pages.size() - 1);
        assertTrue((" " + lastPage + " ").contains(" 2000 "), lastPage);
    }

    @Test
    @DisplayName("Test 12: dòng tổng sang trang riêng thì trang đó vẫn có chân trang, trang trước có \"Còn tiếp ở trang"
            + " sau…\" (cả 3 mẫu)")
    void summaryAloneOnLastPageKeepsFooter() throws IOException {
        // Chuẩn bị: số dòng vừa đủ đầy trang 1 của từng mẫu nên dòng tổng phải sang trang 2. Dòng chữ ngắn để chiều cao
        // mỗi dòng cố định; đổi chiều cao các phần của mẫu thì phải chọn lại số dòng.
        List<AccountReportRow> accounts = new ArrayList<>();
        for (int index = 0; index < 28; index++) {
            accounts.add(account(accountNumber(index), index < 14 ? AccountStatus.ACTIVE : AccountStatus.BLOCKED));
        }
        List<DormantReportRow> dormant = new ArrayList<>();
        for (int index = 0; index < 31; index++) {
            dormant.add(dormant(accountNumber(index)));
        }
        List<ApprovedTicketReportRow> tickets = new ArrayList<>();
        for (int index = 0; index < 21; index++) {
            tickets.add(ticket(String.format("PYC-2026-%04d", index + 1), accountNumber(index)));
        }

        // Chạy
        List<String> accountPages = accountPages(accounts);
        List<String> dormantPages = dormantPages(dormant);
        List<String> ticketPages = ticketPages(tickets);

        // Kiểm tra kết quả
        assertSummaryAloneWithFooters(accountPages, "Tổng 28 · Hoạt động 14 · Phong tỏa 14");
        assertSummaryAloneWithFooters(dormantPages, "Tổng 31 tài khoản");
        assertSummaryAloneWithFooters(ticketPages, "Tổng 21 phiếu");
    }

    @Test
    @DisplayName("Báo cáo không có dòng nào: cả 3 mẫu ra 1 trang có tiêu đề cột và dòng tổng 0, không in chữ null")
    void emptyReportsHaveHeadersAndZeroTotal() throws IOException {
        // Chạy
        List<String> accountPages = accountPages(List.of());
        List<String> dormantPages = dormantPages(List.of());
        List<String> ticketPages = ticketPages(List.of());

        // Kiểm tra kết quả
        assertEmptyReport(accountPages, "Tổng 0");
        assertEmptyReport(dormantPages, "Tổng 0 tài khoản");
        assertEmptyReport(ticketPages, "Tổng 0 phiếu");
    }

    private static void assertEmptyReport(List<String> pages, String summary) {
        assertEquals(1, pages.size());
        String page = pages.get(0);
        assertTrue(page.contains("STT"), page);
        assertTrue(page.contains(summary), page);
        assertFalse(page.contains("null"), page);
    }

    /** Trang 2 chỉ có dòng tổng; mọi trang có người xuất và "Trang x / 2"; chỉ trang 1 có "Còn tiếp ở trang sau…". */
    private static void assertSummaryAloneWithFooters(List<String> pages, String summary) {
        String lastPage = pages.get(pages.size() - 1);
        assertEquals(2, pages.size(), lastPage);
        assertFalse(lastPage.contains(ACCOUNT_PREFIX),
                "Trang cuối còn dòng dữ liệu, cần chọn lại số dòng: " + lastPage);
        assertTrue(lastPage.contains(summary), lastPage);
        for (int number = 1; number <= pages.size(); number++) {
            String page = pages.get(number - 1);
            assertTrue(page.contains("Người xuất: " + EXPORTER), page);
            // "Trang 1 /" và tổng số trang là 2 ô chữ cạnh nhau nên chữ đọc lại có thể là "Trang 1 /2"
            assertTrue(page.matches(".*Trang " + number + " / ?" + pages.size() + ".*"), page);
            assertEquals(number < pages.size(), page.contains("Còn tiếp ở trang sau…"), page);
        }
    }

    private static List<String> accountPages(List<AccountReportRow> rows) throws IOException {
        Map<String, Object> parameters = parameters(ReportService.groupAccounts(rows, ReportGroupBy.STATUS));
        return pages(RENDERER.render(ReportType.ACCOUNTS, parameters, rows));
    }

    private static List<String> dormantPages(List<DormantReportRow> rows) throws IOException {
        Map<String, Object> parameters = parameters("Tổng " + ReportTexts.count(rows.size()) + " tài khoản");
        return pages(RENDERER.render(ReportType.DORMANT_ACCOUNTS, parameters, rows));
    }

    private static List<String> ticketPages(List<ApprovedTicketReportRow> rows) throws IOException {
        Map<String, Object> parameters = parameters("Tổng " + ReportTexts.count(rows.size()) + " phiếu");
        return pages(RENDERER.render(ReportType.APPROVED_TICKETS, parameters, rows));
    }

    /** Tham số chung và bộ lọc của cả 3 mẫu (mẫu bỏ qua tham số nó không khai báo); bộ lọc đều là "Tất cả". */
    private static Map<String, Object> parameters(String summary) {
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("xuatLuc", "15/12/2026 10:00");
        parameters.put("nguoiXuat", EXPORTER);
        parameters.put("tongKet", summary);
        for (String filter : List.of("chiNhanh", "trangThai", "ngayMo", "loaiTaiKhoan", "chuyenNguDong",
                "duyetTrongKhoang", "loaiPhieu", "nguoiDuyet")) {
            parameters.put(filter, "Tất cả");
        }
        parameters.put("nhomTheo", ReportGroupBy.STATUS.getLabel());
        return parameters;
    }

    /** Chữ của từng trang, khoảng trắng và xuống dòng gộp thành 1 dấu cách. */
    private static List<String> pages(byte[] pdf) throws IOException {
        PdfReader reader = new PdfReader(pdf);
        try {
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            List<String> pages = new ArrayList<>();
            for (int number = 1; number <= reader.getNumberOfPages(); number++) {
                pages.add(extractor.getTextFromPage(number).replaceAll("\\s+", " "));
            }
            return pages;
        } finally {
            reader.close();
        }
    }

    private static int occurrences(String text, String part) {
        int count = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) {
            count++;
        }
        return count;
    }

    private static String accountNumber(int index) {
        return String.valueOf(1020000001L + index);
    }

    /** Các dòng dưới đây dùng chữ ngắn để mỗi dòng của PDF chỉ cao 1 dòng chữ (Duyệt lúc luôn 2 dòng). */
    private static AccountReportRow account(String accountNumber, AccountStatus status) {
        AccountReportRow row = new AccountReportRow();
        row.setAccountNumber(accountNumber);
        row.setCustomerName("Lê Văn An");
        row.setCccd("0792****1234");
        row.setAccountTypeName("Tài khoản lương");
        row.setStatus(status);
        row.setBranchName("Hội sở");
        row.setOpenedAt(LocalDate.of(2026, 1, 1));
        return row;
    }

    private static DormantReportRow dormant(String accountNumber) {
        DormantReportRow row = new DormantReportRow();
        row.setAccountNumber(accountNumber);
        row.setCustomerName("Lê Văn An");
        row.setAccountTypeName("Tài khoản lương");
        row.setBranchName("Hội sở");
        row.setLastTransactionAt(LocalDate.of(2025, 1, 1));
        row.setDormantSince(LocalDate.of(2026, 1, 1));
        return row;
    }

    private static ApprovedTicketReportRow ticket(String code, String accountNumber) {
        ApprovedTicketReportRow row = new ApprovedTicketReportRow();
        row.setCode(code);
        row.setType(TicketType.PHONG_TOA);
        row.setAccountNumber(accountNumber);
        row.setBranchName("Hội sở");
        row.setCreatorName("Lê Văn An");
        row.setReviewerName("Võ Đức Anh");
        row.setReviewedAt(OffsetDateTime.of(2026, 1, 2, 9, 30, 0, 0, ZoneOffset.ofHours(7)));
        return row;
    }
}