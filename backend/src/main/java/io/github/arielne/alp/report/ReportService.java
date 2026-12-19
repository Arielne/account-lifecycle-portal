package io.github.arielne.alp.report;

import io.github.arielne.alp.account.AccountStatus;
import io.github.arielne.alp.auth.CurrentEmployee;
import io.github.arielne.alp.auth.CurrentEmployeeService;
import io.github.arielne.alp.common.AuditNote;
import io.github.arielne.alp.common.Audited;
import io.github.arielne.alp.common.BusinessException;
import io.github.arielne.alp.common.PersonalDataMasker;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Xem trước và xuất 3 báo cáo (CN-19, spec báo cáo mục 5, 6). Module chỉ đọc: không gọi Service của module nghiệp vụ
 * nào, chỉ auth (người xuất) và common. Xuất: đếm trước, quá giới hạn của định dạng thì 400 và không đọc dữ liệu; đọc
 * mọi dòng, tạo file trong bộ nhớ, trả về trong cùng request (không chạy nền). Mỗi lần xuất xong ghi 1 dòng audit
 * EXPORT (mục 9); xuất bị 400 không ghi vì AuditAspect chỉ ghi khi method chạy xong. Hàm xuất phải có @Transactional:
 * AuditLogService chỉ ghi dòng audit trong một transaction đang mở.
 */
@Service
@RequiredArgsConstructor
public class ReportService {

    private static final int PREVIEW_ROWS = 5;
    private static final String ALL = "Tất cả";
    private static final String ALL_BRANCHES = "Tất cả chi nhánh";
    // Id chi nhánh, loại tài khoản, người duyệt không có: báo cáo không có dòng nào, không báo lỗi (mục 4).
    private static final String NOT_FOUND = "(không có)";

    private static final List<ExcelColumn<AccountReportRow>> ACCOUNT_COLUMNS = List.of(
            ExcelColumn.text("Số tài khoản", 16, AccountReportRow::getAccountNumber),
            ExcelColumn.text("Chủ tài khoản", 28, AccountReportRow::getCustomerName),
            ExcelColumn.text("CCCD", 16, AccountReportRow::getCccd),
            ExcelColumn.text("Loại tài khoản", 26, AccountReportRow::getAccountTypeName),
            ExcelColumn.text("Trạng thái", 14, AccountReportRow::getStatusLabel),
            ExcelColumn.text("Chi nhánh", 26, AccountReportRow::getBranchName),
            ExcelColumn.date("Ngày mở", 12, AccountReportRow::getOpenedAt));

    private static final List<ExcelColumn<DormantReportRow>> DORMANT_COLUMNS = List.of(
            ExcelColumn.text("Số tài khoản", 16, DormantReportRow::getAccountNumber),
            ExcelColumn.text("Chủ tài khoản", 28, DormantReportRow::getCustomerName),
            ExcelColumn.text("Loại tài khoản", 26, DormantReportRow::getAccountTypeName),
            ExcelColumn.text("Chi nhánh", 26, DormantReportRow::getBranchName),
            ExcelColumn.date("Giao dịch gần nhất", 18, DormantReportRow::getLastTransactionAt),
            ExcelColumn.date("Ngủ đông từ", 14, DormantReportRow::getDormantSince));

    private static final List<ExcelColumn<ApprovedTicketReportRow>> APPROVED_TICKET_COLUMNS = List.of(
            ExcelColumn.text("Mã phiếu", 16, ApprovedTicketReportRow::getCode),
            ExcelColumn.text("Loại phiếu", 22, ApprovedTicketReportRow::getTypeLabel),
            ExcelColumn.text("Tài khoản", 24, ApprovedTicketReportRow::getAccountText),
            ExcelColumn.text("Chi nhánh", 26, ApprovedTicketReportRow::getBranchName),
            ExcelColumn.text("Người tạo", 24, ApprovedTicketReportRow::getCreatorName),
            ExcelColumn.text("Người duyệt", 24, ApprovedTicketReportRow::getReviewerName),
            ExcelColumn.dateTime("Duyệt lúc", 18, ApprovedTicketReportRow::getReviewedAt));

    private final ReportMapper reportMapper;
    private final ExcelReportWriter excelReportWriter;
    private final PdfReportRenderer pdfReportRenderer;
    private final CurrentEmployeeService currentEmployeeService;
    private final AuditNote auditNote;

    /** Người đã từng duyệt phiếu, cho ô lọc Người duyệt; không gọi KeyCloak. */
    public List<ReportReviewer> findReviewers() {
        return reportMapper.findReviewers();
    }

