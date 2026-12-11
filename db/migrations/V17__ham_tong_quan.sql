-- V17: 3 Function tính số liệu cho màn Tổng quan (CN-06, spec Tổng quan mục 4). Chỉ module dashboard gọi các hàm này.
-- RETURNS TABLE: hàm trả về bảng, Mapper gọi bằng SELECT ... FROM app.<tên hàm>(...) như đọc một bảng thường.
-- LANGUAGE sql STABLE: thân hàm là 1 câu SELECT, chỉ đọc bảng và now(); kết quả đổi theo dữ liệu nên không IMMUTABLE.
-- "Quá 24 giờ" chỉ tính bằng app.ticket_is_overdue (V13); script này không có con số 24 nào.
-- Chỉ tạo hàm, không thêm bảng, cột hay index.

-- Số phiếu đang chờ kiểm soát viên duyệt và số phiếu trong đó đã chờ quá 24 giờ. Cùng điều kiện với màn Chờ duyệt và
-- badge menu Chờ duyệt: phiếu Chờ duyệt của chi nhánh người xem, trừ phiếu người xem tự tạo (QT-01, QT-04).
-- count không có GROUP BY nên luôn trả đúng 1 dòng; không có phiếu nào thì là 0 và 0.
CREATE FUNCTION app.dashboard_review_counts(p_branch_id bigint, p_reviewer_id bigint)
    RETURNS TABLE (pending_count bigint, overdue_count bigint)
    LANGUAGE sql STABLE
AS $$
    SELECT count(*),
           count(*) FILTER (WHERE app.ticket_is_overdue(t.last_submitted_at))
    FROM app.ticket t
    WHERE t.status = 'PENDING_APPROVAL'
      AND t.branch_id = p_branch_id
      AND t.created_by <> p_reviewer_id
$$;

-- Số phiếu Bị từ chối và số phiếu Chờ duyệt do người xem tạo.
CREATE FUNCTION app.dashboard_my_ticket_counts(p_creator_id bigint)
    RETURNS TABLE (rejected_count bigint, waiting_count bigint)
    LANGUAGE sql STABLE
AS $$
    SELECT count(*) FILTER (WHERE t.status = 'REJECTED'),
           count(*) FILTER (WHERE t.status = 'PENDING_APPROVAL')
    FROM app.ticket t
    WHERE t.created_by = p_creator_id
$$;

-- Số tài khoản theo 5 trạng thái, đếm mọi chi nhánh; luôn 5 dòng theo thứ tự mục 2.1 của file chức năng.
-- LEFT JOIN từ danh sách 5 mã giữ lại cả mã không có tài khoản nào, và count(a.id) không đếm giá trị rỗng nên ra 0.
-- 5 mã giống CHECK của cột account.status (V3): có trạng thái mới thì sửa cả hai bằng script mới.
CREATE FUNCTION app.dashboard_account_status_counts()
    RETURNS TABLE (status text, account_count bigint)
    LANGUAGE sql STABLE
AS $$
    SELECT s.status, count(a.id)
    FROM (VALUES (1, 'PENDING_OPEN'), (2, 'ACTIVE'), (3, 'BLOCKED'), (4, 'DORMANT'), (5, 'CLOSED'))
         AS s (position, status)
    LEFT JOIN app.account a ON a.status = s.status
    GROUP BY s.position, s.status
    ORDER BY s.position
$$;