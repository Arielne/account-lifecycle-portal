# Module Tổng quan

Spec cho module `dashboard` (CN-06): màn 2.2 Tổng quan ở route `/`, màn đầu tiên sau khi đăng nhập, cho cả 3 role. Việc đang chờ người dùng nằm trên cùng; số liệu tính bằng Function trong DB. Module chỉ đọc: 3 API GET, không ghi bảng nào. Các điểm ở mục 12 đã chốt ngày 11/12/2026; chỗ nào ghi "(E<số>)" là làm theo điểm đó. Điều kiện xong ở mục 10.

Đọc kèm: `docs/01-chuc-nang.md` mục 1, 2.1, 2.3, 3, 4.2 (CN-06), CN-11, CN-14, CN-22 và QT-01, QT-04, QT-06, QT-07; `docs/modules/ticket.md` mục 3.2 (hàm "quá 24 giờ"), 10.2 (tham số `loai` của Tạo phiếu), 10.3 (tham số `phieu` của Chờ duyệt), 18.9; `docs/modules/customer-account.md` mục 5 (bộ lọc trên URL của màn Tài khoản); `docs/modules/admin.md` mục 6 (danh sách nhân viên, badge menu Nhân viên); bản thiết kế `TongQuan` (bản 31/10). Chỗ nào bản thiết kế khác file này thì làm theo file này (danh sách ở mục 11).

## 1. Làm và không làm

Làm:

- Màn 2.2 Tổng quan ở route `/` cho Giao dịch viên, Kiểm soát viên, Admin, thay trang chờ "Màn này đang được xây dựng".
- 6 khối theo role, xếp theo một thứ tự cố định; người giữ cả 2 role thấy đúng thứ tự của CN-06 (mục 3).
- 3 Function trong DB tính số liệu, qua một script Flyway mới (mục 4).
- 3 API chỉ đọc của `dashboard` (mục 5).
- Khối của Admin dùng lại `GET /api/employees` của `employee` (E1).
- Màn Nhân viên nhận `?gan-role=<id>` để mở sẵn Drawer gán role của người đó (E8).

Không làm:

- Thao tác ghi trên Tổng quan. Sửa, hủy, duyệt phiếu, gán role đều làm ở màn của module sở hữu; Tổng quan chỉ có link sang. Vì vậy `dashboard` không có `@Audited` và không ghi Audit log (CN-26 chỉ ghi thao tác ghi dữ liệu).
- Khối "Hoạt động gần đây": đã bỏ ở mọi role (mục 7 của file chức năng, 31/10/2026).
- Biểu đồ, số liệu theo ngày tháng, bộ lọc trên Tổng quan: CN-06 không có.
- Ô "Mở theo lô từ Excel" ở hàng Tạo phiếu nhanh (E4) và phần hiện khách của phiếu lô trong các danh sách: làm cùng module importbatch.
- Bộ lọc "phiếu do tôi tạo" ở màn Tất cả phiếu: CN-14 không có (E5).
- Tự tải lại theo chu kỳ (E11).

## 2. File mới và file sửa

```
backend/src/main/java/io/github/arielne/alp/
├── dashboard/   DashboardController, DashboardService, DashboardMapper + XML, DTO của 3 API
└── auth/        SecurityConfig: luật cho /api/dashboard/**
db/migrations/   1 script: 3 Function của Tổng quan (mục 4)
frontend/src/
├── pages/dashboard/  DashboardPage, 6 khối, dashboardApi.ts
├── pages/employee/   EmployeePage đọc ?gan-role= (E8)
├── lazyPages.ts      DashboardPage
└── router.tsx        route / dùng DashboardPage thay ComingSoonPage
docs/01-chuc-nang.md  CN-06 và mục 7: ghi các điểm đã chốt ở mục 12
```

- `dashboard` chỉ đọc: Mapper chỉ có câu SELECT, JOIN bảng `ticket`, `account`, `customer`, `employee` của module khác để đọc (đọc chéo, được phép theo chiều gọi giữa các module). Không gọi Service của module nào, trừ `auth` (`CurrentEmployeeService`) để lấy người đang đăng nhập.
- Không module nào gọi `dashboard`: không package nào import `io.github.arielne.alp.dashboard`, không Mapper nào khác gọi hàm `app.dashboard_*`; ở React không trang nào import từ `pages/dashboard`.
- Khối Admin lấy dữ liệu bằng API của `employee`, gọi từ React, đúng quy tắc giữa các module: "cần dữ liệu của module khác để hiển thị thì React gọi API của module đó".
- React dùng lại, không viết lại: `formatWaitingTime`, `resubmitLabel` (`pages/ticket/ticketFormat.ts`); `ticketTypeLabel` (`components/ticketType.ts`); `TicketStatusTag`, `AccountStatusTag`, `CodeText`, `LoadErrorAlert` (`components/`); `fetchEmployees`, `EMPLOYEES_QUERY_KEY`, `employeeState` (`pages/employee/`); `formatNumber`, `formatDateTime` (`pages/catalog/format.ts`).
- Comment đầu mỗi class, mỗi file ghi CN-06. Không thêm thư viện. Không sửa ERD: Function không phải bảng hay cột.

## 3. Khối theo role

| Khối | Nội dung | MAKER | CHECKER | ADMIN | Lấy từ |
| --- | --- | --- | --- | --- | --- |
| 1 | Phiếu bị trả lại, cần sửa (chỉ hiện khi có) | Có | | | `GET /api/dashboard/my-tickets` |
| 2 | Phiếu chờ bạn duyệt: thẻ số và danh sách | | Có | | `GET /api/dashboard/pending-review` |
| 3 | Tạo phiếu nhanh | Có | | | Không gọi API |
| 4 | Phiếu của tôi | Có | | | `GET /api/dashboard/my-tickets` |
| 5 | Nhân viên chờ cấp quyền: thẻ số và bảng | | | Có | `GET /api/employees` (E1) |
| 6 | Tài khoản theo trạng thái | Có | Có | | `GET /api/dashboard/account-status` |

