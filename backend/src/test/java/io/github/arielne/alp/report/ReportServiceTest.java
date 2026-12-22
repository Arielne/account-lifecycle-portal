package io.github.arielne.alp.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.arielne.alp.account.AccountStatus;
import io.github.arielne.alp.auth.CurrentEmployee;
import io.github.arielne.alp.auth.CurrentEmployeeService;
import io.github.arielne.alp.common.AuditNote;
import io.github.arielne.alp.common.BusinessException;
import io.github.arielne.alp.ticket.TicketType;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

/**
 * Test nhanh cho ReportService (spec báo cáo mục 11, test 3, 5, 6): giới hạn số dòng, file Excel đọc lại bằng POI, mô
 * tả audit, tham số của mẫu PDF. Không dựng Spring: ReportMapper, PdfReportRenderer là mock; file Excel ghi thật.
 */
class ReportServiceTest {

    private static final ZoneOffset VIETNAM_OFFSET = ZoneOffset.ofHours(7);

    private ReportMapper reportMapper;
    private PdfReportRenderer pdfReportRenderer;
    private AuditNote auditNote;
    private ReportService reportService;

    @BeforeEach
    void setUp() {
        reportMapper = mock(ReportMapper.class);
        pdfReportRenderer = mock(PdfReportRenderer.class);
        CurrentEmployeeService currentEmployeeService = mock(CurrentEmployeeService.class);
        when(currentEmployeeService.get()).thenReturn(
                new CurrentEmployee(7L, "kc-lan", "Nguyễn Thị Lan", 3L, "Chi nhánh Tân Phú"));
        when(currentEmployeeService.currentUserHasRole("MAKER")).thenReturn(true);
        when(pdfReportRenderer.render(any(), any(), anyList())).thenReturn(new byte[] {0x25, 0x50, 0x44, 0x46});
        auditNote = new AuditNote();
        reportService = new ReportService(reportMapper, new ExcelReportWriter(), pdfReportRenderer,
                currentEmployeeService, auditNote);
    }