    public ReportPreview<AccountReportRow> previewAccounts(AccountReportFilter filter) {
        return new ReportPreview<>(findAccounts(filter, PREVIEW_ROWS), countAccounts(filter));
    }

    @Transactional
    @Audited(action = "EXPORT", objectType = "REPORT")
    public ReportFile exportAccounts(AccountReportFilter filter, ReportFormat format) {
        Instant exportedAt = Instant.now();
        requireWithinLimit(countAccounts(filter), format);
        List<AccountReportRow> rows = findAccounts(filter, null);
        String branchName = reportMapper.findBranchName(filter.branchId());
        String branch = branchLabel(filter.branchId(), branchName);
        String statuses = statusLabels(filter.statusesOrEmpty());
        String openedRange = ReportTexts.dateRange(filter.openedFrom(), filter.openedTo());
        byte[] content;
        if (format == ReportFormat.PDF) {
            ReportGroupBy groupBy = filter.groupByOrDefault();
            Map<String, Object> parameters = commonParameters(exportedAt, groupAccounts(rows, groupBy));
            parameters.put("chiNhanh", branch);
            parameters.put("trangThai", statuses == null ? ALL : statuses);
            parameters.put("ngayMo", openedRange == null ? ALL : openedRange);
            parameters.put("nhomTheo", groupBy.getLabel());
            content = pdfReportRenderer.render(ReportType.ACCOUNTS, parameters, rows);
        } else {
            content = excelReportWriter.write(ReportType.ACCOUNTS.getTitle(), ACCOUNT_COLUMNS, rows);
        }
        describe(ReportType.ACCOUNTS, format, rows.size(), shortBranch(branch), statuses,
                openedRange == null ? null : "mở " + openedRange);
        return file(ReportType.ACCOUNTS, branchName, format, content, exportedAt);
    }

    public ReportPreview<DormantReportRow> previewDormantAccounts(DormantReportFilter filter) {
        return new ReportPreview<>(findDormantAccounts(filter, PREVIEW_ROWS), countDormantAccounts(filter));
    }

    @Transactional
    @Audited(action = "EXPORT", objectType = "REPORT")
    public ReportFile exportDormantAccounts(DormantReportFilter filter, ReportFormat format) {
        Instant exportedAt = Instant.now();
        requireWithinLimit(countDormantAccounts(filter), format);
        List<DormantReportRow> rows = findDormantAccounts(filter, null);
        String branchName = reportMapper.findBranchName(filter.branchId());
        String branch = branchLabel(filter.branchId(), branchName);
        String accountType = filter.accountTypeId() == null ? null
                : nameOrNotFound(reportMapper.findAccountTypeName(filter.accountTypeId()));
        String dormantRange = ReportTexts.dateRange(filter.dormantFrom(), filter.dormantTo());
        byte[] content;
        if (format == ReportFormat.PDF) {
            String summary = "Tổng " + ReportTexts.count(rows.size()) + " tài khoản";
            Map<String, Object> parameters = commonParameters(exportedAt, summary);
            parameters.put("chiNhanh", branch);
            parameters.put("loaiTaiKhoan", accountType == null ? ALL : accountType);
            parameters.put("chuyenNguDong", dormantRange == null ? ALL : dormantRange);
            content = pdfReportRenderer.render(ReportType.DORMANT_ACCOUNTS, parameters, rows);
        } else {
            content = excelReportWriter.write(ReportType.DORMANT_ACCOUNTS.getTitle(), DORMANT_COLUMNS, rows);
        }
        describe(ReportType.DORMANT_ACCOUNTS, format, rows.size(), shortBranch(branch), accountType,
                dormantRange == null ? null : "ngủ đông " + dormantRange);
        return file(ReportType.DORMANT_ACCOUNTS, branchName, format, content, exportedAt);
    }

    public ReportPreview<ApprovedTicketReportRow> previewApprovedTickets(ApprovedTicketReportFilter filter) {
        return new ReportPreview<>(findApprovedTickets(filter, PREVIEW_ROWS), countApprovedTickets(filter));
    }