- Trên cùng, mọi role: tiêu đề "Tổng quan", dòng "Xin chào, <họ tên> · <thứ>, <dd/MM/yyyy>". Họ tên lấy từ `useCurrentUser()`. Tên thứ lấy từ một mảng 7 chữ ("Chủ Nhật", "Thứ Hai", ..., "Thứ Bảy") theo `dayjs().day()`, không phụ thuộc locale của dayjs. Ngày theo đồng hồ máy người xem: chỉ để chào, không dùng để tính gì.
- Các khối luôn xếp theo thứ tự 1 → 6; khối nào người dùng không có role thì bỏ qua:
  - Giao dịch viên: 1 (khi có phiếu bị trả lại), 3, 4, 6.
  - Kiểm soát viên: 2, 6.
  - Admin: 5.
  - Giữ cả Giao dịch viên và Kiểm soát viên (tài khoản demo `anh.vd`): 1, 2, 3, 4, 6, tức phiếu bị trả lại, phiếu chờ mình duyệt, Tạo phiếu nhanh, Phiếu của tôi như CN-06, hàng tài khoản ở cuối. Phiếu người này tự tạo nằm ở khối 1 và 4, không bao giờ ở khối 2 (QT-01).
  - Admin không giữ thêm 2 role kia (mục 1 của file chức năng), nên khối 5 không đi cùng khối nào khác.
- Mỗi khối tự gọi API của mình và chỉ gọi khi người dùng có role của khối, như badge menu Chờ duyệt (D9 của spec phiếu). Khối 1 và 4 dùng chung một `queryKey` nên TanStack Query chỉ gọi `my-tickets` một lần. Admin không gọi API nào của `dashboard`.
- Người chưa có role không tới được màn này: AppShell hiện trang chờ cấp quyền (CN-05).

## 4. Database: Function cho số liệu

Một script Flyway mới, số V lấy số kế tiếp lúc làm (hiện là V17), tên `V<số>__ham_tong_quan.sql`. Script chỉ tạo 3 Function, không thêm bảng, cột hay index. Script chạy lên Supabase dùng chung khi backend khởi động: hỏi người dùng trước khi chạy backend lần đầu sau Pull Request này. Test chậm chạy trên Postgres của Testcontainers.

Chung cho 3 hàm:

- `LANGUAGE sql STABLE`: chỉ đọc bảng và `now()`, kết quả đổi theo dữ liệu nên không khai báo `IMMUTABLE` (như V13). Thân hàm là 1 câu SELECT viết trong `AS $$ ... $$`.
- `RETURNS TABLE (...)`: hàm trả về bảng; Mapper gọi bằng `SELECT ... FROM app.<tên hàm>(...)`, MyBatis đổi dòng sang DTO như câu SELECT thường.
- Tên bắt đầu bằng `dashboard_`, chỉ `DashboardMapper` gọi.
- "Quá 24 giờ" chỉ tính bằng `app.ticket_is_overdue` (V13). Script này, Java và React của Tổng quan không có con số 24 nào (spec phiếu mục 3.2).
- Tham số là id chi nhánh và id nhân viên lấy từ hồ sơ trong session (QT-04), không có giá trị nào lấy từ request.
- Không thêm index: câu đếm phiếu chờ duyệt dùng được index có sẵn `idx_ticket_pending_branch` (V15); bảng `ticket`, `account` chỉ vài nghìn dòng nên các câu còn lại quét bảng vẫn nhanh.

### 4.1 `app.dashboard_review_counts(p_branch_id bigint, p_reviewer_id bigint)`

Trả `(pending_count bigint, overdue_count bigint)`: số phiếu đang chờ kiểm soát viên này duyệt và số phiếu trong đó đã chờ quá 24 giờ.

```sql
SELECT count(*),
       count(*) FILTER (WHERE app.ticket_is_overdue(t.last_submitted_at))
FROM app.ticket t
WHERE t.status = 'PENDING_APPROVAL'
  AND t.branch_id = p_branch_id
  AND t.created_by <> p_reviewer_id
```

- Cùng điều kiện với màn Chờ duyệt và badge menu (`TicketMapper.countPendingReview`): phiếu Chờ duyệt của chi nhánh người xem, trừ phiếu người xem tự tạo (QT-01, QT-04). Test 6 ở mục 8 so 2 kết quả trên cùng dữ liệu để chúng không lệch nhau (E10).
- `count` không có `GROUP BY` nên luôn trả đúng 1 dòng; không có phiếu nào thì là 0 và 0.

### 4.2 `app.dashboard_my_ticket_counts(p_creator_id bigint)`

Trả `(rejected_count bigint, waiting_count bigint)`: số phiếu Bị từ chối và số phiếu Chờ duyệt do người xem tạo.

```sql
SELECT count(*) FILTER (WHERE t.status = 'REJECTED'),
       count(*) FILTER (WHERE t.status = 'PENDING_APPROVAL')
FROM app.ticket t
WHERE t.created_by = p_creator_id
```

- Số ở tiêu đề khối 1 ("<n> phiếu") và ở dòng "Đang chờ duyệt (<n>)" của khối 4.

### 4.3 `app.dashboard_account_status_counts()`

Trả `(status text, account_count bigint)`: số tài khoản theo 5 trạng thái.

```sql
SELECT s.status, count(a.id)
FROM (VALUES (1, 'PENDING_OPEN'), (2, 'ACTIVE'), (3, 'BLOCKED'), (4, 'DORMANT'), (5, 'CLOSED'))
     AS s (position, status)
LEFT JOIN app.account a ON a.status = s.status
GROUP BY s.position, s.status
ORDER BY s.position
```