    @Test
    @DisplayName("Test 3: PDF 2.001 dòng thì 400 nhắc chọn Excel, không đọc dòng, không tạo file")
    void pdfOverLimitIsRejected() {
        // Chuẩn bị
        when(reportMapper.countAccounts(anyList(), any(), any(), any())).thenReturn(2001L);
        AccountReportFilter filter = new AccountReportFilter(null, null, null, null, null);

        // Chạy
        BusinessException exception = assertThrows(BusinessException.class,
                () -> reportService.exportAccounts(filter, ReportFormat.PDF));

        // Kiểm tra kết quả
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Báo cáo có 2.001 dòng. PDF tối đa 2.000 dòng, hãy chọn Excel hoặc thu hẹp bộ lọc",
                exception.getMessage());
        verify(reportMapper, never()).findAccounts(anyList(), any(), any(), any(), any(), any());
        verify(pdfReportRenderer, never()).render(any(), any(), anyList());
    }

    @Test
    @DisplayName("Khoảng ngày của cả 3 báo cáo ngoài năm 1900–2100: 400, không đọc database")
    void farDatesAreRejected() {
        // Chạy
        List<Executable> previews = List.of(
                () -> reportService.previewAccounts(
                        new AccountReportFilter(null, null, LocalDate.of(1, 1, 1), null, null)),
                () -> reportService.previewDormantAccounts(new DormantReportFilter(null, null, null, LocalDate.MAX)),
                () -> reportService.previewApprovedTickets(
                        new ApprovedTicketReportFilter(LocalDate.of(2026, 1, 1), LocalDate.MAX, null, null)));

        // Kiểm tra kết quả
        for (Executable preview : previews) {
            assertEquals(HttpStatus.BAD_REQUEST, assertThrows(BusinessException.class, preview).getStatus());
        }
        verifyNoInteractions(reportMapper);
    }

    @Test
    @DisplayName("Test 3: PDF đúng 2.000 dòng thì vẫn xuất")
    void pdfAtLimitIsExported() {
        // Chuẩn bị
        when(reportMapper.countDormantAccounts(any(), any(), any(), any())).thenReturn(2000L);
        when(reportMapper.findDormantAccounts(any(), any(), any(), any(), isNull())).thenReturn(List.of());

        // Chạy
        ReportFile file = reportService.exportDormantAccounts(new DormantReportFilter(null, null, null, null),
                ReportFormat.PDF);

        // Kiểm tra kết quả
        assertEquals("application/pdf", file.contentType());
        assertTrue(file.fileName().matches("tai-khoan-ngu-dong_\\d{8}\\.pdf"));
    }

    @Test
    @DisplayName("Test 3, R1: Excel 50.001 dòng thì 400 nhắc thu hẹp bộ lọc")
    void excelOverLimitIsRejected() {
        // Chuẩn bị
        when(reportMapper.countApprovedTickets(any(), any(), any(), any())).thenReturn(50_001L);
        ApprovedTicketReportFilter filter = new ApprovedTicketReportFilter(LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 12, 31), null, null);

        // Chạy
        BusinessException exception = assertThrows(BusinessException.class,
                () -> reportService.exportApprovedTickets(filter, ReportFormat.XLSX));

        // Kiểm tra kết quả
        assertEquals("Báo cáo có 50.001 dòng. Excel tối đa 50.000 dòng, hãy thu hẹp bộ lọc", exception.getMessage());
        verify(reportMapper, never()).findApprovedTickets(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Test 6: mô tả audit và tham số PDF của Danh sách tài khoản; nhóm theo trạng thái có dòng tổng")
    void accountsPdfDescribesFilterAndGroups() {
        // Chuẩn bị: chọn Phong tỏa trước Hoạt động; mô tả vẫn theo thứ tự vòng đời
        AccountReportFilter filter = new AccountReportFilter(List.of(AccountStatus.BLOCKED, AccountStatus.ACTIVE),
                3L, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 19), null);
        when(reportMapper.countAccounts(anyList(), eq(3L), any(), any())).thenReturn(3L);
        when(reportMapper.findAccounts(anyList(), eq(3L), any(), any(), eq("STATUS"), isNull())).thenReturn(
                new ArrayList<>(List.of(account("1024118603", AccountStatus.ACTIVE, "Chi nhánh Tân Phú"),
                        account("1024118604", AccountStatus.ACTIVE, "Chi nhánh Tân Phú"),
                        account("1024118605", AccountStatus.BLOCKED, "Chi nhánh Tân Phú"))));
        when(reportMapper.findBranchName(3L)).thenReturn("Chi nhánh Tân Phú");

        // Chạy
        ReportFile file = reportService.exportAccounts(filter, ReportFormat.PDF);

        // Kiểm tra kết quả
        assertEquals("BC-TK-01", auditNote.getObjectId());
        assertEquals("Danh sách tài khoản · PDF · 3 dòng · Tân Phú · Hoạt động, Phong tỏa · mở 01/10/2026–19/10/2026",
                auditNote.getDescription());
        assertTrue(file.fileName().matches("tai-khoan_TanPhu_\\d{8}\\.pdf"));
        Map<String, Object> parameters = capturePdfParameters(ReportType.ACCOUNTS);
        assertEquals("Chi nhánh Tân Phú", parameters.get("chiNhanh"));
        assertEquals("Hoạt động, Phong tỏa", parameters.get("trangThai"));
        assertEquals("01/10/2026–19/10/2026", parameters.get("ngayMo"));
        assertEquals("Trạng thái", parameters.get("nhomTheo"));
        assertEquals("Tổng 3 · Hoạt động 2 · Phong tỏa 1", parameters.get("tongKet"));
        assertEquals("Nguyễn Thị Lan · Giao dịch viên · Chi nhánh Tân Phú", parameters.get("nguoiXuat"));
    }

    @Test
    @DisplayName("PDF nhóm theo chi nhánh: đầu nhóm và dòng tổng dùng tên chi nhánh ngắn")
    void accountsGroupedByBranch() {
        // Chuẩn bị
        List<AccountReportRow> rows = List.of(account("1024118603", AccountStatus.ACTIVE, "Chi nhánh Quận 7"),
                account("1024118604", AccountStatus.DORMANT, "Chi nhánh Tân Phú"),
                account("1024118605", AccountStatus.ACTIVE, "Chi nhánh Tân Phú"));

        // Chạy
        String summary = ReportService.groupAccounts(rows, ReportGroupBy.BRANCH);

        // Kiểm tra kết quả
        assertEquals("Tổng 3 · Quận 7 1 · Tân Phú 2", summary);
        assertEquals("Chi nhánh: Quận 7 · 1 tài khoản", rows.get(0).getGroupTitle());
        assertEquals("Chi nhánh: Tân Phú · 2 tài khoản", rows.get(2).getGroupTitle());
    }

    @Test
    @DisplayName("Test 5: Excel Danh sách tài khoản đúng cột của mục 5.1, CCCD đã che, không có điện thoại, email")
    void accountsExcelHasSpecColumnsAndMaskedCccd() throws IOException {
        // Chuẩn bị
        AccountReportRow row = account("1024118603", AccountStatus.ACTIVE, "Chi nhánh Tân Phú");
        row.setCccd("079012341234");
        when(reportMapper.countAccounts(anyList(), any(), any(), any())).thenReturn(1L);
        when(reportMapper.findAccounts(anyList(), any(), any(), any(), any(), isNull())).thenReturn(List.of(row));

        // Chạy
        ReportFile file = reportService.exportAccounts(new AccountReportFilter(null, null, null, null, null),
                ReportFormat.XLSX);

        // Kiểm tra kết quả
        assertEquals("Danh sách tài khoản · Excel · 1 dòng · Tất cả chi nhánh", auditNote.getDescription());
        assertTrue(file.fileName().matches("tai-khoan_\\d{8}\\.xlsx"));
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(file.content()))) {
            Row header = workbook.getSheetAt(0).getRow(0);
            List<String> headers = new ArrayList<>();
            header.forEach(cell -> headers.add(cell.getStringCellValue()));
            assertEquals(List.of("Số tài khoản", "Chủ tài khoản", "CCCD", "Loại tài khoản", "Trạng thái",
                    "Chi nhánh", "Ngày mở"), headers);
            Row first = workbook.getSheetAt(0).getRow(1);
            assertEquals("0790****1234", first.getCell(2).getStringCellValue());
            assertEquals("Hoạt động", first.getCell(4).getStringCellValue());
        }
    }

    @Test
    @DisplayName("Xem trước trả 5 dòng đầu, tổng số dòng và CCCD đã che")
    void previewReturnsFirstRowsAndTotal() {
        // Chuẩn bị
        AccountReportRow row = account("1024118603", AccountStatus.ACTIVE, "Chi nhánh Tân Phú");
        row.setCccd("079012341234");
        when(reportMapper.countAccounts(anyList(), any(), any(), any())).thenReturn(724L);
        when(reportMapper.findAccounts(anyList(), any(), any(), any(), eq("STATUS"), eq(5))).thenReturn(List.of(row));

        // Chạy
        ReportPreview<AccountReportRow> preview = reportService.previewAccounts(
                new AccountReportFilter(List.of(), null, null, null, null));

        // Kiểm tra kết quả
        assertEquals(724L, preview.total());
        assertEquals("0790****1234", preview.rows().getFirst().getCccd());
        assertNull(auditNote.getDescription());
    }

    @Test
    @DisplayName("Khoảng ngày ngủ đông đổi sang mốc giờ Việt Nam: từ 0 giờ ngày đầu tới trước 0 giờ ngày sau ngày cuối")
    void dormantRangeUsesVietnamBounds() {
        // Chuẩn bị
        DormantReportFilter filter = new DormantReportFilter(null, 4L, LocalDate.of(2026, 10, 1),
                LocalDate.of(2026, 10, 19));
        OffsetDateTime start = OffsetDateTime.of(2026, 10, 1, 0, 0, 0, 0, VIETNAM_OFFSET);
        OffsetDateTime end = OffsetDateTime.of(2026, 10, 20, 0, 0, 0, 0, VIETNAM_OFFSET);
        when(reportMapper.countDormantAccounts(isNull(), eq(4L), eq(start), eq(end))).thenReturn(0L);
        when(reportMapper.findDormantAccounts(isNull(), eq(4L), eq(start), eq(end), isNull())).thenReturn(List.of());
        when(reportMapper.findAccountTypeName(4L)).thenReturn("Tiết kiệm không kỳ hạn");

        // Chạy
        reportService.exportDormantAccounts(filter, ReportFormat.XLSX);

        // Kiểm tra kết quả
        assertEquals("BC-TK-02", auditNote.getObjectId());
        assertEquals("Tài khoản ngủ đông · Excel · 0 dòng · Tất cả chi nhánh · Tiết kiệm không kỳ hạn"
                + " · ngủ đông 01/10/2026–19/10/2026", auditNote.getDescription());
    }

    @Test
    @DisplayName("Test 6: mô tả audit Phiếu đã duyệt; người duyệt không có thì ghi (không có), không báo lỗi")
    void approvedTicketsDescription() {
        // Chuẩn bị
        ApprovedTicketReportFilter filter = new ApprovedTicketReportFilter(LocalDate.of(2026, 10, 1),
                LocalDate.of(2026, 10, 19), TicketType.GO_PHONG_TOA, 99L);
        when(reportMapper.countApprovedTickets(any(), any(), eq(TicketType.GO_PHONG_TOA), eq(99L))).thenReturn(0L);
        when(reportMapper.findApprovedTickets(any(), any(), any(), any(), isNull())).thenReturn(List.of());

        // Chạy
        ReportFile file = reportService.exportApprovedTickets(filter, ReportFormat.PDF);

        // Kiểm tra kết quả
        assertEquals("BC-PYC-01", auditNote.getObjectId());
        assertEquals("Phiếu đã duyệt · PDF · 0 dòng · duyệt 01/10/2026–19/10/2026 · Gỡ phong tỏa"
                + " · người duyệt (không có)", auditNote.getDescription());
        assertTrue(file.fileName().matches("phieu-da-duyet_\\d{8}\\.pdf"));
        Map<String, Object> parameters = capturePdfParameters(ReportType.APPROVED_TICKETS);
        assertEquals("Tổng 0 phiếu", parameters.get("tongKet"));
        assertEquals("(không có)", parameters.get("nguoiDuyet"));
    }

    @Test
    @DisplayName("Phiếu lô ghi Theo lô kèm số tài khoản đã tạo; Gỡ phong tỏa từ Ngủ đông là Kích hoạt lại")
    void approvedTicketRowTexts() {
        // Chuẩn bị
        ApprovedTicketReportRow batch = new ApprovedTicketReportRow();
        batch.setType(TicketType.MO_TK_THEO_LO);
        batch.setBatchAccountCount(1186);
        ApprovedTicketReportRow reactivate = new ApprovedTicketReportRow();
        reactivate.setType(TicketType.GO_PHONG_TOA);
        reactivate.setFromStatus(AccountStatus.DORMANT);
        reactivate.setAccountNumber("1024118603");

        // Chạy, kiểm tra kết quả
        assertEquals("Theo lô · 1.186 tài khoản", batch.getAccountText());
        assertEquals("Mở tài khoản theo lô", batch.getTypeLabel());
        assertEquals("1024118603", reactivate.getAccountText());
        assertEquals("Kích hoạt lại", reactivate.getTypeLabel());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> capturePdfParameters(ReportType type) {
        ArgumentCaptor<Map<String, Object>> parameters = ArgumentCaptor.forClass(Map.class);
        verify(pdfReportRenderer).render(eq(type), parameters.capture(), anyList());
        return parameters.getValue();
    }

    private static AccountReportRow account(String accountNumber, AccountStatus status, String branchName) {
        AccountReportRow row = new AccountReportRow();
        row.setAccountNumber(accountNumber);
        row.setCustomerName("Khách giả");
        row.setCccd("079000000000");
        row.setAccountTypeName("Thanh toán cá nhân");
        row.setStatus(status);
        row.setBranchName(branchName);
        row.setOpenedAt(LocalDate.of(2026, 10, 1));
        return row;
    }
}
