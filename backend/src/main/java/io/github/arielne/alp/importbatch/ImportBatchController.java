package io.github.arielne.alp.importbatch;

import io.github.arielne.alp.common.ApiErrorResponse;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * API import mở tài khoản theo lô (CN-18, spec import mục 5): file mẫu, tải file lên, xem lô và các dòng, file lỗi,
 * file gốc, gửi lô, bỏ dòng và gửi lại. Phân quyền theo role ở SecurityConfig (QT-07; Admin không gọi được API nào ở
 * đây); luật "người tải lên", "lô đã gửi" kiểm ở ImportBatchService vì phải đọc lô.
 */
@RestController
@RequestMapping("/api/imports")
@RequiredArgsConstructor
public class ImportBatchController {

    private static final MediaType XLSX = MediaType.parseMediaType(ImportBatchService.XLSX_CONTENT_TYPE);

    private final ImportBatchService importBatchService;

    /** File Excel mẫu (spec import mục 6.1). */
    @GetMapping("/template")
    public ResponseEntity<byte[]> template() {
        return download(importBatchService.template(), false);
    }

    /** Tải file lên: multipart, phần "file"; trả mã lô, việc kiểm tra từng dòng chạy nền. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ImportUploaded upload(@RequestPart("file") MultipartFile file) {
        return importBatchService.upload(file);
    }

    /** Một lô: trạng thái, tiến độ, số đếm; lô đã gửi thêm phiếu lô, số khách theo loại tài khoản. */
    @GetMapping("/{id}")
    public ImportBatchView find(@PathVariable Long id) {
        return importBatchService.find(id);
    }

    /** Một trang 10 dòng của lô, lọc theo kết quả, họ tên hoặc 4 số cuối CCCD; CCCD đã che. */
    @GetMapping("/{id}/rows")
    public ImportRowPage rows(@PathVariable Long id, @Valid ImportRowQuery query) {
        return importBatchService.findRows(id, query);
    }

    /**
     * File các dòng lỗi, chỉ người tải lên. File có đủ CCCD, điện thoại người đó đã nhập nên no-store: trình duyệt
     * không giữ lại bản sao trong bộ nhớ đệm.
     */
    @GetMapping("/{id}/error-file")
    public ResponseEntity<byte[]> errorFile(@PathVariable Long id) {
        return download(importBatchService.errorFile(id), true);
    }

    /** File gốc của lô, chỉ qua backend (QT-10). */
    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> originalFile(@PathVariable Long id) {
        return download(importBatchService.originalFile(id), true);
    }

    /**
     * Gửi lô thành 1 phiếu lô (CN-18 bước 6). Có dòng vừa thành lỗi lúc kiểm lại (I2) thì 409 kèm số dòng, phiếu chưa
     * được tạo nhưng các dòng đó đã được đổi sang Lỗi (transaction vẫn lưu).
     */
    @PostMapping("/{id}/submit")
    public ResponseEntity<Object> submit(@PathVariable Long id, @Valid @RequestBody ImportSubmitRequest request) {
        ImportSubmitResult result = importBatchService.submit(id, request.requestingUnit());
        if (result.submitted() == null) {
            String message = "Có " + result.brokenRows() + " dòng vừa thành lỗi, xem lại rồi bấm Gửi";
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(new ApiErrorResponse(HttpStatus.CONFLICT.value(), message));
        }
        return ResponseEntity.ok(result.submitted());
    }

    /** Bỏ các dòng đã chọn (có thể không bỏ dòng nào) rồi gửi lại phiếu lô Bị từ chối (CN-12, spec import I6). */
    @PostMapping("/{id}/resubmit")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resubmit(@PathVariable Long id, @Valid @RequestBody ImportResubmitRequest request) {
        importBatchService.resubmit(id, request.excludedRowIdsOrEmpty());
    }

    /**
     * Trả file xlsx để tải về: tên gốc mã hóa UTF-8 nên giữ được dấu tiếng Việt. Header X-Content-Type-Options:
     * nosniff do Spring Security gắn sẵn cho mọi response.
     */
    private ResponseEntity<byte[]> download(ImportFileContent file, boolean noStore) {
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(file.fileName(), StandardCharsets.UTF_8)
                .build();
        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString());
        if (noStore) {
            response.cacheControl(CacheControl.noStore());
        }
        return response.body(file.content());
    }
}
