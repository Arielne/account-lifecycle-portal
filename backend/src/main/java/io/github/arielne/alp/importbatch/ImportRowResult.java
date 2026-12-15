package io.github.arielne.alp.importbatch;

/**
 * Kết quả của một dòng Excel (cột import_batch_row.result, spec import mục 3.1):
 * - VALID: hợp lệ; chưa gửi, hoặc đang nằm trong phiếu lô.
 * - ERROR: lỗi khi kiểm tra file (hoặc vừa thành lỗi lúc gửi); không bao giờ vào phiếu.
 * - EXCLUDED: đã bỏ khỏi phiếu (người tạo bỏ khi gửi lại, hoặc hệ thống bỏ lúc duyệt); lý do ở error_reason.
 * - CREATED: đã tạo khách hàng và tài khoản (account_id).
 */
public enum ImportRowResult {
    VALID,
    ERROR,
    EXCLUDED,
    CREATED
}
