-- V19: tiến độ kiểm tra, trạng thái Lỗi kiểm tra và index cho import theo lô (spec import mục 3.2).

-- checked_rows: số dòng đã kiểm, cho thanh tiến độ của màn Import. checked_at: lúc kiểm xong ("Xong lúc").
-- failure_reason: lý do lô sang FAILED; không chứa nội dung dòng nào của file.
ALTER TABLE app.import_batch
    ADD COLUMN checked_rows   int          NOT NULL DEFAULT 0,
    ADD COLUMN checked_at     timestamptz,
    ADD COLUMN failure_reason varchar(255);

-- FAILED: không kiểm tra được (đọc file lỗi, hệ thống bận, backend khởi động lại giữa chừng); người dùng tải file lại.
-- import_batch_status_check là tên Postgres tự đặt cho CHECK của cột status ở V4.
ALTER TABLE app.import_batch DROP CONSTRAINT import_batch_status_check;
ALTER TABLE app.import_batch ADD CONSTRAINT import_batch_status_check
    CHECK (status IN ('CHECKING', 'CHECKED', 'SUBMITTED', 'FAILED'));

-- Mỗi dòng Excel chỉ ghi 1 lần; cũng là index cho bảng kết quả xếp theo số dòng.
ALTER TABLE app.import_batch_row
    ADD CONSTRAINT uq_import_batch_row_number UNIQUE (import_batch_id, row_number);

-- Index một phần: chỉ chứa dòng hợp lệ, cho kiểm tra QT-13 (CCCD đang nằm trong phiếu lô chưa xử lý xong)
-- lúc kiểm file, lúc gửi, lúc duyệt.
CREATE INDEX idx_import_batch_row_cccd_valid ON app.import_batch_row (cccd) WHERE result = 'VALID';
