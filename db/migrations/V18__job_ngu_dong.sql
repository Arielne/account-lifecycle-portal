-- V18: job chuyển tài khoản sang Ngủ đông (CN-25, spec khách hàng tài khoản mục 11). Đây là ngoại lệ duy nhất đổi
-- trạng thái tài khoản không qua phiếu (QT-02).
-- Stored Procedure: khác Function ở chỗ không trả giá trị và được gọi bằng CALL. pg_cron gọi procedure này mỗi đêm lúc
-- 0 giờ Việt Nam; lịch đặt một lần trên Supabase, ngoài Flyway (mục 11.4), nên script không đụng tới pg_cron và chạy
-- được cả trên Postgres không có pg_cron như Postgres của test.
-- Cả lần chạy là một transaction: một câu lỗi thì không tài khoản nào bị chuyển.

-- run_at: lúc chạy, mặc định now(). pg_cron gọi CALL app.mark_dormant_accounts() không truyền gì nên dùng giờ thật;
-- test truyền một thời điểm cố định để kiểm ngày ranh giới và giờ Việt Nam.
CREATE PROCEDURE app.mark_dormant_accounts(run_at timestamptz DEFAULT now())
    LANGUAGE plpgsql
AS $$
DECLARE
    -- Hôm nay theo giờ Việt Nam. Không dùng CURRENT_DATE: Supabase chạy giờ UTC, lúc 0 giờ Việt Nam thì CURRENT_DATE
    -- vẫn là hôm qua.
    today_in_vietnam date := (run_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date;
    due_account      record;
BEGIN
    -- Tài khoản Hoạt động đã tới ngày tròn số tháng "Chuyển ngủ đông sau" của loại tài khoản, tính từ ngày giao dịch
    -- gần nhất (cộng tháng theo lịch: 31/08 cộng 6 tháng là 28/02), và không có phiếu Chờ duyệt (D7). Phiếu Bị từ chối
    -- không chặn. So "không sau hôm nay" chứ không "đúng hôm nay": đêm nào job không chạy thì đêm sau vẫn bắt được.
    -- FOR UPDATE OF a: khóa từng dòng tài khoản như khi duyệt phiếu, để job và phiếu cùng tài khoản phải chờ nhau.
    -- Dòng vừa được phiếu đổi sang trạng thái khác thì Postgres đọc lại, thấy không còn ACTIVE và bỏ qua.
    FOR due_account IN
        SELECT a.id, a.account_number, t.dormant_after_months
        FROM app.account a
        JOIN app.account_type t ON t.id = a.account_type_id
        WHERE a.status = 'ACTIVE'
          AND (a.last_transaction_at + make_interval(months => t.dormant_after_months))::date <= today_in_vietnam
          AND NOT EXISTS (SELECT 1
                          FROM app.ticket pending
                          WHERE pending.account_id = a.id AND pending.status = 'PENDING_APPROVAL')
        ORDER BY a.id
        FOR UPDATE OF a
    LOOP
        -- Giữ nguyên ngày giao dịch gần nhất: tài khoản chỉ đổi trạng thái.
        UPDATE app.account
        SET status = 'DORMANT', updated_at = now()
        WHERE id = due_account.id;

        -- Vòng đời tài khoản: không có phiếu, không có người làm, tức Hệ thống (spec phiếu mục 3.3).
        INSERT INTO app.account_status_history (account_id, from_status, to_status)
        VALUES (due_account.id, 'ACTIVE', 'DORMANT');

        -- Audit log (CN-25): job chạy trong database nên không qua AuditAspect của backend, procedure tự ghi.
        -- Người làm, IP, mã request để rỗng; màn Audit log hiện "Hệ thống (job)".
        INSERT INTO app.audit_log (occurred_at, action, object_type, object_id, description, source)
        VALUES (now(), 'CHANGE_STATUS', 'ACCOUNT', due_account.account_number,
                'Hoạt động → Ngủ đông · Không phát sinh giao dịch trong ' || due_account.dormant_after_months
                    || ' tháng',
                'app.mark_dormant_accounts');
    END LOOP;
END;
$$;