- Luôn 5 dòng theo thứ tự mục 2.1 của file chức năng; trạng thái không có tài khoản nào ra 0. `LEFT JOIN` từ danh sách 5 mã giữ lại cả mã không khớp tài khoản nào, và `count(a.id)` không đếm giá trị rỗng. Viết `SELECT status, count(*) FROM app.account GROUP BY status` thì trạng thái có 0 tài khoản biến mất khỏi kết quả.
- Đếm tài khoản của mọi chi nhánh (E2).
- 5 mã ghi trong hàm giống CHECK của cột `account.status` (V3). Có trạng thái mới thì sửa cả hai bằng script mới.

## 5. API

Mọi đường dẫn `/api/dashboard/**` thuộc `dashboard`, chỉ có GET, không nhận tham số; `ADMIN` luôn nhận 403 (mục 7). Mỗi khối một API (E9).

| Method | Đường dẫn | Role | Khối | Trả về |
| --- | --- | --- | --- | --- |
| GET | `/api/dashboard/pending-review` | CHECKER | 2 | `{ pendingCount, overdueCount, overdueTickets, otherTickets }` |
| GET | `/api/dashboard/my-tickets` | MAKER | 1, 4 | `{ rejectedCount, rejectedTickets, waitingCount, waitingTickets, recentDoneTickets }` |
| GET | `/api/dashboard/account-status` | MAKER, CHECKER | 6 | `{ total, counts: [{ status, count }] }`, `counts` luôn đủ 5 phần tử |

Ví dụ `pending-review`:

```json
{
  "pendingCount": 7,
  "overdueCount": 2,
  "overdueTickets": [
    {
      "id": 407, "code": "PYC-2026-0407", "type": "MO_TAI_KHOAN", "fromStatus": null, "newCustomer": true,
      "accountNumber": "1030000012", "customerName": "Hà Gia Huy", "createdByName": "Nguyễn Thị Lan",
      "lastSubmittedAt": "2026-11-16T07:10:00Z", "waitingMinutes": 4080
    }
  ],
  "otherTickets": []
}
```

Các danh sách, mỗi danh sách tối đa 5 dòng (E6); sắp xếp nào cũng thêm `id` sau cột thời gian để thứ tự cố định:

| Danh sách | Phiếu nào, thứ tự | Trường của mỗi dòng |
| --- | --- | --- |
| `overdueTickets` | Như mục 4.1 và đã quá 24 giờ (`app.ticket_is_overdue`); gửi sớm nhất ở trên (`last_submitted_at`) | `id`, `code`, `type`, `fromStatus`, `newCustomer`, `accountNumber`, `customerName`, `createdByName`, `lastSubmittedAt`, `waitingMinutes` |
| `otherTickets` | Như mục 4.1 và chưa quá 24 giờ; gửi sớm nhất ở trên | Như dòng trên |
| `rejectedTickets` | Bị từ chối, do người xem tạo; bị từ chối sớm nhất ở trên (`reviewed_at`) | `id`, `code`, `type`, `fromStatus`, `newCustomer`, `accountNumber`, `customerName`, `lastSubmittedAt`, `rejectReason`, `reviewedByName`, `reviewedAt` |
| `waitingTickets` | Chờ duyệt, do người xem tạo; gửi sớm nhất ở trên | `id`, `code`, `type`, `fromStatus`, `newCustomer`, `accountNumber`, `customerName`, `submitCount`, `waitingMinutes`, `overdue` |
| `recentDoneTickets` | Đã duyệt hoặc Hoàn tất, do người xem tạo; duyệt gần nhất ở trên (`reviewed_at DESC NULLS LAST`: khi sắp giảm dần, Postgres mặc định đặt giá trị rỗng lên đầu) (E5) | `id`, `code`, `type`, `fromStatus`, `newCustomer`, `accountNumber`, `customerName`, `status`, `reviewedAt` |

- Số đếm lấy từ Function ở mục 4. Danh sách là câu SELECT trong `DashboardMapper.xml`: `ticket` LEFT JOIN `account`, `customer` (phiếu lô không gắn tài khoản), JOIN `employee` để lấy tên người tạo, người duyệt; số phút và cờ quá 24 giờ gọi `app.ticket_waiting_minutes`, `app.ticket_is_overdue` (V13). Danh sách không đi qua Function vì không phải số liệu (E10).
- Mỗi API đặt các câu của mình trong 1 transaction chỉ đọc (`@Transactional(readOnly = true)`). Trong một transaction, `now()` của Postgres luôn là lúc transaction bắt đầu, nên câu đếm và 2 câu danh sách của `pending-review` dùng cùng một mốc giờ: không có phiếu vừa qua mốc 24 giờ mà được đếm là chưa quá nhưng lại nằm trong danh sách quá 24 giờ.
- Người xem chưa có chi nhánh (bình thường không xảy ra, vì Admin chỉ gán role khi đã có chi nhánh): `pending-review` trả 0 và danh sách rỗng, không gọi database, như `GET /api/tickets/pending-review/summary`.
- `total` của `account-status` là tổng 5 số, do Service cộng.
- DTO không có trường CCCD, điện thoại, email của khách (QT-06). Họ tên khách và tên nhân viên không che (spec khách hàng tài khoản mục 3).
- Lỗi theo dạng chung của spec admin mục 3: 401 khi chưa đăng nhập, 403 khi sai role. Không có 400, 404, 409 vì API không nhận tham số và không tìm theo id.
- `SecurityConfig` thêm 3 luật, đặt trước luật chung `/api/**`: `/api/dashboard/pending-review` chỉ `CHECKER`; `/api/dashboard/my-tickets` chỉ `MAKER`; còn lại của `/api/dashboard/**` cho `MAKER`, `CHECKER`.

## 6. Màn hình