    @Transactional
    @Audited(action = "EXPORT", objectType = "REPORT")
    public ReportFile exportApprovedTickets(ApprovedTicketReportFilter filter, ReportFormat format) {
        Instant exportedAt = Instant.now();
        requireWithinLimit(countApprovedTickets(filter), format);
        List<ApprovedTicketReportRow> rows = findApprovedTickets(filter, null);
        String reviewedRange = ReportTexts.dateRange(filter.reviewedFrom(), filter.reviewedTo());
        String type = filter.type() == null ? null : filter.type().labelFor(null);
        String reviewer = filter.reviewerId() == null ? null
                : nameOrNotFound(reportMapper.findEmployeeName(filter.reviewerId()));
        byte[] content;
        if (format == ReportFormat.PDF) {
            String summary = "Tổng " + ReportTexts.count(rows.size()) + " phiếu";
            Map<String, Object> parameters = commonParameters(exportedAt, summary);
            parameters.put("duyetTrongKhoang", reviewedRange);
            parameters.put("loaiPhieu", type == null ? ALL : type);
            parameters.put("nguoiDuyet", reviewer == null ? ALL : reviewer);
            content = pdfReportRenderer.render(ReportType.APPROVED_TICKETS, parameters, rows);
        } else {
            content = excelReportWriter.write(ReportType.APPROVED_TICKETS.getTitle(), APPROVED_TICKET_COLUMNS,
                    rows);
        }
        describe(ReportType.APPROVED_TICKETS, format, rows.size(), "duyệt " + reviewedRange, type,
                reviewer == null ? null : "người duyệt " + reviewer);
        return file(ReportType.APPROVED_TICKETS, null, format, content, exportedAt);
    }

    private long countAccounts(AccountReportFilter filter) {
        return reportMapper.countAccounts(filter.statusesOrEmpty(), filter.branchId(), filter.openedFrom(),
                filter.openedTo());
    }

    /** CCCD che theo QT-05 ngay khi đọc, trước khi dòng tới bảng xem trước hay file. */
    private List<AccountReportRow> findAccounts(AccountReportFilter filter, Integer limit) {
        List<AccountReportRow> rows = reportMapper.findAccounts(filter.statusesOrEmpty(), filter.branchId(),
                filter.openedFrom(), filter.openedTo(), filter.groupByOrDefault().name(), limit);
        for (AccountReportRow row : rows) {
            row.setCccd(PersonalDataMasker.maskCccd(row.getCccd()));
        }
        return rows;
    }

    private long countDormantAccounts(DormantReportFilter filter) {
        return reportMapper.countDormantAccounts(filter.branchId(), filter.accountTypeId(),
                startOf(filter.dormantFrom()), endOf(filter.dormantTo()));
    }

    private List<DormantReportRow> findDormantAccounts(DormantReportFilter filter, Integer limit) {
        return reportMapper.findDormantAccounts(filter.branchId(), filter.accountTypeId(),
                startOf(filter.dormantFrom()), endOf(filter.dormantTo()), limit);
    }

    private long countApprovedTickets(ApprovedTicketReportFilter filter) {
        return reportMapper.countApprovedTickets(startOf(filter.reviewedFrom()), endOf(filter.reviewedTo()),
                filter.type(), filter.reviewerId());
    }

    private List<ApprovedTicketReportRow> findApprovedTickets(ApprovedTicketReportFilter filter, Integer limit) {
        return reportMapper.findApprovedTickets(startOf(filter.reviewedFrom()), endOf(filter.reviewedTo()),
                filter.type(), filter.reviewerId(), limit);
    }

    /** Quá số dòng tối đa của định dạng thì 400 với câu nhắc chọn Excel hoặc thu hẹp bộ lọc (CN-19, R1). */
    static void requireWithinLimit(long total, ReportFormat format) {
        if (total <= format.getMaxRows()) {
            return;
        }
        String advice = format == ReportFormat.PDF ? "hãy chọn Excel hoặc thu hẹp bộ lọc" : "hãy thu hẹp bộ lọc";
        throw new BusinessException(HttpStatus.BAD_REQUEST, "Báo cáo có " + ReportTexts.count(total) + " dòng. "
                + format.getLabel() + " tối đa " + ReportTexts.count(format.getMaxRows()) + " dòng, " + advice);
    }

