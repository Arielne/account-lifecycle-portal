package io.github.arielne.alp.report;

import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * API của màn Xuất báo cáo (CN-19, spec báo cáo mục 4). Bộ lọc gửi trong thân request (POST) vì có danh sách trạng
 * thái; xem trước và xuất dùng chung 1 bộ lọc. Chỉ Giao dịch viên, Kiểm soát viên gọi được (luật ở SecurityConfig;
 * Admin nhận 403). format lạ hoặc thiếu thì Spring trả 400 trước khi vào đây.
 */
@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;

    @GetMapping("/reviewers")
    public List<ReportReviewer> reviewers() {
        return reportService.findReviewers();
    }

    @PostMapping("/accounts/preview")
    public ReportPreview<AccountReportRow> previewAccounts(@Valid @RequestBody AccountReportFilter filter) {
        return reportService.previewAccounts(filter);
    }

    @PostMapping("/accounts/export")
    public ResponseEntity<byte[]> exportAccounts(@Valid @RequestBody AccountReportFilter filter,
                                                 @RequestParam ReportFormat format) {
        return download(reportService.exportAccounts(filter, format));
    }

    @PostMapping("/dormant-accounts/preview")
    public ReportPreview<DormantReportRow> previewDormantAccounts(@Valid @RequestBody DormantReportFilter filter) {
        return reportService.previewDormantAccounts(filter);
    }

    @PostMapping("/dormant-accounts/export")
    public ResponseEntity<byte[]> exportDormantAccounts(@Valid @RequestBody DormantReportFilter filter,
                                                        @RequestParam ReportFormat format) {
        return download(reportService.exportDormantAccounts(filter, format));
    }

    @PostMapping("/approved-tickets/preview")
    public ReportPreview<ApprovedTicketReportRow> previewApprovedTickets(
            @Valid @RequestBody ApprovedTicketReportFilter filter) {
        return reportService.previewApprovedTickets(filter);
    }

    @PostMapping("/approved-tickets/export")
    public ResponseEntity<byte[]> exportApprovedTickets(@Valid @RequestBody ApprovedTicketReportFilter filter,
                                                        @RequestParam ReportFormat format) {
        return download(reportService.exportApprovedTickets(filter, format));
    }

    /**
     * Trả file để tải về (spec báo cáo mục 6): tên file mã hóa UTF-8 (filename*), không cho trình duyệt, proxy giữ
     * bản sao vì file có dữ liệu khách hàng. Header X-Content-Type-Options: nosniff do Spring Security gắn sẵn.
     */
    private ResponseEntity<byte[]> download(ReportFile file) {
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(file.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .cacheControl(CacheControl.noStore())
                .body(file.content());
    }
}