### 6.1 Route và link

- Route `/` là route index của AppShell, role `MAKER`, `CHECKER`, `ADMIN`, đã có trong `PAGES`; `router.tsx` thay `ComingSoonPage` bằng `DashboardPage` (`React.lazy` trong `lazyPages.ts`). Nút "Về Tổng quan" của trang 403 dẫn về đây.
- Link từ Tổng quan đều là link của React Router, mở được trong tab mới. Tham số trên URL chỉ là id hoặc mã, không có thông tin cá nhân.

| Bấm vào | Đi tới |
| --- | --- |
| "Duyệt từ phiếu cũ nhất", "Xem tất cả phiếu chờ duyệt" | `/phieu/cho-duyet`: màn này tự chọn phiếu đầu danh sách, tức phiếu gửi sớm nhất (spec phiếu mục 10.3) |
| "Mở để duyệt" | `/phieu/cho-duyet?phieu=<id>` |
| Mã phiếu ở khối 1, 4 | `/phieu/<id>` |
| "Sửa và gửi lại" | `/phieu/<id>/sua` |
| Ô Tạo phiếu nhanh | `/phieu/tao-moi?loai=<mã loại phiếu>`: bỏ bước 1 (spec phiếu mục 10.2) |
| Ô trạng thái tài khoản | `/tai-khoan?trang-thai=<mã trạng thái>` (spec khách hàng tài khoản mục 5) |
| "Quản lý nhân viên" | `/nhan-vien` |
| "Gán role" ở bảng nhân viên | `/nhan-vien?gan-role=<id>` (E8) |

### 6.2 Cách hiện một phiếu

Dùng chung cho mọi danh sách phiếu ở khối 1, 2, 4:

- Mã phiếu viết bằng font mono (`CodeText`).
- Tên loại phiếu: `ticketTypeLabel(type, fromStatus)`, nên phiếu Gỡ phong tỏa của tài khoản Ngủ đông hiện "Kích hoạt lại".
- Đối tượng: "<họ tên khách> · <số tài khoản>"; phiếu mở cho khách mới (`newCustomer`) ghi "Khách hàng mới" thay số tài khoản, như màn Chờ duyệt. Phiếu lô (chỉ có khi làm importbatch) không có họ tên, số tài khoản: dòng chỉ có tên loại phiếu, phần khách trong lô do spec importbatch nối, như cột trái màn Chờ duyệt (spec phiếu mục 10.3).
- Thời gian chờ: `formatWaitingTime(waitingMinutes)` ("Vừa gửi", "20 phút", "2 ngày 20 giờ") trong Tag có biểu tượng đồng hồ; phiếu quá 24 giờ tô màu cảnh báo theo cờ của backend, React không tự so.
- Ngày giờ: `formatDateTime` ("16/11/2026 14:10", theo giờ của máy người xem).

### 6.3 Khối 1: Phiếu bị trả lại, cần sửa (Giao dịch viên)

- Chỉ hiện khi `rejectedCount` lớn hơn 0 (CN-06). Card viền đỏ, tiêu đề màu đỏ "Phiếu bị trả lại, cần sửa", bên phải "<rejectedCount> phiếu".
- Mỗi phiếu một mục, xếp dọc, bị từ chối sớm nhất ở trên:
  - Dòng đầu: mã phiếu (link) · loại phiếu · họ tên khách, rồi trong ngoặc "khách hàng mới" hoặc "TK <số>", tiếp theo ", gửi <ngày giờ lần gửi gần nhất>".
  - Hộp nền đỏ nhạt: lý do từ chối trong ngoặc kép; dòng phụ "<người từ chối> từ chối lúc <ngày giờ>".
  - Nút primary "Sửa và gửi lại". Không có nút Hủy phiếu (E3): muốn hủy thì bấm mã phiếu, trang chi tiết có nút Hủy phiếu. Phiếu lô thì nút là "Mở phiếu", sang `/phieu/<id>`: phiếu lô chỉ được bỏ dòng, không sửa ở màn Tạo phiếu (CN-12), phần này làm cùng importbatch.
- Nhiều hơn 5 phiếu: dưới mục cuối ghi "Còn <n> phiếu bị trả lại khác, sẽ hiện ở đây khi bạn xử lý xong các phiếu trên." (E6)

### 6.4 Khối 2: Phiếu chờ bạn duyệt (Kiểm soát viên)

Thẻ số (Card, `Typography.Title` level 4):

- "<pendingCount> phiếu đang chờ bạn duyệt"; dòng phụ "<overdueCount> phiếu đã chờ quá 24 giờ, nên duyệt trước.", hoặc "Chưa có phiếu nào chờ quá 24 giờ." khi `overdueCount` là 0.
- Nút primary "Duyệt từ phiếu cũ nhất".
- Không có phiếu nào: thẻ ghi "Không có phiếu nào chờ bạn duyệt", không có nút, không có thẻ danh sách bên dưới (E7).

Thẻ danh sách, link "Xem tất cả phiếu chờ duyệt" ở góc phải:

- Phần quá 24 giờ, chỉ hiện khi có. Tiêu đề thẻ "Chờ quá 24 giờ" kèm số trong Tag cảnh báo. Mỗi dòng: mã phiếu · loại phiếu; dòng phụ "<đối tượng> · gửi bởi <người tạo> lúc <ngày giờ lần gửi gần nhất>"; thời gian chờ tô cảnh báo; nút nhỏ primary "Mở để duyệt".
- Phần còn lại, chỉ hiện khi có. Tiêu đề phần "Còn <pendingCount − overdueCount> phiếu khác"; dòng gọn: mã phiếu, loại phiếu · họ tên khách, thời gian chờ màu thường. Không có phiếu quá 24 giờ thì tiêu đề thẻ là "Phiếu chờ bạn duyệt" và phần này không có tiêu đề riêng.
- Mỗi phần tối đa 5 dòng, gửi sớm nhất ở trên (E6); còn nữa thì cuối phần ghi "và <n> phiếu nữa ở màn Chờ duyệt" (link `/phieu/cho-duyet`).
- Dòng cuối thẻ: "Chỉ phiếu thuộc chi nhánh của bạn, không gồm phiếu do chính bạn tạo."