    /**
     * Gán nhóm cho từng dòng của PDF (dòng đã xếp theo nhóm) và trả dòng tổng cuối báo cáo, ví dụ
     * "Tổng 724 · Hoạt động 689 · Phong tỏa 35"; đầu mỗi nhóm là "Trạng thái: Hoạt động · 689 tài khoản".
     */
    static String groupAccounts(List<AccountReportRow> rows, ReportGroupBy groupBy) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (AccountReportRow row : rows) {
            String key = groupBy == ReportGroupBy.BRANCH
                    ? ReportTexts.shortBranchName(row.getBranchName()) : row.getStatusLabel();
            row.setGroupKey(key);
            counts.merge(key, 1, Integer::sum);
        }
        for (AccountReportRow row : rows) {
            row.setGroupTitle(groupBy.getLabel() + ": " + row.getGroupKey() + " · "
                    + ReportTexts.count(counts.get(row.getGroupKey())) + " tài khoản");
        }
        StringBuilder summary = new StringBuilder("Tổng ").append(ReportTexts.count(rows.size()));
        counts.forEach((key, count) -> summary.append(" · ").append(key).append(' ').append(ReportTexts.count(count)));
        return summary.toString();
    }

    /** Phần đầu, chân trang chung của 3 mẫu PDF: lúc xuất, người xuất, dòng tổng cuối báo cáo. */
    private Map<String, Object> commonParameters(Instant exportedAt, String summary) {
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("xuatLuc", ReportTexts.dateTime(exportedAt.atZone(ReportTexts.VIETNAM).toOffsetDateTime()));
        parameters.put("nguoiXuat", exporterText(currentEmployeeService.get()));
        parameters.put("tongKet", summary);
        return parameters;
    }

    /** "Nguyễn Thị Lan · Giao dịch viên · Chi nhánh Tân Phú"; người giữ cả 2 role thì ghi cả 2. */
    private String exporterText(CurrentEmployee employee) {
        List<String> roles = new ArrayList<>();
        if (currentEmployeeService.currentUserHasRole("MAKER")) {
            roles.add("Giao dịch viên");
        }
        if (currentEmployeeService.currentUserHasRole("CHECKER")) {
            roles.add("Kiểm soát viên");
        }
        List<String> parts = new ArrayList<>();
        parts.add(employee.fullName());
        if (!roles.isEmpty()) {
            parts.add(String.join(", ", roles));
        }
        if (employee.branchName() != null) {
            parts.add(employee.branchName());
        }
        return String.join(" · ", parts);
    }

    /**
     * Mô tả dòng audit (mục 9): "Danh sách tài khoản · PDF · 724 dòng · Tân Phú · Hoạt động, Phong tỏa · mở
     * 01/10/2026–19/10/2026". Bộ lọc không chọn (null) thì bỏ qua; object_id là mã mẫu.
     */
    private void describe(ReportType type, ReportFormat format, int rowCount, String... filters) {
        List<String> parts = new ArrayList<>(List.of(type.getTitle(), format.getLabel(),
                ReportTexts.count(rowCount) + " dòng"));
        for (String filter : filters) {
            if (filter != null) {
                parts.add(filter);
            }
        }
        auditNote.setObjectId(type.getTemplateCode());
        auditNote.setDescription(String.join(" · ", parts));
    }

    private ReportFile file(ReportType type, String branchName, ReportFormat format, byte[] content,
                            Instant exportedAt) {
        return new ReportFile(ReportTexts.fileName(type, branchName, format, exportedAt), format.getContentType(),
                content);
    }

    /** Tên chi nhánh của bộ lọc: không chọn là "Tất cả chi nhánh". */
    private static String branchLabel(Long branchId, String branchName) {
        if (branchId == null) {
            return ALL_BRANCHES;
        }
        return nameOrNotFound(branchName);
    }

    private static String shortBranch(String branchLabel) {
        return ReportTexts.shortBranchName(branchLabel);
    }

    private static String nameOrNotFound(String name) {
        return name == null ? NOT_FOUND : name;
    }

    /** "Hoạt động, Phong tỏa" theo thứ tự vòng đời; không chọn trạng thái nào thì null. */
    private static String statusLabels(List<AccountStatus> statuses) {
        if (statuses.isEmpty()) {
            return null;
        }
        List<String> labels = new ArrayList<>();
        for (AccountStatus status : AccountStatus.values()) {
            if (statuses.contains(status)) {
                labels.add(status.getLabel());
            }
        }
        return String.join(", ", labels);
    }

    /** Ngày đầu của khoảng theo giờ Việt Nam: 00:00 ngày đó. */
    private static OffsetDateTime startOf(LocalDate date) {
        return date == null ? null : date.atStartOfDay(ReportTexts.VIETNAM).toOffsetDateTime();
    }

    /** Ngày cuối của khoảng theo giờ Việt Nam: trước 00:00 của ngày hôm sau. */
    private static OffsetDateTime endOf(LocalDate date) {
        return date == null ? null : date.plusDays(1).atStartOfDay(ReportTexts.VIETNAM).toOffsetDateTime();
    }
}
