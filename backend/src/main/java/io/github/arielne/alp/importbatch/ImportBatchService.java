package io.github.arielne.alp.importbatch;

import io.github.arielne.alp.account.AccountService;
import io.github.arielne.alp.auth.CurrentEmployee;
import io.github.arielne.alp.auth.CurrentEmployeeService;
import io.github.arielne.alp.catalog.AccountTypeService;
import io.github.arielne.alp.common.AuditNote;
import io.github.arielne.alp.common.Audited;
import io.github.arielne.alp.common.BusinessException;
import io.github.arielne.alp.common.FileStorage;
import io.github.arielne.alp.common.PersonalDataMasker;
import io.github.arielne.alp.common.TextNormalizer;
import io.github.arielne.alp.ticket.TicketCreated;
import io.github.arielne.alp.ticket.TicketRevisionService;
import io.github.arielne.alp.ticket.TicketService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

/**
 * Import mở tài khoản theo lô (CN-18, spec import): tải file lên và giao kiểm tra cho luồng nền, xem lô và các dòng,
 * tải file mẫu, file lỗi, file gốc, gửi lô thành phiếu lô, bỏ dòng và gửi lại, tạo cả lô khi phiếu được duyệt.
 * Người làm lấy từ hồ sơ người đang đăng nhập (QT-04). Ghi bảng ticket qua TicketService, TicketRevisionService và
 * bảng customer, account qua AccountService: importbatch chỉ ghi bảng của mình.
 */
@Slf4j
@Service
public class ImportBatchService {

    static final int PAGE_SIZE = 10;
    static final String XLSX_CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    static final String TEMPLATE_FILE_NAME = "mau-import-mo-tai-khoan.xlsx";
    static final String NOT_FOUND = "Không tìm thấy lô import";
    static final String ONLY_UPLOADER_VIEWS = "Chỉ người tải file lên được xem lô này";
    static final String ONLY_UPLOADER_SUBMITS = "Chỉ người tải file lên được gửi lô này";
    static final String EXCLUDED_BY_CREATOR = "Người tạo bỏ khi gửi lại";
    /** Ghi chú trả về dài tối đa chừng này ký tự; danh sách đủ nằm ở bảng khách trong lô (trang 2.4). */
    static final int RETURN_NOTE_MAX_LENGTH = 1000;
    /**
     * Khóa advisory của bước gửi lô (spec import mục 7 bước 2): mọi lần gửi xếp hàng qua khóa này. Số do app tự chọn,
     * chỉ cần không trùng khóa advisory khác trong cùng database (hiện app không dùng khóa advisory nào khác).
     */
    private static final long SUBMISSION_LOCK_KEY = 7_180_018L;
    private static final int MAX_FILE_NAME_LENGTH = 255;

    private final ImportBatchMapper importBatchMapper;
    private final ImportFileReader fileReader;
    private final ImportRowChecker rowChecker;
    private final ImportExcelWriter excelWriter;
    private final ImportCheckRunner checkRunner;
    private final ImportBatchChecker batchChecker;
    private final FileStorage fileStorage;
    private final CurrentEmployeeService currentEmployeeService;
    private final AccountTypeService accountTypeService;
    private final TicketService ticketService;
    private final TicketRevisionService ticketRevisionService;
    private final AccountService accountService;
    private final AuditNote auditNote;
    private final String bucket;

