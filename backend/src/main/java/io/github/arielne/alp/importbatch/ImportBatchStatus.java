package io.github.arielne.alp.importbatch;

/**
 * Trạng thái của lô import (cột import_batch.status, spec import mục 3.2):
 * - CHECKING: đang kiểm tra từng dòng ở luồng chạy nền.
 * - CHECKED: kiểm tra xong, chờ người tải lên gửi phiếu.
 * - SUBMITTED: đã gộp các dòng hợp lệ thành 1 phiếu lô.
 * - FAILED: không kiểm tra được (đọc file lỗi, hệ thống bận, backend khởi động lại); người dùng tải file lên lại.
 */
public enum ImportBatchStatus {
    CHECKING,
    CHECKED,
    SUBMITTED,
    FAILED
}