### 6.5 Khối 3: Tạo phiếu nhanh (Giao dịch viên)

- Tiêu đề "Tạo phiếu nhanh", dòng phụ "Bấm là vào thẳng bước điền thông tin".
- 4 ô là Card hoverable (Row gutter 16; Col `xs` 24, `sm` 12, `lg` 6), mỗi ô một loại phiếu lẻ (E4); biểu tượng lấy từ `@ant-design/icons`:

| Ô | Biểu tượng | Dòng phụ | `loai` |
| --- | --- | --- | --- |
| Mở tài khoản | `PlusOutlined` | Khách mới hoặc khách đã có hồ sơ | `MO_TAI_KHOAN` |
| Phong tỏa | `LockOutlined` | 1 tài khoản Hoạt động | `PHONG_TOA` |
| Gỡ phong tỏa, Kích hoạt lại | `UnlockOutlined` | Tài khoản Phong tỏa hoặc Ngủ đông | `GO_PHONG_TOA` |
| Đóng tài khoản | `CloseCircleOutlined` | Hoạt động, Phong tỏa hoặc Ngủ đông | `DONG_TAI_KHOAN` |

### 6.6 Khối 4: Phiếu của tôi (Giao dịch viên)

- Card "Phiếu của tôi", không có link "Xem tất cả" của bản thiết kế (E5).
- Phần "Đang chờ duyệt (<waitingCount>)": dòng gọn có mã phiếu (link), loại phiếu · họ tên khách, nhãn "Gửi lại lần N" khi đã gửi lại (`resubmitLabel`, D1 của spec phiếu), thời gian chờ (tô cảnh báo khi `overdue`). Gửi sớm nhất ở trên. Còn nữa thì ghi "Còn <n> phiếu đang chờ duyệt khác". Không có phiếu nào: "Không có phiếu nào đang chờ duyệt."
- Phần "Xong gần đây": dòng gọn có mã phiếu (link), loại phiếu · họ tên khách, `TicketStatusTag`; phiếu Đã duyệt có thêm chữ nhỏ "đang gửi mail". 5 phiếu duyệt gần nhất (E5). Không có phiếu nào: "Chưa có phiếu nào được duyệt."
- Phiếu Bị từ chối không lặp ở khối này (đã ở khối 1); phiếu Đã hủy không hiện (E5).

### 6.7 Khối 5: Nhân viên chờ cấp quyền (Admin)

- Dữ liệu: `useQuery` với `EMPLOYEES_QUERY_KEY` và `fetchEmployees`, cùng khóa cache với badge menu Nhân viên ở Layout, nên mở Tổng quan không gọi thêm API. Người Chờ cấp quyền là người `employeeState` trả `PENDING` (chưa có role, không bị khóa), cùng cách đếm của badge (E1).
- Thẻ số: "<n> nhân viên chờ cấp quyền"; dòng phụ "Gán chi nhánh và role để họ bắt đầu làm việc."; nút primary "Quản lý nhân viên". Không có ai: thẻ ghi "Không có nhân viên nào chờ cấp quyền", vẫn có nút, không có bảng (E7).
- Bảng (Table size middle, không phân trang), link "Quản lý nhân viên" ở góc phải: Họ tên, Email, Trạng thái (Badge `warning` "Chờ cấp quyền"), Đăng ký lúc (`createdAt`), nút link "Gán role". Đăng ký mới nhất ở trên, tối đa 5 dòng (E6); còn nữa thì dưới bảng ghi "Còn <n> người, xem ở màn Nhân viên."
- Màn Nhân viên (E8): đọc `?gan-role=<id>` một lần khi danh sách tải xong. Người đó có trong danh sách và đang Chờ cấp quyền thì mở Drawer gán role của người đó; không thì bỏ qua, giống `?phieu=` của màn Chờ duyệt. Đóng Drawer thì xóa tham số khỏi URL, để tải lại trang không mở lại Drawer.

### 6.8 Khối 6: Tài khoản theo trạng thái (Giao dịch viên, Kiểm soát viên)

- Tiêu đề "Tài khoản theo trạng thái", dòng phụ "Tổng <total> tài khoản · bấm để mở danh sách đã lọc".
- 5 ô (Space wrap) theo thứ tự backend trả, mỗi ô là `AccountStatusTag` và số (`formatNumber`: 2.346). Ô có số 0 vẫn hiện.

### 6.9 Đang tải, lỗi, tải lại

- Mỗi khối có trạng thái riêng: đang tải thì hiện Skeleton trong khung của khối; API lỗi thì khối đó hiện `LoadErrorAlert` (Thử lại gọi lại đúng API của khối), các khối khác vẫn hiện bình thường. Khi lỗi không hiện số 0 hay câu "Không có phiếu nào...", để người dùng không tưởng là hết việc trong khi backend đang lỗi.
- Tải lại: theo mặc định của TanStack Query, dữ liệu được gọi lại mỗi lần mở lại màn và khi quay lại tab trình duyệt. Không tự gọi theo chu kỳ (E11); thời gian chờ là số phút lúc tải.
- Màn hẹp: các ô, các dòng tự xuống hàng (Row, Col, `Flex wrap`), như bản thiết kế.

## 7. Phân quyền và bảo vệ dữ liệu