    /** bucket: tên bucket của file import (storage.s3.import-bucket trong application.yml). */
    public ImportBatchService(ImportBatchMapper importBatchMapper, ImportFileReader fileReader,
                              ImportRowChecker rowChecker, ImportExcelWriter excelWriter,
                              ImportCheckRunner checkRunner, ImportBatchChecker batchChecker,
                              FileStorage fileStorage, CurrentEmployeeService currentEmployeeService,
                              AccountTypeService accountTypeService, TicketService ticketService,
                              TicketRevisionService ticketRevisionService, AccountService accountService,
                              AuditNote auditNote, @Value("${storage.s3.import-bucket}") String bucket) {
        this.importBatchMapper = importBatchMapper;
        this.fileReader = fileReader;
        this.rowChecker = rowChecker;
        this.excelWriter = excelWriter;
        this.checkRunner = checkRunner;
        this.batchChecker = batchChecker;
        this.fileStorage = fileStorage;
        this.currentEmployeeService = currentEmployeeService;
        this.accountTypeService = accountTypeService;
        this.ticketService = ticketService;
        this.ticketRevisionService = ticketRevisionService;
        this.accountService = accountService;
        this.auditNote = auditNote;
        this.bucket = bucket;
    }

    /** File mẫu tạo mới mỗi lần tải (IT8), bảng mã loại tài khoản đọc từ danh mục. */
    public ImportFileContent template() {
        return new ImportFileContent(TEMPLATE_FILE_NAME, excelWriter.template(accountTypeService.findAll()));
    }