- QT-07: mỗi API có luật role ở `SecurityConfig` (mục 5); React chỉ hiện khối và gọi API theo role, đó là lớp thứ hai. Route `/` mở cho cả 3 role vì role nào cũng có khối của mình.
- QT-01: số và danh sách phiếu chờ duyệt không gồm phiếu do người xem tạo, kể cả người giữ cả 2 role; phiếu đó chỉ nằm ở khối 1, 4.
- QT-04: chi nhánh và người xem lấy từ hồ sơ trong session; API không nhận tham số nên gửi thêm `?branchId=` cũng không đổi được gì.
- QT-06: DTO không có CCCD, điện thoại, email của khách.
- Admin không được xem khách hàng, tài khoản, phiếu (mục 1 của file chức năng): cả 3 API của `dashboard` trả 403 cho `ADMIN`, kể cả số tài khoản theo trạng thái.

## 8. Thứ tự làm và test

Thứ tự trong Pull Request: script Function và test chậm của nó; Mapper, Service, Controller, `SecurityConfig` và test; giao diện và test; tham số `?gan-role=` của màn Nhân viên; ghi các điểm đã chốt vào `docs/01-chuc-nang.md`. Mỗi `QT-xx` liên quan có ít nhất 1 test, ghi mã QT ở tên hoặc comment của test.

Backend, test nhanh (`*Test`):

1. `DashboardControllerTest`: 3 API, chưa đăng nhập → 401 (QT-07).
2. `ADMIN` gọi cả 3 → 403; `MAKER` gọi `pending-review` → 403; `CHECKER` gọi `my-tickets` → 403; `MAKER`, `CHECKER` gọi `account-status` → 200; người giữ cả 2 role gọi được cả 3 (QT-07).
3. JSON của 3 API không có trường CCCD, điện thoại, email (QT-06).
4. `DashboardService`: người xem chưa có chi nhánh → `pending-review` trả 0 và danh sách rỗng, không gọi Mapper; `total` bằng tổng 5 số.

Backend, test chậm (`*IT`, Testcontainers Postgres; dữ liệu tự thêm bằng `JdbcTemplate`):

5. `app.dashboard_review_counts` không đếm phiếu của chi nhánh khác (QT-04), phiếu do người xem tạo (QT-01), phiếu không ở Chờ duyệt; phiếu gửi cách đây 24 giờ 1 phút là quá, 23 giờ 59 phút là chưa; không có phiếu nào → 1 dòng 0, 0.
6. Số của `GET /api/dashboard/pending-review` bằng số của `GET /api/tickets/pending-review/summary` trên cùng dữ liệu (E10).
7. Danh sách của `pending-review`: mỗi danh sách tối đa 5 dòng, gửi sớm nhất ở trên; phiếu gửi lại xếp theo lần gửi gần nhất; ít hơn 5 phiếu mỗi loại thì số dòng của 2 danh sách bằng số đếm; phiếu không gắn tài khoản (phiếu lô) vẫn có trong danh sách, số tài khoản và họ tên rỗng.
8. `my-tickets`: chỉ có phiếu do người xem tạo; phiếu Bị từ chối có lý do, tên người từ chối, xếp theo lúc từ chối; phiếu Chờ duyệt có số phút và cờ quá 24 giờ; "Xong gần đây" chỉ có Đã duyệt và Hoàn tất, duyệt gần nhất ở trên, tối đa 5, không có Đã hủy.
9. `app.dashboard_account_status_counts`: luôn 5 dòng đúng thứ tự; trạng thái không có tài khoản ra 0; đếm cả tài khoản của chi nhánh khác (E2).
10. Người giữ cả 2 role tạo 1 phiếu: phiếu đó có trong `my-tickets`, không có trong `pending-review` (QT-01).

Frontend (Vitest + React Testing Library):

11. Khối theo role: `MAKER` thấy khối 3, 4, 6 và thấy khối 1 khi có phiếu Bị từ chối; `CHECKER` thấy 2, 6; `ADMIN` chỉ thấy 5 và không gọi `/api/dashboard/` lần nào; người giữ cả 2 role thấy 1, 2, 3, 4, 6 đúng thứ tự (CN-06).
12. Khối 1 ẩn khi `rejectedCount` là 0; nhiều phiếu giữ đúng thứ tự backend trả; "Sửa và gửi lại" dẫn tới `/phieu/<id>/sua`.
13. Khối 2: "Duyệt từ phiếu cũ nhất" dẫn tới `/phieu/cho-duyet`, "Mở để duyệt" tới `/phieu/cho-duyet?phieu=<id>`; `pendingCount` là 0 thì có câu "Không có phiếu nào chờ bạn duyệt" và không có nút; màu cảnh báo theo cờ của backend.
14. Khối 3: 4 ô dẫn tới `/phieu/tao-moi?loai=<mã>` đúng mã.
15. Khối 6: bấm Ngủ đông dẫn tới `/tai-khoan?trang-thai=DORMANT`; số có dấu chấm ngăn hàng nghìn.
16. Một API lỗi: khối đó hiện `LoadErrorAlert`, các khối khác vẫn hiện.
17. Khối 5 và màn Nhân viên: số bằng số người `PENDING`; mở `/nhan-vien?gan-role=<id>` của người Chờ cấp quyền thì Drawer gán role mở sẵn; id không có trong danh sách thì không mở gì (E8).
18. Dòng chào: hàm đổi ngày sang chữ, với ngày cố định 19/10/2026 trả "Thứ Hai, 19/10/2026".

## 9. Nhánh và Pull Request

- 1 Pull Request, nhánh `feature/dashboard` từ `develop`: mục 4 đến mục 7 và test của mục 8.
- Dữ liệu để thử trên máy: phiếu mẫu của profile `demo` (spec phiếu mục 14, PR 5), hoặc tạo tay vài phiếu rồi từ chối 1 phiếu.
- Các điểm đã chốt ở mục 12 được ghi vào file chức năng: E1, E2, E5, E6, E8 vào CN-06 (E8 ghi thêm ở CN-22), thêm 1 dòng ở mục 7.

## 10. Xong khi

- Khoa (Kiểm soát viên, Tân Phú) mở Tổng quan: số phiếu chờ bằng badge menu Chờ duyệt; phiếu quá 24 giờ tách riêng, tô cảnh báo; "Mở để duyệt" mở đúng phiếu ở màn Chờ duyệt; "Duyệt từ phiếu cũ nhất" mở phiếu gửi sớm nhất. Duyệt xong quay về Tổng quan thì số giảm.
- Lan (Giao dịch viên, Tân Phú) có 1 phiếu bị từ chối: thẻ hiện lý do, người và lúc từ chối; "Sửa và gửi lại" mở màn sửa; gửi lại xong về Tổng quan thì thẻ mất, phiếu nằm ở "Đang chờ duyệt" với nhãn "Gửi lại lần 1". Bấm ô "Phong tỏa" thì vào thẳng bước 2 của Tạo phiếu.
- Anh (cả 2 role, Quận 1) thấy các khối theo thứ tự CN-06; phiếu Anh tự tạo nằm ở Phiếu của tôi, không nằm trong danh sách chờ duyệt.
- Phúc (Admin) chỉ thấy khối nhân viên chờ cấp quyền, số bằng badge menu Nhân viên; "Gán role" mở thẳng Drawer của người đó; tab Network của DevTools không có request tới `/api/dashboard/`, gọi thẳng các API đó nhận 403.
- Bấm "Ngủ đông" ở hàng trạng thái: màn Tài khoản lọc Ngủ đông, tổng số dòng bằng số trên ô.
- `mvnw verify` và `npm test` xanh trên máy và trên GitHub Actions.

## 11. Chỗ bản thiết kế khác file này

Làm theo file này:

1. Ghi chú thiết kế "thời gian chờ tính ở frontend từ lúc gửi": backend tính sẵn từ lần gửi gần nhất bằng `app.ticket_waiting_minutes` (CN-14, spec phiếu mục 3.2).
2. Thẻ "Phiếu bị trả lại" có nút "Hủy phiếu"; CN-06 chỉ có "Sửa và gửi lại" (E3).
3. Hàng Tạo phiếu nhanh có ô thứ 5 "Mở theo lô từ Excel"; CN-06 ghi mỗi ô vào thẳng bước 2 của Tạo phiếu (E4).
4. Ghi chú "gửi lại lần 2" ở Phiếu của tôi dùng tổng số lần gửi; file này dùng nhãn "Gửi lại lần N" với N là số lần gửi lại (D1 của spec phiếu).
5. Link "Xem tất cả" của khối Phiếu của tôi: bỏ (E5).
6. Bản thiết kế hiện mọi phiếu trong danh sách; file này tối đa 5 dòng mỗi danh sách (E6).
7. Bản thiết kế chỉ vẽ lúc có dữ liệu và 3 role riêng lẻ: trạng thái rỗng, đang tải, lỗi theo mục 6 (E7); người giữ 2 role theo thứ tự CN-06 (mục 3).
8. Ghi chú "StatusTag map=REQUEST_STATUS" và tên "Mở TK theo lô": dùng `TicketStatusTag` và tên loại phiếu đã có ở `components/ticketType.ts` ("Mở tài khoản theo lô").

## 12. Đã chốt (11/12/2026)

Người dùng chốt cả 11 điểm theo đề xuất. E1–E8 là nghiệp vụ và giao diện, E9–E11 là kỹ thuật; mỗi điểm giữ lại lý do và cách khác đã cân nhắc.

Nghiệp vụ và giao diện:

1. E1: số nhân viên chờ cấp quyền không tính bằng Function.
   - Đề xuất: khối Admin dùng lại `GET /api/employees` (cùng khóa cache với badge menu Nhân viên), đếm người chưa có role và không bị khóa. CN-06 ghi thêm: số liệu tính bằng Function trong DB, trừ số nhân viên chờ cấp quyền.
   - Lý do: "Chờ cấp quyền" là chưa có role, mà role chỉ nằm ở KeyCloak; database không biết ai chưa có role nên không Function nào đếm được. Spec admin mục 6 đã chốt không thêm API đếm riêng, vì API nào cũng phải hỏi KeyCloak 3 lần như danh sách. Cách này cho số luôn bằng badge menu và không tốn thêm request.
2. E2: hàng Tài khoản theo trạng thái đếm tài khoản của mọi chi nhánh.
   - Đề xuất: đếm mọi chi nhánh; ô chỉ lọc theo trạng thái như CN-06.
   - Lý do: ô mở màn Tài khoản đã lọc theo trạng thái, màn đó hiện tài khoản của mọi chi nhánh (CN-09), nên số trên ô bằng số dòng mở ra.
   - Cách khác: chỉ đếm chi nhánh của người xem, link thêm `&chi-nhanh=<id>`. Gần với việc hằng ngày của chi nhánh hơn, nhưng phải sửa câu "lọc theo trạng thái đó" của CN-06.
3. E3: thẻ Phiếu bị trả lại không có nút Hủy phiếu.
   - Đề xuất: theo CN-06, chỉ có "Sửa và gửi lại"; muốn hủy thì bấm mã phiếu sang trang chi tiết.
   - Lý do: hộp hủy ở trang chi tiết bắt nhập lý do và nói rõ hậu quả theo loại phiếu (tài khoản Chờ mở sang Đã đóng, hồ sơ khách mới vẫn được giữ, D6 của spec phiếu). Làm lại hộp đó ở Tổng quan là thêm một chỗ phải giữ khớp, và Tổng quan sẽ có thao tác ghi.
   - Cách khác: nút "Hủy phiếu" chỉ là link sang trang chi tiết phiếu.