    /**
     * Tải file lên (spec import mục 6.2): kiểm nhanh (sai thì 400, chưa lưu gì), lưu file gốc lên Storage với tên
     * UUID (QT-10), thêm lô Đang kiểm tra và ghi audit trong 1 transaction. Commit xong mới giao việc kiểm tra cho
     * luồng nền, để luồng đó chắc chắn đọc được lô; transaction bị hủy thì xóa file vừa lưu.
     */
    @Transactional
    @Audited(action = "UPLOAD", objectType = "IMPORT_BATCH")
    public ImportUploaded upload(MultipartFile file) {
        CurrentEmployee uploader = currentEmployeeService.get();
        String fileName = safeFileName(file.getOriginalFilename());
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "Chỉ nhận file .xlsx");
        }
        byte[] content = readBytes(file);
        int totalRows = fileReader.inspect(content);
        ImportBatchRecord record = new ImportBatchRecord();
        record.setFileName(fileName);
        record.setStorageKey(UUID.randomUUID().toString());
        record.setTotalRows(totalRows);
        record.setCreatedBy(uploader.id());
        fileStorage.save(bucket, record.getStorageKey(), content, XLSX_CONTENT_TYPE);
        startCheckAfterCommit(record);
        importBatchMapper.insertBatch(record);
        auditNote.setObjectId(String.valueOf(record.getId()));
        auditNote.setDescription(fileName + " · " + ImportFileReader.formatCount(totalRows) + " dòng");
        return new ImportUploaded(record.getId());
    }

    /** Một lô: lô chưa gửi chỉ người tải lên xem được; lô đã gửi thì mọi Giao dịch viên, Kiểm soát viên (I10). */
    public ImportBatchView find(Long id) {
        ImportBatchRow batch = requireViewable(id);
        Map<String, Long> rowCounts = new LinkedHashMap<>();
        List<ImportCount> accountTypes = List.of();
        if (batch.getTicketId() != null) {
            rowCounts = countsOf(id);
            accountTypes = importBatchMapper.countByAccountType(id);
        }
        return new ImportBatchView(batch.getId(), batch.getStatus(), batch.getFileName(), batch.getTotalRows(),
                batch.getCheckedRows(), batch.getValidRows(), batch.getErrorRows(), batch.getCreatorName(),
                batch.getCreatedAt(), batch.getCheckedAt(), batch.getFailureReason(), batch.getTicketId(),
                batch.getTicketCode(), batch.getTicketStatus(), batch.getRequestingUnit(), rowCounts, accountTypes);
    }

    /**
     * Một trang 10 dòng của lô (bảng kết quả ở 3.11, bảng khách ở 2.4), cùng quyền xem như lô. q đúng 4 chữ số thì
     * tìm theo 4 số cuối CCCD, còn lại tìm trong họ tên không phân biệt dấu. CCCD che trước khi trả (QT-05, QT-06).
     */
    public ImportRowPage findRows(Long id, ImportRowQuery query) {
        requireViewable(id);
        ImportRowFilter filter = new ImportRowFilter();
        filter.setBatchId(id);
        if (query.result() != null) {
            filter.setResults(query.result().resultNames());
        }
        String keyword = TextNormalizer.normalize(query.q());
        if (keyword != null && keyword.matches("\\d{4}")) {
            filter.setCccdSuffix(keyword);
        } else if (keyword != null && !keyword.isEmpty()) {
            filter.setNameKeyword(keyword);
        }
        int page = 1;
        if (query.page() != null && query.page() > 1) {
            page = query.page();
        }
        filter.setOffset((page - 1L) * PAGE_SIZE);
        filter.setSize(PAGE_SIZE);
        List<ImportRowItem> items = importBatchMapper.findRows(filter);
        for (ImportRowItem item : items) {
            item.setCccd(PersonalDataMasker.maskCccd(item.getCccd()));
        }
        return new ImportRowPage(items, importBatchMapper.countRows(filter), countsOf(id));
    }

    /**
     * File các dòng lỗi (spec import mục 6.6): chỉ người tải lên, lô đã kiểm tra xong có dòng lỗi. Dựng từ file gốc
     * trên Storage để giữ đúng chữ người dùng đã gõ; không lưu file này ở đâu cả.
     */
    public ImportFileContent errorFile(Long id) {
        ImportBatchRow batch = requireBatch(importBatchMapper.findBatch(id));
        requireUploader(batch, currentEmployeeService.get(), "Chỉ người tải file lên được tải file lỗi");
        boolean checked = ImportBatchStatus.CHECKED.name().equals(batch.getStatus())
                || ImportBatchStatus.SUBMITTED.name().equals(batch.getStatus());
        if (!checked) {
            throw new BusinessException(HttpStatus.CONFLICT, "Lô chưa kiểm tra xong");
        }
        Map<Integer, String> reasons = new LinkedHashMap<>();
        for (ImportRowItem row : importBatchMapper.findErrorRows(id)) {
            reasons.put(row.getRowNumber(), row.getErrorReason());
        }
        if (reasons.isEmpty()) {
            throw new BusinessException(HttpStatus.CONFLICT, "Lô không có dòng lỗi");
        }
        byte[] original = fileStorage.read(bucket, batch.getStorageKey());
        return new ImportFileContent(errorFileName(batch.getFileName()),
                excelWriter.errorFile(fileReader.readRows(original), reasons));
    }

    /** File gốc của lô (QT-10), cùng quyền xem như lô (I10). */
    public ImportFileContent originalFile(Long id) {
        ImportBatchRow batch = requireViewable(id);
        return new ImportFileContent(batch.getFileName(), fileStorage.read(bucket, batch.getStorageKey()));
    }

    /**
     * Gửi lô (spec import mục 7), 1 transaction: khóa lô, kiểm người tải lên và trạng thái, xếp hàng qua khóa advisory
     * để 2 lô có chung CCCD gửi cùng lúc không cùng qua QT-13, kiểm lại các dòng hợp lệ. Có dòng vừa thành lỗi thì
     * đổi các dòng đó sang Lỗi và trả số dòng (I2): không ném exception để transaction vẫn lưu việc đổi dòng.
     * Còn lại thì tạo phiếu lô (TicketService.createBatch, có audit CREATE) và chuyển lô sang Đã gửi.
     * Khóa trước rồi mới đọc lô: 2 lần gửi cùng một lô cùng lúc thì lần sau thấy phiếu của lần đầu và nhận 409.
     */
    @Transactional
    public ImportSubmitResult submit(Long id, String requestingUnit) {
        CurrentEmployee uploader = currentEmployeeService.get();
        if (uploader.branchId() == null) {
            throw new BusinessException(HttpStatus.CONFLICT, "Bạn chưa được gán chi nhánh nên chưa tạo được phiếu");
        }
        importBatchMapper.lockBatch(id);
        ImportBatchRow batch = requireBatch(importBatchMapper.findBatch(id));
        requireUploader(batch, uploader, ONLY_UPLOADER_SUBMITS);
        requireSubmittable(batch);
        importBatchMapper.lockSubmissions(SUBMISSION_LOCK_KEY);
        List<ImportRecheckRow> validRows = importBatchMapper.findValidRows(id);
        Map<Long, String> broken = rowChecker.recheckForSubmit(validRows);
        if (!broken.isEmpty()) {
            for (Map.Entry<Long, String> entry : broken.entrySet()) {
                importBatchMapper.updateRowResult(entry.getKey(), ImportRowResult.ERROR.name(), entry.getValue());
            }
            importBatchMapper.refreshCounts(id);
            return ImportSubmitResult.broken(broken.size());
        }
        TicketCreated ticket = ticketService.createBatch(id, batch.getFileName(), validRows.size());
        importBatchMapper.markSubmitted(id, emptyToNull(TextNormalizer.normalize(requestingUnit)));
        return ImportSubmitResult.submitted(new ImportSubmitted(ticket.id(), ticket.code(), validRows.size()));
    }

    /**
     * Bỏ dòng rồi gửi lại phiếu lô Bị từ chối (spec import mục 8.4), 1 transaction: khóa phiếu trước (cùng thứ tự với
     * bước duyệt), mọi id phải là dòng hợp lệ của lô (400), còn ít nhất 1 dòng (409), đổi các dòng đó sang Đã bỏ, rồi
     * gửi lại phiếu (TicketRevisionService.resubmitBatch, có audit RESUBMIT). Không kiểm lại CCCD ở đây: các dòng vẫn
     * giữ chỗ (QT-13) suốt lúc phiếu Bị từ chối, bước duyệt kiểm lại lần cuối.
     */
    @Transactional
    public void resubmit(Long id, List<Long> excludedRowIds) {
        CurrentEmployee creator = currentEmployeeService.get();
        ImportBatchRow batch = requireBatch(importBatchMapper.findBatch(id));
        requireUploader(batch, creator, ONLY_UPLOADER_SUBMITS);
        if (batch.getTicketId() == null) {
            throw new BusinessException(HttpStatus.CONFLICT, "Lô chưa được gửi thành phiếu");
        }
        ticketRevisionService.lockBatchForResubmit(batch.getTicketId());
        List<ImportRecheckRow> validRows = importBatchMapper.findValidRows(id);
        Set<Long> excluded = new LinkedHashSet<>(excludedRowIds);
        List<Integer> excludedRowNumbers = new ArrayList<>();
        for (ImportRecheckRow row : validRows) {
            if (excluded.contains(row.getId())) {
                excludedRowNumbers.add(row.getRowNumber());
            }
        }
        if (excludedRowNumbers.size() != excluded.size()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "Dòng cần bỏ không còn trong phiếu, hãy tải lại trang");
        }
        int remaining = validRows.size() - excluded.size();
        if (remaining < 1) {
            throw new BusinessException(HttpStatus.CONFLICT, "Không còn dòng nào trong phiếu, hãy hủy phiếu");
        }
        if (!excluded.isEmpty()) {
            importBatchMapper.excludeRows(id, excluded.toArray(new Long[0]), EXCLUDED_BY_CREATOR);
        }
        ticketRevisionService.resubmitBatch(batch.getTicketId(), excludedRowNumbers, remaining);
    }

    /**
     * Bước tạo cả lô khi phiếu lô được duyệt (spec import mục 8.1 bước 2), BatchAccountCreator gọi ngay trong
     * transaction duyệt. Kiểm lại các dòng hợp lệ: có dòng hỏng thì đổi các dòng đó sang Đã bỏ kèm lý do và trả ghi
     * chú để trả phiếu về người tạo, chưa tạo gì. Không có thì tạo hồ sơ, tài khoản cho cả lô (AccountService) rồi đổi
     * các dòng sang Đã tạo. Trả kết quả chứ không ném exception khi lô có dòng hỏng, để transaction duyệt không bị
     * đánh dấu hủy trước khi Camunda đưa quy trình về bước sửa.
     */
    @Transactional
    public BatchApprovalResult createAccountsForTicket(String ticketCode) {
        ImportTicketRef ref = importBatchMapper.findTicketRef(ticketCode);
        if (ref == null || ref.getBatchId() == null) {
            throw new IllegalStateException("Phiếu " + ticketCode + " không phải phiếu lô");
        }
        List<ImportRecheckRow> validRows = importBatchMapper.findValidRows(ref.getBatchId());
        if (validRows.isEmpty()) {
            throw new IllegalStateException("Phiếu lô " + ticketCode + " không còn dòng hợp lệ");
        }
        Map<Long, String> broken = rowChecker.recheckForApproval(validRows);
        if (!broken.isEmpty()) {
            List<String> notes = new ArrayList<>();
            for (ImportRecheckRow row : validRows) {
                String reason = broken.get(row.getId());
                if (reason != null) {
                    importBatchMapper.updateRowResult(row.getId(), ImportRowResult.EXCLUDED.name(), reason);
                    notes.add("Dòng " + row.getRowNumber() + ": " + reason);
                }
            }
            return new BatchApprovalResult(0, returnNote(notes), broken.size());
        }
        try {
            accountService.openImportBatch(ref.getBatchId(), ref.getBranchId(), ref.getReviewedBy(),
                    ref.getTicketId());
        } catch (DataIntegrityViolationException exception) {
            // Phiếu lẻ vừa tạo hồ sơ cho 1 CCCD của lô ngay sau bước kiểm lại. Không ghi lỗi của database vào log vì
            // câu báo trùng khóa có số CCCD; lần bấm Duyệt sau sẽ thấy dòng hỏng ở bước kiểm lại.
            throw new BusinessException(HttpStatus.CONFLICT, "Có dòng vừa đổi, hãy bấm Duyệt lại");
        }
        int created = importBatchMapper.markRowsCreated(ref.getBatchId());
        return new BatchApprovalResult(created, null, 0);
    }

    /** Đã gửi mail cho khách của dòng này (spec import mục 9 bước 3); notification gọi sau mỗi mail. */
    @Transactional
    public void markRowMailSent(Long rowId) {
        importBatchMapper.markRowMailSent(rowId);
    }

    /**
     * Commit xong thì giao lô cho luồng nền; hàng đợi đầy thì lô sang Lỗi kiểm tra ngay. Transaction bị hủy (INSERT,
     * audit lỗi) thì xóa file vừa lưu, không để file mồ côi trên Storage.
     */
    private void startCheckAfterCommit(ImportBatchRecord record) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                startCheck(record.getId());
            }

            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_COMMITTED) {
                    return;
                }
                try {
                    fileStorage.delete(bucket, record.getStorageKey());
                } catch (RuntimeException exception) {
                    log.warn("Không xóa được file import {} sau khi transaction bị hủy: {}", record.getStorageKey(),
                            exception.getMessage());
                }
            }
        });
    }

    private void startCheck(Long batchId) {
        try {
            checkRunner.run(batchId);
        } catch (TaskRejectedException exception) {
            log.warn("Hàng đợi kiểm tra import đầy, lô {} sang Lỗi kiểm tra", batchId);
            try {
                batchChecker.failBusy(batchId);
            } catch (RuntimeException failure) {
                log.error("Không chuyển được lô import {} sang Lỗi kiểm tra", batchId, failure);
            }
        }
    }

    /** Lô có tồn tại và người xem được xem (I10): lô chưa gửi chỉ người tải lên; lô đã gửi thì mọi người dùng API. */
    private ImportBatchRow requireViewable(Long id) {
        ImportBatchRow batch = requireBatch(importBatchMapper.findBatch(id));
        if (batch.getTicketId() == null) {
            requireUploader(batch, currentEmployeeService.get(), ONLY_UPLOADER_VIEWS);
        }
        return batch;
    }

    private ImportBatchRow requireBatch(ImportBatchRow batch) {
        if (batch == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, NOT_FOUND);
        }
        return batch;
    }

    /** So id hồ sơ nhân viên, không so tên hay role (như người tạo phiếu, QT-01). */
    private void requireUploader(ImportBatchRow batch, CurrentEmployee employee, String message) {
        if (!batch.getCreatedBy().equals(employee.id())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, message);
        }
    }

    /** Chỉ gửi lô Kiểm tra xong còn dòng hợp lệ; lô đã gửi, đang kiểm tra, kiểm tra lỗi thì 409. */
    private void requireSubmittable(ImportBatchRow batch) {
        if (batch.getTicketId() != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "Lô này đã gửi thành phiếu " + batch.getTicketCode());
        }
        if (ImportBatchStatus.CHECKING.name().equals(batch.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Lô chưa kiểm tra xong");
        }
        if (ImportBatchStatus.FAILED.name().equals(batch.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Lô kiểm tra lỗi, hãy tải file lên lại");
        }
        if (batch.getValidRows() == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "Lô không có dòng hợp lệ để gửi");
        }
    }

    /** Số dòng của lô theo kết quả, cho số đếm của bảng; kết quả không có dòng nào thì không có khóa. */
    private Map<String, Long> countsOf(Long id) {
        Map<String, Long> counts = new HashMap<>();
        for (ImportCount count : importBatchMapper.countByResult(id)) {
            counts.put(count.getName(), count.getCount());
        }
        return counts;
    }

    /**
     * Ghi chú trả về: các dòng hỏng nối bằng "; ", dài quá RETURN_NOTE_MAX_LENGTH thì dừng lại và ghi số dòng còn lại.
     * Ghi chú vào biến quy trình Camunda (cột 4.000 ký tự) và lịch sử phiếu; không có họ tên, CCCD.
     */
    private String returnNote(List<String> notes) {
        StringBuilder note = new StringBuilder();
        for (int index = 0; index < notes.size(); index++) {
            String item = notes.get(index);
            if (!note.isEmpty() && note.length() + item.length() + 2 > RETURN_NOTE_MAX_LENGTH - 30) {
                note.append("; và ").append(notes.size() - index).append(" dòng khác");
                break;
            }
            if (!note.isEmpty()) {
                note.append("; ");
            }
            note.append(item);
        }
        return note.toString();
    }

    /** "danh-sach.xlsx" thành "danh-sach_loi.xlsx". */
    private String errorFileName(String fileName) {
        String baseName = fileName;
        if (fileName.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            baseName = fileName.substring(0, fileName.length() - ".xlsx".length());
        }
        return baseName + "_loi.xlsx";
    }

    /**
     * Tên gốc chỉ để hiện: bỏ phần đường dẫn (một số trình duyệt gửi cả đường dẫn trên máy người dùng), giữ 255 ký tự
     * cuối cho vừa cột file_name mà vẫn còn đuôi file.
     */
    private String safeFileName(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return "danh-sach.xlsx";
        }
        int lastSeparator = Math.max(originalFilename.lastIndexOf('/'), originalFilename.lastIndexOf('\\'));
        String name = TextNormalizer.normalize(originalFilename.substring(lastSeparator + 1));
        if (name.isEmpty()) {
            return "danh-sach.xlsx";
        }
        if (name.length() > MAX_FILE_NAME_LENGTH) {
            return name.substring(name.length() - MAX_FILE_NAME_LENGTH);
        }
        return name;
    }

    private byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException exception) {
            throw new UncheckedIOException("Không đọc được file tải lên", exception);
        }
    }

    private String emptyToNull(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        return text;
    }
}