4. E4: hàng Tạo phiếu nhanh có 4 ô.
   - Đề xuất: 4 loại phiếu lẻ, đúng CN-06 và bước 1 của CN-11; chưa làm ô "Mở theo lô từ Excel" của bản thiết kế.
   - Lý do: CN-06 ghi mỗi ô vào thẳng bước 2 của Tạo phiếu, mà phiếu lô không đi qua màn này. Màn Import chưa có, nên lúc này ô đó chỉ mở trang "Màn này đang được xây dựng". Pull Request làm màn Import thêm ô này và sửa CN-06 cùng lúc.
   - Cách khác: làm luôn ô thứ 5, mở `/bao-cao/import` của app React.
5. E5: nội dung khối Phiếu của tôi.
   - Đề xuất: "Đang chờ duyệt" gửi sớm nhất ở trên, tô cảnh báo khi quá 24 giờ, có nhãn "Gửi lại lần N". "Xong gần đây" là 5 phiếu Đã duyệt hoặc Hoàn tất được duyệt gần nhất, không gồm Đã hủy. Bỏ link "Xem tất cả".
   - Lý do: phiếu chờ lâu nhất là phiếu cần hỏi kiểm soát viên, cùng thứ tự và cùng mốc giờ với màn Chờ duyệt. "Xong" là đã có kết quả từ kiểm soát viên; phiếu Đã hủy do chính người tạo hủy nên họ đã biết. Màn Tất cả phiếu không lọc được theo người tạo, nên link "Xem tất cả" sẽ mở phiếu của mọi người.
   - Cách khác: giữ link và thêm bộ lọc người tạo vào màn Tất cả phiếu (phải sửa CN-14, làm ở module phiếu).
6. E6: mỗi danh sách tối đa 5 dòng.
   - Đề xuất: 5 dòng cho mỗi danh sách (phiếu quá 24 giờ, phiếu chờ còn lại, phiếu bị trả lại, phiếu chờ duyệt của tôi, phiếu xong gần đây, nhân viên chờ cấp quyền); số ở tiêu đề luôn là tổng; còn nữa thì có dòng "Còn <n> ..." như mục 6.
   - Lý do: Tổng quan là màn tóm tắt, danh sách đủ đã có ở màn Chờ duyệt và màn Nhân viên. Bản thiết kế có 7 phiếu thì vừa, nhưng chi nhánh có vài chục phiếu chờ thì Tổng quan sẽ dài hơn cả màn Chờ duyệt.
7. E7: trạng thái rỗng, bản thiết kế chưa vẽ.
   - Đề xuất: như mục 6. Không có phiếu chờ duyệt: thẻ số ghi "Không có phiếu nào chờ bạn duyệt", không có nút, không có thẻ danh sách. Có phiếu chờ nhưng không phiếu nào quá 24 giờ: "Chưa có phiếu nào chờ quá 24 giờ." Không có nhân viên chờ: thẻ ghi "Không có nhân viên nào chờ cấp quyền", giữ nút, không có bảng. 2 phần của Phiếu của tôi có câu riêng. Ô trạng thái tài khoản có số 0 vẫn hiện.
   - Lý do: câu nói rõ là hết việc thay cho thẻ trống; hàng trạng thái luôn đủ 5 ô nên vị trí các ô không nhảy.
8. E8: nút "Gán role" ở từng dòng mở thẳng Drawer của người đó.
   - Đề xuất: link `/nhan-vien?gan-role=<id>`; màn Nhân viên đọc tham số một lần và mở Drawer gán role khi người đó đang Chờ cấp quyền.
   - Lý do: giống nút "Mở để duyệt" mở đúng phiếu ở màn Chờ duyệt (`?phieu=<id>`), Admin không phải tìm lại người đó trong danh sách. id nhân viên không phải thông tin cá nhân.
   - Cách khác: nút chỉ mở màn Nhân viên (người Chờ cấp quyền vẫn ở đầu danh sách), không sửa màn Nhân viên.

Kỹ thuật:

9. E9: 3 API theo khối.
   - Đề xuất: 3 API ở mục 5, mỗi API một luật role trong `SecurityConfig`.
   - Lý do: quyền của từng khối là một luật đường dẫn (QT-07), có test 401, 403 riêng cho từng API; React chỉ gọi API của role mình có; một API lỗi chỉ làm hỏng một khối.
   - Cách khác: 1 API `GET /api/dashboard` trả mọi khối, Service tự xét role và để trống khối của role khác. Ít request hơn (người giữ 2 role gọi 1 thay vì 3), nhưng phân quyền nằm trong Service và không có 403 cho từng khối để test.
10. E10: Function chỉ tính số, danh sách đọc bằng câu SELECT trong Mapper.
    - Đề xuất: như mục 4, 5; test 6 ở mục 8 so số chờ duyệt của Tổng quan với badge menu.
    - Lý do: CN-06 ghi "số liệu" tính bằng Function; danh sách đọc bằng câu SELECT như các màn khác, MyBatis đổi dòng sang DTO thẳng. Điều kiện "phiếu chờ tôi duyệt" nằm ở Function mới và ở câu đếm badge của module phiếu; test giữ 2 chỗ khớp nhau.
    - Cách khác: một Function dùng chung cho cả badge menu và Tổng quan, không lặp điều kiện, nhưng phải sửa câu SQL đang chạy của module phiếu.
11. E11: không tự tải lại theo chu kỳ.
    - Đề xuất: dùng mặc định của TanStack Query: gọi lại khi mở lại màn và khi quay lại tab.
    - Lý do: thời gian chờ tính theo phút, không cần đúng từng giây; tự gọi định kỳ thì mỗi màn đang mở sẽ hỏi database liên tục. Badge menu Chờ duyệt cũng chỉ gọi lại khi đổi trang.
    - Cách khác: gọi lại mỗi 60 giây (`refetchInterval`).