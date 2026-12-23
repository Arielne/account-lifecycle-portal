# Module import theo lô

Spec cho module `importbatch` (CN-18) và phần mail của phiếu lô (CN-24): màn 3.11 Import Excel, kiểm tra file chạy nền, phiếu Mở tài khoản theo lô (`MO_TK_THEO_LO`) đi qua quy trình Camunda đã có, tạo cả lô khi duyệt, bỏ dòng rồi gửi lại, mail theo lô. Người dùng chốt ngày 12/12/2026: nghiệp vụ, giao diện ở mục 17; kỹ thuật ở mục 18. Điều kiện xong ở mục 16.

Đọc kèm: `docs/01-chuc-nang.md` mục 2.2 (loại phiếu), 4.5 (CN-18), 4.7 (CN-24), 5 (QT-04, QT-05, QT-06, QT-10, QT-13); `docs/modules/ticket.md` mục 4 (quy trình), 8 (duyệt), 9 (mail), 10.3, 10.4, 10.6 (chỗ đã chừa cho phiếu lô); `docs/modules/dashboard.md` mục 6.2, 6.3, 6.5 và E4 (phiếu lô ở Tổng quan); `docs/modules/admin.md` mục 12.2 (xóa cache danh mục); bản thiết kế `BaoCaoImport` (3.11), phần phiếu lô của `ChiTietPhieu` (2.4) và `PhieuChoDuyet` (3.10). Chỗ nào bản thiết kế khác file này thì làm theo file này (mục 19).

## 1. Làm và không làm

Làm:

- Màn 3.11 Import Excel ở `/bao-cao/import` (Giao dịch viên): tải file mẫu, tải file lên, xem tiến độ kiểm tra, xem kết quả từng dòng, tải file lỗi, gửi 1 phiếu lô.
- Kiểm tra nhanh cả file trong request; kiểm tra từng dòng chạy nền bằng `@Async` với thread pool riêng; QT-13.
- Phiếu `MO_TK_THEO_LO` đi qua quy trình `ticket-approval` đã có, không sửa BPMN: gửi, duyệt (tạo khách hàng và tài khoản trong 1 transaction), trả về khi có dòng hỏng, từ chối, bỏ dòng rồi gửi lại, hủy.
- Phần phiếu lô ở trang 2.4 Chi tiết phiếu: Nội dung lô, Danh sách khách trong lô, bỏ dòng khi phiếu Bị từ chối.
- Sửa các chỗ của `ticket`, `account`, `notification` đang lỗi hoặc bỏ qua phiếu lô (mục 11).
- Mail theo lô qua Outbox và Kafka: 1 mail cho từng khách, 1 mail tổng kết cho người tạo, đánh dấu từng dòng đã gửi (CN-24).
- Tổng quan: ô "Mở theo lô từ Excel" ở hàng Tạo phiếu nhanh (E4 của spec Tổng quan, CN-06) và số khách, tên file của phiếu lô trong các danh sách phiếu (spec Tổng quan mục 6.2).

Không làm:

- Sửa từng dòng trên màn hình (CN-18 không cho); người bị bỏ ra đưa vào file mới.
- Danh sách các lô đã tải lên, xóa lô nháp: file chức năng không có (I11).
- Xuất báo cáo: spec `report`.

## 2. File mới và file sửa

```
backend/src/main/java/io/github/arielne/alp/
├── importbatch/          ImportBatch* (Controller, Service, Mapper + XML, DTO), ImportBatchStatus, ImportRowResult;
│                         ImportFileReader (đọc xlsx), ImportRowChecker (kiểm từng dòng), ImportExcelWriter (file mẫu, file lỗi);
│                         ImportCheckRunner (@Async), ImportAsyncConfig (thread pool), ImportBatchRecovery (lúc khởi động);
│                         BatchAccountCreator (bean `batchAccountCreator` của service task `createBatchAccounts`)
├── ticket/               gửi, gửi lại phiếu lô; mô tả, danh sách, bộ lọc cho phiếu lô; duyệt nhận biết phiếu bị trả về
├── ticket/workflow/      QueueResultMailDelegate: loại sự kiện của phiếu lô (IT7)
├── account/              mở tài khoản theo lô, xóa cache danh mục sau commit; "Mở bởi" của tài khoản mở theo lô
├── customer/             tạo hồ sơ khách theo lô (chỉ account gọi)
├── notification/         mail theo lô
├── dashboard/            số khách, tên file của phiếu lô trong các danh sách (chỉ đọc)
├── common/               OutboxEvents: thêm TICKET_BATCH_APPROVED
└── auth/                 SecurityConfig: luật cho /api/imports/**
backend/src/main/resources/application.yml   storage.s3.import-bucket: import; spring.task.execution.mode (mục 6.3)
db/migrations/            V19 (mục 3.2)
frontend/src/
├── pages/importbatch/    màn 3.11
├── pages/ticket/         phần phiếu lô của trang 2.4, dòng phiếu lô ở Chờ duyệt và Tất cả phiếu, ô lọc Đơn vị đề nghị
├── pages/dashboard/      ô Mở theo lô từ Excel, số khách và tên file của phiếu lô
├── pages/audit/          nhãn của lô import
└── router.tsx            /bao-cao/import thay ComingSoonPage
```

- Chiều gọi: `importbatch` gọi `ticket` (gửi, gửi lại phiếu lô) và `account` (mở tài khoản theo lô); `account` gọi `customer` tạo hồ sơ, như mở tài khoản cho khách mới ở phiếu lẻ. Cùng chiều `importbatch` → `ticket` → `account` → `customer`, không gọi ngược.
- `ticket` không gọi `importbatch`: BPMN gọi bean theo tên (`${batchAccountCreator}`), code của `ticket` không nhắc tới lớp nào của `importbatch`. Màn của `ticket` cần dữ liệu lô thì Mapper của `ticket` JOIN bảng lô để đọc (tên file, đơn vị đề nghị, số khách); bảng khách trong lô ở trang 2.4 thì React gọi API của `importbatch`.
- `notification` gọi Service của `importbatch` để ghi từng dòng đã gửi mail, và Service của `ticket` để chuyển phiếu sang Hoàn tất.
- Mapper của `customer`, `account` đọc `import_batch_row` để tạo cả lô bằng vài câu lệnh (đọc chéo được, IT5); dòng lô chỉ do `importbatch` ghi.
- Thư viện thêm: Apache POI `poi-ooxml` (đã có trong danh sách công nghệ; bản ở IT1).

## 3. Database

### 3.1 Bảng có sẵn (V4)

`import_batch` (1 file tải lên) và `import_batch_row` (1 dòng Excel). Ô sai lưu rỗng, lý do ở `error_reason` (comment của V4). Nghĩa của `import_batch_row.result` trong spec này:

| `result` | Nghĩa |
| --- | --- |
| `VALID` | Hợp lệ: chưa gửi, hoặc đang nằm trong phiếu lô |
| `ERROR` | Lỗi khi kiểm tra file; không bao giờ vào phiếu (CN-18 bước 5) |
| `EXCLUDED` | Đã bỏ khỏi phiếu: người tạo bỏ khi gửi lại, hoặc hệ thống bỏ lúc duyệt vì kiểm tra lại không qua; lý do ở `error_reason` |
| `CREATED` | Đã tạo khách hàng và tài khoản (`account_id`) |

- Lô đã gửi nối với phiếu qua `ticket.import_batch_id` (UNIQUE, V5); `import_batch` không có cột phiếu.
- "Đang nằm trong lô chưa xử lý xong" (QT-13) không lưu thành cột: tính bằng JOIN `ticket` theo trạng thái phiếu (I1). Hủy phiếu thì CCCD được nhả mà không phải sửa dòng nào.

### 3.2 V19: tiến độ, trạng thái lỗi, index

```sql
ALTER TABLE app.import_batch
    ADD COLUMN checked_rows   int          NOT NULL DEFAULT 0,
    ADD COLUMN checked_at     timestamptz,
    ADD COLUMN failure_reason varchar(255);

ALTER TABLE app.import_batch DROP CONSTRAINT import_batch_status_check;
ALTER TABLE app.import_batch ADD CONSTRAINT import_batch_status_check
    CHECK (status IN ('CHECKING', 'CHECKED', 'SUBMITTED', 'FAILED'));

ALTER TABLE app.import_batch_row
    ADD CONSTRAINT uq_import_batch_row_number UNIQUE (import_batch_id, row_number);
CREATE INDEX idx_import_batch_row_cccd_valid ON app.import_batch_row (cccd) WHERE result = 'VALID';
```

- `checked_rows`: số dòng đã kiểm, cho thanh tiến độ. `checked_at`: lúc kiểm xong ("Xong lúc").
- `FAILED`: không kiểm tra được (đọc file trên Storage lỗi, thread pool đầy, backend khởi động lại giữa chừng); lý do ở `failure_reason`. Lô `FAILED` không gửi được, người dùng tải file lên lại.
- UNIQUE theo số dòng vừa chặn ghi trùng một dòng, vừa là index cho bảng kết quả xếp theo dòng. Index một phần theo CCCD cho kiểm tra QT-13 lúc kiểm file, lúc gửi, lúc duyệt.
- `import_batch_status_check` là tên Postgres tự đặt cho CHECK ở V4; kiểm lại trên database test trước khi chạy.
- Số script: V17 thuộc Tổng quan, V18 thuộc job Ngủ đông (cả hai đã merge), nên import dùng V19.

## 4. Quy trình Camunda

Không sửa `ticket-approval.bpmn` (IT6). Phiếu lô đi các bước đã có:

1. Gửi: `TicketWorkflow.start` với `ticketType = MO_TK_THEO_LO` → dừng ở `review`.
2. Duyệt: `review` → `approvedTypeGateway` → `createBatchAccounts` (bean `batchAccountCreator`, mục 8.1) → `queueApprovedMail` → chờ `mailSent` → kết thúc.
3. Dòng hỏng lúc duyệt: `createBatchAccounts` ném `BpmnError("BATCH_ROWS_INVALID")` → boundary event đưa thẳng tới `revise` (không qua `queueRejectedMail`); API duyệt tự đổi phiếu sang Bị từ chối và ghi outbox (mục 8.2).
4. Từ chối: `queueRejectedMail` → `revise`. Gửi lại: `revise` → `review`.
5. Hủy: như phiếu lẻ (`TicketWorkflow.cancel`).

- `BpmnError` không làm hủy transaction: Camunda chuyển sang boundary event trong cùng transaction, nên các dòng hệ thống đánh dấu `EXCLUDED` trước khi ném lỗi được lưu cùng lúc với việc trả phiếu.

## 5. API

Mọi đường dẫn `/api/imports/**` thuộc `importbatch`; `ADMIN` luôn nhận 403.

| Method | Đường dẫn | Role | CN | Làm gì |
| --- | --- | --- | --- | --- |
| GET | `/api/imports/template` | MAKER | CN-18 | File Excel mẫu (mục 6.1) |
| POST | `/api/imports` | MAKER | CN-18 | multipart, phần `file`: kiểm tra nhanh (mục 6.2), lưu file, tạo lô Đang kiểm tra, chạy kiểm tra nền; trả `{ id }` |
| GET | `/api/imports/{id}` | MAKER (người tải lên); MAKER, CHECKER khi lô đã gửi (I10) | CN-18, CN-15 | `status`, `fileName`, `totalRows`, `checkedRows`, `validRows`, `errorRows`, `createdAt`, `checkedAt`, `failureReason`; lô đã gửi thêm `ticketId`, `ticketCode`, `requestingUnit`, số dòng theo kết quả, số khách theo loại tài khoản (Nội dung lô ở trang 2.4) |
| GET | `/api/imports/{id}/rows` | như dòng trên | CN-18, CN-15 | Lọc `result`: `VALID`, `ERROR` (màn 3.11), `TICKET` (dòng thuộc phiếu: hợp lệ, đã bỏ, đã tạo; trang 2.4), bỏ trống là mọi dòng; `q` (họ tên gõ không dấu được, hoặc 4 số cuối CCCD), `page`; 10 dòng mỗi trang; CCCD đã che, không có điện thoại, email; trả `{ items, total, counts }` |
| GET | `/api/imports/{id}/error-file` | MAKER (người tải lên) | CN-18 | File Excel các dòng lỗi, giữ chữ gốc, thêm cột "Lý do lỗi" (mục 6.6) |
| GET | `/api/imports/{id}/file` | như `GET /api/imports/{id}` | CN-15, QT-10 | File gốc |
| POST | `/api/imports/{id}/submit` | MAKER (người tải lên) | CN-18 | `{ "requestingUnit": "..." }` (0–150 ký tự): gộp dòng hợp lệ thành 1 phiếu lô (mục 7); trả `{ ticketId, ticketCode, rowCount }` |
| POST | `/api/imports/{id}/resubmit` | MAKER (người tải lên) | CN-12, CN-18 | `{ "excludedRowIds": [...] }` (được rỗng): bỏ dòng rồi gửi lại phiếu lô Bị từ chối (mục 8.4) |

API của `ticket` đổi cho phiếu lô:

| Method | Đường dẫn | Đổi gì |
| --- | --- | --- |
| GET | `/api/tickets`, `/api/tickets/pending-review` | Dòng phiếu lô có `fileName`, `requestingUnit`, `rowCount`; `/api/tickets` thêm lọc `requestingUnit` (I8); lọc `customerId`, `accountId` tìm cả phiếu lô qua `import_batch_row` |
| GET | `/api/tickets/{id}` | Thêm `importBatchId`; phiếu lô có `canEdit` false và cờ mới `canResubmitBatch` (người tạo, phiếu Bị từ chối) |
| GET, PUT | `/api/tickets/{id}/edit-data`, `/api/tickets/{id}` | Phiếu lô → 400 "Phiếu lô chỉ bỏ dòng rồi gửi lại ở trang chi tiết phiếu" |
| POST | `/api/tickets/{id}/approve` | Trả `{ status, message }`: `APPROVED`, hoặc `REJECTED` khi lô có dòng hỏng và phiếu đã trả về người tạo (mục 8.2) |
| POST | `/api/tickets/customer-check` | Thêm trạng thái `IN_BATCH` khi CCCD đang nằm trong phiếu lô chưa xử lý xong (I9) |

Mã lỗi, theo dạng lỗi chung ở spec admin mục 3:

| Mã | Khi nào | `message` |
| --- | --- | --- |
| 400 | Không phải `.xlsx` thật, quá 5 MB, file có mật khẩu hoặc hỏng, sai dòng tiêu đề, không có dòng dữ liệu, quá 1.000 dòng; `requestingUnit` quá 150 ký tự; id dòng không phải dòng hợp lệ của lô | "Chỉ nhận file .xlsx"; "Dòng tiêu đề khác file mẫu: cột 4 phải là Số CCCD"; "File có 1.240 dòng, tối đa 1.000"; "File có quá nhiều nội dung ngoài danh sách khách. Hãy chép danh sách sang file mẫu mới rồi tải lên lại" |
| 401 | Chưa đăng nhập | |
| 403 | Sai role; không phải người tải lên (lô chưa gửi, file lỗi, gửi, gửi lại) | "Chỉ người tải file lên được xem lô này" |
| 404 | Không có lô | "Không tìm thấy lô import" |
| 409 | Lô chưa kiểm tra xong, đã gửi, `FAILED`; không còn dòng hợp lệ; kiểm tra lại lúc gửi có dòng vừa thành lỗi (I2); phiếu không còn Bị từ chối khi gửi lại (QT-11); bỏ hết dòng khi gửi lại; người tải lên chưa có chi nhánh | "Có 2 dòng vừa thành lỗi, xem lại rồi bấm Gửi"; "Không còn dòng nào trong phiếu, hãy hủy phiếu" |

- `SecurityConfig` thêm luật trước luật chung `/api/**` (luật đó cho cả `ADMIN`): POST `/api/imports`, `/api/imports/*/submit`, `/api/imports/*/resubmit`, GET `/api/imports/template`, `/api/imports/*/error-file` chỉ `MAKER`; còn lại của `/api/imports/**` cho `MAKER`, `CHECKER`. Luật "người tải lên", "lô đã gửi" kiểm trong Service vì phải đọc lô.
- Người làm, chi nhánh lấy từ hồ sơ `employee` theo session; DTO không có trường người tạo, chi nhánh (QT-04).

## 6. Tải file lên và kiểm tra (CN-18 bước 1–5)

### 6.1 File mẫu

- Tạo bằng code mỗi lần tải (IT8), tên `mau-import-mo-tai-khoan.xlsx`. Sheet 1 "Danh sách": dòng 1 là 10 tiêu đề đúng thứ tự CN-18 bước 1: Họ tên, Ngày sinh, Giới tính, Số CCCD, Ngày cấp, Nơi cấp, Điện thoại, Email nhận thông báo, Địa chỉ thường trú, Mã loại tài khoản.
- Định dạng sẵn 1.000 dòng: cột Số CCCD, Điện thoại kiểu Text (CN-18); Ngày sinh, Ngày cấp kiểu ngày `dd/mm/yyyy`; Giới tính có danh sách chọn Nam, Nữ.
- Sheet 2 "Hướng dẫn": luật từng cột (giống màn Tạo phiếu) và bảng mã loại tài khoản đang có (đọc từ `catalog`), để người điền không phải hỏi mã.
- Tiêu đề lấy từ cùng hằng số mà phần đọc file dùng để so, nên file mẫu và phần kiểm tra không lệch nhau.

### 6.2 Kiểm tra nhanh trong request

Theo thứ tự; sai bước nào thì 400 ngay, không tạo lô, không lưu file:

1. Tên file đuôi `.xlsx` (không phân biệt hoa thường), sai đuôi → "Chỉ nhận file .xlsx"; tối đa 5 MB (giới hạn multipart có sẵn).
2. 4 byte đầu là `50 4B 03 04` (file ZIP, vỏ của xlsx). Không thêm xlsx vào `UploadedFileType`: giấy tờ của phiếu không nhận xlsx.
3. POI mở được file (file đổi đuôi, file Word đổi tên, file có mật khẩu đều dừng ở bước này). Đọc sheet đầu theo luồng (XML đọc tới đâu bỏ tới đó), không dựng cả file trong bộ nhớ: file .xlsx vài MB có thể bung ra hàng GB và làm backend hết bộ nhớ. Sau khi giải nén, mỗi sheet tối đa 200 MB, mỗi phần khác (bảng chữ dùng chung, định dạng ô) tối đa 10 MB; quá thì 400 "File có quá nhiều nội dung ngoài danh sách khách. Hãy chép danh sách sang file mẫu mới rồi tải lên lại". Sai bước 2 hoặc 3 (file `.xlsx` hỏng) → "Không đọc được file Excel: file hỏng, có mật khẩu hoặc không phải file .xlsx".
4. Sheet đầu tiên, dòng 1 đúng 10 tiêu đề, đúng thứ tự (so sau khi bỏ khoảng trắng hai đầu và chuẩn hóa NFC).
5. Đếm dòng dữ liệu từ dòng 2: dòng không có ô nào có chữ thì bỏ qua, không đếm; phải có 1–1.000 dòng.
6. Lưu file gốc vào bucket `import`, tên UUID (QT-10); tên gốc ghi ở `file_name` (cắt còn 255 ký tự).
7. INSERT `import_batch`: `CHECKING`, `total_rows` là số dòng đếm được, các số đếm khác bằng 0.
8. Giao việc kiểm tra từng dòng cho thread pool (mục 6.3), trả `{ id }`.

- Bước 7 và audit `UPLOAD` nằm trong 1 transaction. Bước 8 chạy sau khi transaction commit, nên luồng chạy nền luôn đọc được lô. Transaction bị hủy thì xóa file vừa lưu, không để file mồ côi.
- File được đọc 2 lần (trong request để đếm, chạy nền để kiểm): luồng chạy nền đọc lại từ Storage, để bộ nhớ chỉ giữ file của các lô đang chạy, không giữ file của lô đang xếp hàng.

### 6.3 Thread pool

- `@EnableAsync` và bean `ThreadPoolTaskExecutor` tên `importCheckExecutor`: 2 luồng, hàng đợi 50, tên luồng `import-check-`. Tối đa 2 lô kiểm tra cùng lúc (CN-18 bước 4); lô sau chờ trong hàng đợi.
- Hàng đợi đầy (hơn 52 lô cùng lúc) thì lô sang `FAILED` "Hệ thống đang bận, hãy tải file lên lại sau ít phút".
- Đặt `spring.task.execution.mode: force`: Spring Boot 3.5.16 chỉ tạo executor mặc định `applicationTaskExecutor` khi chưa có bean `Executor` nào, trừ khi đặt thuộc tính này (điều kiện đọc trong mã nguồn Spring Boot 3.5.16). Không đặt thì pool riêng làm mất executor mặc định mà Spring MVC và `@Async` không ghi tên đang dùng.

### 6.4 Kiểm tra từng dòng (chạy nền)

1. Đọc file từ bucket `import`, đọc từng dòng dữ liệu (bỏ dòng trống, giữ số dòng Excel để báo "Dòng 12").
2. Đổi ô thành giá trị:
   - Ô chữ: lấy nguyên chuỗi. Ô số ở cột CCCD, Điện thoại (Excel đã tự đổi thành số, mất số 0 ở đầu): lấy chuỗi số Excel hiện ra; thiếu chữ số thì lý do lỗi nhắc "ô cần kiểu Text để giữ số 0 ở đầu".
   - Ngày: ô kiểu ngày đọc thẳng; ô chữ phải đúng `dd/MM/yyyy`; khác thì "Ngày sinh sai định dạng, cần dd/MM/yyyy".
   - Họ tên, nơi cấp, địa chỉ chuẩn hóa bằng `TextNormalizer` (NFC, gộp khoảng trắng) như hồ sơ phiếu lẻ. Lô tạo hồ sơ bằng SQL (mục 8.1), không đi qua Java nữa, nên phải chuẩn hóa ngay ở bước này.
3. Kiểm từng dòng bằng Bean Validation của `NewCustomerRequest` (hồ sơ khách mới ở màn Tạo phiếu, thuộc `ticket`) để luật hai nơi luôn giống nhau (IT9): họ tên ít nhất 2 từ, ngày sinh ở quá khứ, khách từ đủ 15 tuổi (QT-14), giới tính Nam, Nữ hoặc trống, CCCD 12 số, ngày cấp không sau hôm nay và không trước ngày sinh, nơi cấp, điện thoại 10–11 số, email đúng dạng và không có dấu, địa chỉ.
4. Kiểm theo cả file, mỗi loại 1 câu SQL cho mọi số CCCD (truyền mảng, IT4):
   - CCCD lặp trong file → mọi dòng có số đó đều lỗi, "CCCD lặp với dòng 12, 40" (I3).
   - CCCD đã có hồ sơ khách hàng → "CCCD đã có hồ sơ khách hàng — dùng Mở thêm tài khoản" (kể cả hồ sơ chưa từng mở được tài khoản, I4).
   - QT-13: CCCD đang ở dòng `VALID` của lô có phiếu Chờ duyệt hoặc Bị từ chối (I1) → "CCCD đang nằm trong phiếu lô PYC-2026-0123 chưa xử lý xong".
   - Mã loại tài khoản không có trong danh mục → "Mã loại tài khoản TTDN không tồn tại".
5. Ghi dòng theo khối 100 dòng (IT3); mỗi khối là 1 transaction, cập nhật `checked_rows` cùng lúc. Dòng lỗi: ô sai để rỗng, các lý do nối bằng "; ", cắt còn 255 ký tự.
6. Xong: `CHECKED`, `valid_rows`, `error_rows`, `checked_at`.
7. Lỗi bất kỳ (đọc file, database) → `FAILED` kèm lý do; log ghi mã lô và số dòng, không ghi nội dung dòng.

- Kiểm tra QT-13 ở bước này chỉ để báo sớm; bước gửi kiểm lại (mục 7), bước duyệt kiểm lại lần cuối (mục 8.1).
- 1.000 dòng: đọc và kiểm trong bộ nhớ, 3–4 câu SQL kiểm theo cả file, 10 khối ghi; vài giây trên Supabase.

### 6.5 Backend khởi động lại giữa chừng

- Lúc khởi động (`ApplicationRunner`), lô còn `CHECKING` chuyển sang `FAILED` "Kiểm tra bị ngắt vì hệ thống khởi động lại, hãy tải file lên lại".
- Cách này đúng khi chỉ chạy 1 backend (như `compose.yaml`); chạy nhiều backend thì máy vừa khởi động sẽ đánh hỏng lô máy khác đang kiểm. Ghi rõ trong comment.

### 6.6 File lỗi

- Chỉ người tải lên, lô `CHECKED` có dòng lỗi. Tên `<tên file gốc>_loi.xlsx`.
- Dựng từ file gốc trên Storage, không dựng từ database: V4 lưu ô sai là rỗng, người dùng cần thấy đúng chữ mình đã gõ để sửa. Chép dòng tiêu đề và các dòng lỗi (giữ chữ như Excel hiện), thêm cột cuối "Lý do lỗi"; cột CCCD, Điện thoại kiểu Text.
- Sửa xong tải lên thành lô mới (CN-18 bước 5).
- File lỗi chứa đủ CCCD, điện thoại mà người tải lên đã nhập: chỉ người đó tải được, không lưu file này trên Storage.

## 7. Gửi phiếu lô (CN-18 bước 6)

`POST /api/imports/{id}/submit`, 1 transaction:

1. `SELECT id FROM app.import_batch WHERE id = ? FOR UPDATE`, rồi đọc lô bằng câu sau; kiểm người tải lên, trạng thái `CHECKED`, còn dòng `VALID`. Hai lần gửi cùng một lô cùng lúc: lần sau chờ khóa xong thì thấy phiếu của lần đầu, trả 409 "Lô này đã gửi thành phiếu PYC-2026-0123", không đổi dòng nào. Khóa và đọc chung một câu thì lần sau vẫn thấy lô chưa có phiếu, vì Postgres chỉ đọc lại dòng bị khóa, không đọc lại bảng ghép vào.
2. `pg_advisory_xact_lock(<hằng số của import>)`: mọi lần gửi lô xếp hàng qua 1 khóa, để 2 lô có chung CCCD gửi cùng lúc không cùng qua QT-13. Lô tối đa 1.000 dòng nên khóa chỉ giữ ngắn.
3. Kiểm lại dòng `VALID` như mục 6.4 bước 4 (CCCD đã có hồ sơ; đang ở lô có phiếu chưa xử lý xong). Có dòng hỏng thì đổi các dòng đó sang `ERROR` kèm lý do, cập nhật số đếm, dừng ở đây (I2): Service trả kết quả chứ không ném exception, để transaction vẫn commit phần đổi dòng; Controller trả 409 "Có N dòng vừa thành lỗi, xem lại rồi bấm Gửi".
4. Gọi `TicketService.createBatch` của `ticket`: mã phiếu mới, `type = MO_TK_THEO_LO`, `import_batch_id`, `account_id` và `from_status` rỗng, `to_status = ACTIVE`, lý do do hệ thống ghi "Mở tài khoản theo lô: 186 khách từ file danh-sach.xlsx" (I7), chi nhánh của người gửi, `submit_count` 1, `last_submitted_at`; lịch sử `SUBMITTED`; khởi động quy trình.
5. UPDATE lô: `SUBMITTED`, `requesting_unit` (bỏ khoảng trắng hai đầu, rỗng thì NULL).
6. Audit `CREATE` của `TICKET` (mục 13). Trả `{ ticketId, ticketCode, rowCount }`.

- Ô "Đơn vị đề nghị" nằm trên vùng tải file như bản thiết kế, nhưng giá trị chỉ gửi lúc bấm Gửi (CN-18 bước 6), nên điền lúc nào trước khi gửi cũng được (I8).

## 8. Duyệt, trả về, từ chối, gửi lại, hủy

### 8.1 Duyệt: tạo cả lô trong 1 transaction

`POST /api/tickets/{id}/approve` làm bước 1–4 như phiếu lẻ (`ticket.md` mục 8.1: khóa phiếu, QT-11, QT-01, QT-04), rồi với phiếu lô:

1. UPDATE `reviewed_by`, `reviewed_at`; chưa đổi trạng thái (mục 8.2).
2. `TicketWorkflow.completeReview(taskId, APPROVED)` → Camunda chạy `createBatchAccounts` ngay trong thread này. `BatchAccountCreator`:
   1. Đọc phiếu theo `ticketCode`: id lô, chi nhánh, người duyệt.
   2. Kiểm lại các dòng `VALID` (CN-18: kiểm tra lại CCCD trước khi tạo): CCCD đã có hồ sơ khách (phiếu lẻ tạo trong lúc lô chờ), mã loại tài khoản không còn trong danh mục.
   3. Có dòng hỏng: đổi các dòng đó sang `EXCLUDED` kèm lý do, đặt biến quy trình `batchReturnNote` ("Dòng 12: CCCD đã có hồ sơ khách hàng; ...": chỉ số dòng và lý do, không có họ tên, CCCD; dài quá 1.000 ký tự thì dừng ở "; và 5 dòng khác"), ném `BpmnError("BATCH_ROWS_INVALID")`.
   4. Không có dòng hỏng: gọi `AccountService.openImportBatch(importBatchId, branchId, reviewerId, ticketId)` của `account`:
      - `customer` tạo hồ sơ cho mọi dòng `VALID`: `INSERT INTO app.customer (...) SELECT ... FROM app.import_batch_row WHERE import_batch_id = ? AND result = 'VALID'`, chi nhánh của phiếu.
      - Tạo tài khoản: `INSERT INTO app.account (...) SELECT nextval('app.account_number_seq')::text, ...` JOIN `customer` theo CCCD, JOIN loại tài khoản theo mã; trạng thái `ACTIVE`; `opened_at`, `last_transaction_at` là ngày duyệt theo giờ Việt Nam, như tài khoản mở lẻ được duyệt.
      - Lịch sử trạng thái: `INSERT INTO app.account_status_history (...) SELECT` rỗng → `ACTIVE`, `ticket_id` là phiếu lô, `changed_by` là người duyệt.
      - Sau commit xóa 2 key cache danh mục `catalog:account-types::all`, `catalog:branches::all` vì số tài khoản trong 2 danh sách đổi, cùng cách với `AccountService.openPendingForCustomer` (spec admin mục 12.2).
   5. `importbatch` đổi các dòng sang `CREATED` kèm `account_id`. Mỗi khách mới có đúng 1 tài khoản mới nên ghép theo CCCD không nhầm.
3. Camunda chạy tiếp `queueApprovedMail` (outbox `TICKET_BATCH_APPROVED`, IT7) rồi dừng ở `mailSent`.
4. Quy trình không ở `revise`: UPDATE `APPROVED`, lịch sử `APPROVED`; trả `{ status: "APPROVED" }`. Audit `APPROVE`: "Mở tài khoản theo lô · 186 khách · danh-sach.xlsx".

- Bước nào lỗi thì hủy cả lô: không khách, không tài khoản nào được tạo, phiếu vẫn Chờ duyệt (CN-18: tạo hết hoặc không tạo gì).
- Trùng CCCD ở câu tạo khách (phiếu lẻ commit đúng lúc giữa bước kiểm lại và bước tạo): hủy tất cả, trả 409 "Có dòng vừa đổi, hãy bấm Duyệt lại"; lần bấm sau thấy dòng hỏng ở bước 2.2.
- Hồ sơ khách tạo bằng SQL vẫn có `full_name_search` (cột sinh sẵn, `customer-account.md` mục 6), nên tìm tên không dấu ra khách mở theo lô.

### 8.2 Trả về khi có dòng hỏng

`completeReview` xong mà quy trình đang ở `revise` (`findReviseTaskId` có task) thì trong cùng transaction:

- UPDATE phiếu `REJECTED`, `reviewed_by` rỗng; lịch sử `REJECTED` với người làm rỗng, ghi chú là `batchReturnNote`. Người làm rỗng là Hệ thống, như bước Hoàn tất (`ticket.md` T3): lịch sử ở trang chi tiết ghi "Hệ thống trả về phiếu", cột "Người duyệt" ghi "Hệ thống", khối phiếu bị trả lại ở Tổng quan ghi "Hệ thống trả về lúc ...".
- Ghi outbox `TICKET_REJECTED` (nhánh lỗi của BPMN không qua `queueRejectedMail`, IT6); người tạo nhận mail kèm danh sách dòng hỏng.
- Trả `{ status: "REJECTED", message: "Lô có 2 dòng hỏng, phiếu đã trả về người tạo" }`; audit `APPROVE` của kiểm soát viên ghi thêm "lô có 2 dòng hỏng, trả về người tạo".
- Vì vậy với phiếu lô, trạng thái và lịch sử ghi sau `completeReview`, để lịch sử không có dòng "Duyệt" cho lần duyệt bị trả về (khác `ticket.md` mục 8.1, xem mục 19). Phiếu lẻ giữ thứ tự cũ.

### 8.3 Từ chối

Như phiếu lẻ (`ticket.md` mục 8.2): lý do bắt buộc, `REJECTED`, outbox `TICKET_REJECTED`, quy trình về `revise`. Các dòng giữ `VALID`.

### 8.4 Bỏ dòng rồi gửi lại

`POST /api/imports/{id}/resubmit` (I5, I6), 1 transaction:

1. Khóa phiếu của lô (`TicketRevisionService.lockBatchForResubmit`); người gọi là người tạo; phiếu `REJECTED` (khác → 409, QT-11).
2. Mọi id trong `excludedRowIds` phải là dòng `VALID` của lô này (khác → 400).
3. Sau khi bỏ còn ít nhất 1 dòng `VALID` (hết → 409 "Không còn dòng nào trong phiếu, hãy hủy phiếu").
4. Đổi các dòng đó sang `EXCLUDED`, lý do "Người tạo bỏ khi gửi lại".
5. Gọi `TicketRevisionService.resubmitBatch` của `ticket` (phần sửa phiếu có sẵn): `PENDING_APPROVAL`, `submit_count` + 1, `last_submitted_at`, lịch sử `RESUBMITTED` ghi "Bỏ 2 dòng: 12, 40" (không bỏ dòng nào thì "Gửi lại, không bỏ dòng"), `completeRevise` → `review`; audit `RESUBMIT`.

- Danh sách rỗng được: phiếu bị hệ thống trả về thì dòng hỏng đã được bỏ sẵn, người tạo chỉ cần gửi lại.
- Không kiểm lại CCCD lúc gửi lại: các dòng vẫn chiếm chỗ (QT-13) suốt thời gian phiếu Bị từ chối; bước duyệt kiểm lại lần cuối.

### 8.5 Hủy

`POST /api/tickets/{id}/cancel` như phiếu lẻ (kể cả D12 của `ticket.md`). Không có gì phải dọn: lô chưa tạo khách, tài khoản nào; phiếu `CANCELLED` nên các dòng thôi tính trong QT-13. Lô giữ `SUBMITTED`.

## 9. Mail theo lô (CN-24)

- Duyệt: `queueApprovedMail` ghi `event_type = TICKET_BATCH_APPROVED` khi `ticketType = MO_TK_THEO_LO` (IT7), payload `{ ticketId, ticketCode }` như phiếu lẻ; cả lô 1 sự kiện (CN-18).
- Consumer trong `notification`, sự kiện `TICKET_BATCH_APPROVED`:
  1. Phiếu không còn `APPROVED` → bỏ qua (sự kiện tới lần hai).
  2. Đọc các dòng `CREATED` có `mail_sent_at` rỗng (họ tên, email, số tài khoản, tên loại tài khoản).
  3. Mỗi dòng: gửi 1 mail cho khách ("Tài khoản <số> đã được mở", không có CCCD); gửi xong gọi `ImportBatchService.markRowMailSent(rowId)` (UPDATE `mail_sent_at = now()` khi còn rỗng). Địa chỉ bị từ chối (`ticket.md` mục 9 bước 5) thì không đánh dấu, gửi tiếp dòng sau. Địa chỉ bị tạm từ chối (bước 6) cũng gửi tiếp dòng sau, hết danh sách mới báo lỗi để thử lại, nên các dòng bị tạm từ chối chờ cùng nhau chứ không nối đuôi nhau.
  4. Gửi 1 mail tổng kết cho người tạo phiếu: mã phiếu, tên file, đơn vị đề nghị, số tài khoản đã tạo theo loại (I12), số dòng trong file của các khách có địa chỉ bị từ chối.
  5. Gọi `TicketService.markMailSent(ticketId, refusedMails)`: Hoàn tất, correlate `mailSent`, audit `COMPLETE`, như phiếu lẻ.
- Gửi lỗi giữa chừng: ném lỗi, Spring Kafka thử lại như phiếu lẻ; lần sau chỉ gửi cho dòng chưa có `mail_sent_at` (CN-18). Mail tổng kết không có cờ riêng: thử lại sau bước 4 có thể gửi tổng kết 2 lần; chấp nhận như T2 của `ticket.md`.
- 1.000 mail gửi lần lượt trong 1 lần nhận sự kiện mất vài chục giây với Mailpit, dưới khoảng chờ tối đa giữa 2 lần poll mặc định của Kafka consumer (5 phút).
- Từ chối, trả về: `TICKET_REJECTED` như phiếu lẻ; mail cho người tạo đổi chữ cho phiếu lô ("Mở tài khoản theo lô · 186 khách · danh-sach.xlsx"). Lý do lấy từ dòng `REJECTED` mới nhất của lịch sử (`ticket.md` mục 9.1), nên phiếu do hệ thống trả về có sẵn danh sách dòng hỏng.

## 10. Màn hình

### 10.1 Route

- `/bao-cao/import` (`MAKER`): `pages/importbatch/ImportPage` thay `ComingSoonPage`. Mã lô giữ trên URL `?lo=<id>`: tải lại trang hay quay lại từ lịch sử trình duyệt vẫn thấy lô đó (I11).
- Không có Tabs trong trang: menu "Báo cáo & Import" đã có 2 mục Import Excel, Xuất báo cáo (I11).

### 10.2 Màn 3.11 Import Excel

- Card "Import mở tài khoản từ file Excel (1 hoặc nhiều khách)": nút "Tải file Excel mẫu", 4 bước ngắn như bản thiết kế.
- Ô "Đơn vị đề nghị (không bắt buộc)", `maxLength` 150; giá trị gửi lúc bấm Gửi (mục 7).
- `Upload.Dragger` nhận `.xlsx`, 1 file, chữ "tối đa 1.000 dòng · 5 MB"; trình duyệt chặn trước đuôi và cỡ file, backend kiểm lại. Lỗi 400 hiện ngay dưới vùng tải.
- Sau khi tải lên: tên file, "48 KB · 200 dòng dữ liệu" (cỡ file lấy từ file vừa chọn; tải lại trang thì chỉ còn số dòng), nút "Chọn file khác" (xóa `?lo`).
- Đang kiểm tra: TanStack Query hỏi `GET /api/imports/{id}` 2 giây một lần, dừng khi lô hết `CHECKING`; `Progress` theo `checkedRows / totalRows`, chữ "Đang kiểm tra 128 / 200 dòng · chạy nền, có thể rời trang và mở lại đường dẫn này" (I11); Skeleton ở chỗ bảng.
- Kiểm tra xong: Statistic Tổng, Hợp lệ, Lỗi; "Xong lúc 10:21 · 19/10/2026"; "Đã kiểm tra 200 / 200 dòng trong 12 giây" (từ `createdAt` tới `checkedAt`).
- Nút "Tải file lỗi (14 dòng)" (chỉ khi có lỗi) và "Gửi 1 phiếu lô (186 khách)" ("Gửi 1 phiếu (1 khách)" khi chỉ có 1 dòng hợp lệ; khóa khi không có dòng hợp lệ); đang gửi thì nút quay vòng.
- Gửi xong: Alert "Đã gửi phiếu PYC-2026-0042 · Mở tài khoản theo lô (186 khách). Tài khoản chỉ được tạo sau khi kiểm soát viên duyệt." kèm link "Xem phiếu" tới `/phieu/:id`; ẩn nút Gửi.
- 409 khi gửi (I2): `message.warning` câu của backend, tải lại số đếm và bảng.
- `FAILED`: Alert lỗi với `failureReason`, nút "Chọn file khác".
- Mở `?lo=` của lô không có hoặc không được xem (404, 403): Alert lỗi với câu của backend ngay, không gọi lại; nút "Chọn file khác". Mất mạng hay lỗi 5xx thì vẫn thử lại tối đa 3 lần.
- Bảng kết quả: Segmented Tất cả, Hợp lệ, Lỗi kèm số đếm; cột Dòng, Họ tên, Số CCCD (đã che), Ngày sinh, Mã loại TK, Kết quả (Badge Hợp lệ, Lỗi), Lý do; 10 dòng mỗi trang, phân trang ở backend. Lô đã gửi thì mục Hợp lệ gồm mọi dòng thuộc phiếu (`result=TICKET`), kể cả dòng đã thành Đã tạo, Đã bỏ.

### 10.3 Trang 2.4 với phiếu lô

Theo phần phiếu lô của bản thiết kế 2.4:

- Card "Nội dung lô" (`GET /api/imports/{id}`):
  - Phiếu Chờ duyệt có Alert "Duyệt phiếu này sẽ tạo 186 khách hàng và 186 tài khoản ở trạng thái Hoạt động. Tạo hết hoặc không tạo gì. Có dòng hỏng thì phiếu quay về người tạo kèm danh sách dòng hỏng."
  - Descriptions: Loại phiếu; File gốc (link tải); Số khách "186 (14 dòng lỗi đã loại khi kiểm tra)", thêm "· 2 dòng đã bỏ" khi có dòng `EXCLUDED`; Chi nhánh mở; Đơn vị đề nghị ("—" khi trống); Theo loại tài khoản "Thanh toán cá nhân 120 · Tiết kiệm không kỳ hạn 66"; Người tạo; Ngày tạo. Không có dòng Lý do (I7).
- Card "Danh sách khách trong lô" (`GET /api/imports/{id}/rows?result=TICKET`): Input.Search "Tìm họ tên hoặc 4 số cuối CCCD" (tìm tên không dấu như màn Khách hàng); phân trang ở backend, 10 dòng; cột STT, Dòng file, Họ tên, Số CCCD (đã che), Ngày sinh, Loại tài khoản. Phiếu không còn Chờ duyệt thì thêm cột Kết quả: "Đã tạo · <số tài khoản>" (link tới chi tiết tài khoản) hoặc "Đã bỏ" kèm lý do.
- Người tạo, phiếu Bị từ chối (`canResubmitBatch`): bảng có ô chọn ở các dòng còn trong phiếu; nút "Bỏ <n> dòng đã chọn và gửi lại" (chưa chọn dòng nào thì là "Gửi lại"); Modal xác nhận ghi số dòng bị bỏ và nhắc "Người bị bỏ đưa vào file mới"; nút Hủy phiếu như phiếu lẻ (I6).
- Kiểm soát viên bấm Duyệt: Modal.confirm "Duyệt phiếu <mã>?" với nội dung "Tạo 186 khách hàng và 186 tài khoản Hoạt động. Hãy chắc bạn đã xem danh sách khách trong lô." API trả `REJECTED` thì `message.warning` câu của backend và tải lại trang.
- Câu ở hộp Từ chối và Hủy theo bản thiết kế: "Lô chưa tạo tài khoản nào; người tạo bỏ các dòng có vấn đề rồi gửi lại (người bị bỏ đưa vào lô mới), hoặc hủy phiếu."; "Lô này chưa tạo tài khoản nào, hủy xong không có gì phải dọn."

### 10.4 Các màn khác

- Chờ duyệt (3.10): dòng phiếu lô ghi "Mở tài khoản theo lô · 186 khách · danh-sach.xlsx" và đơn vị đề nghị; cột phải chỉ có số dòng và nút mở trang 2.4 (`ticket.md` mục 10.3, đã có).
- Tất cả phiếu (3.10): dòng phiếu lô như trên; ô lọc "Đơn vị đề nghị" (chứa chuỗi, không phân biệt hoa thường) hiện khi chọn loại Mở tài khoản theo lô (I8).
- Chi tiết khách hàng (tab Phiếu yêu cầu) và chi tiết tài khoản (Lịch sử phiếu): có phiếu lô đã mở tài khoản đó (lọc `customerId`, `accountId` qua `import_batch_row`).
- Chi tiết tài khoản: "Mở bởi", "Duyệt mở bởi" của tài khoản mở theo lô lấy từ phiếu lô (JOIN `import_batch_row` → `import_batch` → `ticket`); Vòng đời ghi "Mở tài khoản theo lô" (`ticket.md` mục 10.6).
- Tạo phiếu (3.9): `customer-check` trả `IN_BATCH` thì khóa Tiếp tục, báo "CCCD đang nằm trong phiếu lô <mã> chờ duyệt" (I9).
- Tổng quan (spec Tổng quan E4, mục 6.2): hàng Tạo phiếu nhanh có ô thứ 5 "Mở theo lô từ Excel" (dòng phụ "Nhiều khách mới từ 1 file Excel") mở `/bao-cao/import`; dòng phiếu lô trong các danh sách ghi "186 khách · danh-sach.xlsx" thay cho họ tên và số tài khoản, như cột trái màn Chờ duyệt.

## 11. Chỗ phải sửa ở module khác

Các chỗ đang lỗi hoặc bỏ qua khi gặp phiếu lô (`from_status`, `account_id` rỗng):

1. `TicketReviewService`: mô tả audit của duyệt, từ chối gọi `AccountStatus.valueOf(fromStatus)`, lỗi khi `fromStatus` rỗng; phiếu lô mô tả theo lô. Thứ tự duyệt của phiếu lô theo mục 8.1, 8.2; API duyệt trả `{ status, message }`.
2. `TicketRevisionService`: `findEditData`, `resubmit` từ chối phiếu lô (400); mô tả khi hủy phiếu lô.
3. `TicketQueryService.findDetail`: `importBatchId`, `canEdit` false với phiếu lô, cờ `canResubmitBatch`.
4. `TicketService`: thêm `createBatch`; `TicketRevisionService`: thêm `lockBatchForResubmit`, `resubmitBatch` (do `importbatch` gọi).
5. `TicketMapper.xml`: danh sách, Chờ duyệt JOIN `import_batch` lấy tên file, đơn vị đề nghị, số dòng; lọc `customerId`, `accountId`, `requestingUnit` cho phiếu lô; `customer-check` thêm `IN_BATCH`.
6. `QueueResultMailDelegate`: loại sự kiện của phiếu lô (IT7).
7. `TicketEventListener`: bỏ đoạn "phiếu lô bỏ qua", nhận `TICKET_BATCH_APPROVED`; `TicketResultMailer.typeLabel` không gọi `AccountStatus.valueOf` khi `fromStatus` rỗng.
8. `AccountMapper.findById`: "Mở bởi", "Duyệt mở bởi" tìm cả phiếu lô.
9. `TicketCreateRequest` giữ việc không nhận `MO_TK_THEO_LO`: phiếu lô chỉ tạo từ màn Import.
10. `AccountService`: hàm mở tài khoản theo lô xóa 2 key cache danh mục sau commit (spec admin mục 12.2).
11. `DashboardMapper.xml` và các khối danh sách phiếu của Tổng quan: số khách, tên file của phiếu lô; `QuickCreateBlock` thêm ô thứ 5 (E4).

## 12. Bảo vệ dữ liệu

- QT-10: file gốc và file lỗi chỉ tải qua backend, kiểm quyền trước (I10); tên trên Storage là UUID; trả kèm `X-Content-Type-Options: nosniff`, `Content-Type` của xlsx, `Content-Disposition: attachment`.
- QT-05, QT-06: API lô, bảng ở 3.11 và 2.4 trả CCCD đã che (`PersonalDataMasker`), không trả điện thoại, email. Chỉ file lỗi có giá trị đầy đủ (mục 6.6).
- Log và `failure_reason` không chứa nội dung dòng; lỗi database lúc tạo cả lô đi qua cách ghi log đã che CCCD (`ticket.md` mục 11.3).
- Payload Kafka chỉ có id, mã phiếu như phiếu lẻ.

## 13. Audit log

| `object_type` | Nhãn đối tượng | `action` và nhãn |
| --- | --- | --- |
| `IMPORT_BATCH` | Lô import | `UPLOAD` Tải file import |
| `TICKET` | Phiếu | `CREATE` khi gửi phiếu lô, `RESUBMIT` khi bỏ dòng và gửi lại; `APPROVE`, `REJECT`, `CANCEL`, `COMPLETE` như phiếu lẻ |

- `UPLOAD`: `object_id` là id lô, mô tả "danh-sach.xlsx · 200 dòng". Kiểm tra chạy nền không ghi audit (không phải API, chỉ ghi bảng của lô); tải file mẫu, file lỗi, file gốc không ghi (chỉ đọc).
- Mô tả của phiếu lô: "Mở tài khoản theo lô · 186 khách · danh-sach.xlsx"; gửi lại thêm "bỏ 2 dòng"; duyệt bị trả về thêm "lô có 2 dòng hỏng, trả về người tạo".
- Thêm nhãn vào `pages/audit/auditLabels.ts`.

## 14. Thứ tự làm và test

Thứ tự trong mỗi Pull Request: backend và test backend trước, giao diện sau. Mỗi QT liên quan có ít nhất 1 test, ghi mã QT ở tên hoặc comment của test.

Backend, test nhanh (`*Test`):

1. Mỗi API ở mục 5: chưa đăng nhập → 401; `ADMIN` → 403; `CHECKER` gọi POST `/api/imports`, `submit`, `resubmit`, `template`, `error-file` → 403; Giao dịch viên khác xem lô chưa gửi, tải file lỗi → 403; `CHECKER` xem lô đã gửi, tải file gốc → 200 (QT-07).
2. Kiểm tra nhanh: file `.xls`, `.csv` đổi đuôi, file Word đổi tên thành `.xlsx`, file 6 MB, file có mật khẩu → 400; sai 1 tiêu đề → 400 nêu đúng cột; 0 dòng, 1.001 dòng → 400; dòng trống ở giữa không bị đếm.
3. Đọc ô: CCCD ô số mất số 0 → lỗi có nhắc kiểu Text; ngày ô kiểu ngày và ô chữ `dd/MM/yyyy` đều đọc được; `31/02/2000` → lỗi định dạng; họ tên NFD ra NFC.
4. Mỗi lỗi ở CN-18 bước 4 có 1 test: thiếu nơi cấp, CCCD 11 số, điện thoại sai, email sai, email có dấu, ngày sinh không ở quá khứ, khách chưa đủ 15 tuổi (QT-14), ngày cấp trước ngày sinh, mã loại tài khoản không tồn tại, CCCD lặp (mọi dòng lặp đều lỗi, I3).
5. File mẫu: tiêu đề khớp hằng số của phần đọc file; cột CCCD, Điện thoại kiểu Text; sheet Hướng dẫn có mã loại tài khoản.
6. File lỗi: đúng các dòng lỗi, giữ chữ gốc, có cột "Lý do lỗi".

Backend, test chậm (`*IT`, Testcontainers Postgres, MinIO có bucket `import`, Kafka khi cần):

7. Tải file 200 dòng (14 dòng lỗi) → lô `CHECKED`, 186 hợp lệ, 14 lỗi, `checked_rows` 200, có `checked_at`; ô sai lưu rỗng kèm lý do; file trong MinIO tên UUID.
8. QT-13: CCCD ở lô đã gửi (phiếu Chờ duyệt, Bị từ chối) → lỗi ở lô mới; phiếu đó bị hủy → hợp lệ; CCCD ở lô nháp chưa gửi → hợp lệ (I1).
9. Gửi: 2 lô nháp có chung 1 CCCD, gửi lô đầu thành công, gửi lô sau → 409, dòng đó thành `ERROR`, số đếm đúng (I2); 2 request gửi 2 lô đó cùng lúc → chỉ 1 lô giữ được CCCD (khóa advisory).
10. Gửi thành công: phiếu `MO_TK_THEO_LO` Chờ duyệt, `import_batch_id` đúng, `account_id` rỗng, quy trình ở `review`, lô `SUBMITTED` có đơn vị đề nghị, lịch sử `SUBMITTED`, audit `CREATE`; gửi lần 2 → 409; 2 request gửi cùng một lô cùng lúc → 1 phiếu, lần kia 409, các dòng vẫn `VALID`; người khác gửi → 403.
11. Duyệt: đủ khách hàng, tài khoản `ACTIVE` ở chi nhánh của phiếu, số tài khoản theo sequence, lịch sử trạng thái rỗng → Hoạt động có `ticket_id` và người duyệt, dòng `CREATED` có `account_id`, 1 outbox `TICKET_BATCH_APPROVED`, quy trình ở `mailSent`, API trả `APPROVED`, 2 key cache danh mục bị xóa sau commit. Cho câu tạo tài khoản lỗi → không khách, tài khoản nào; phiếu vẫn Chờ duyệt, task `review` còn.
12. Trả về: thêm thẳng vào database 1 hồ sơ khách có CCCD của lô (giả lập phiếu lẻ lọt qua đúng lúc, vì I9 chặn tạo phiếu lẻ cho CCCD đang trong lô) rồi duyệt lô → dòng đó `EXCLUDED` kèm lý do, phiếu `REJECTED`, lịch sử `REJECTED` người làm rỗng, outbox `TICKET_REJECTED`, quy trình ở `revise`, không tạo khách, tài khoản nào; API trả `REJECTED`.
13. Gửi lại: bỏ 2 dòng → `EXCLUDED`, phiếu Chờ duyệt, `submit_count` 2, quy trình ở `review`; danh sách rỗng được; bỏ hết → 409; phiếu không Bị từ chối → 409 (QT-11); duyệt sau đó tạo đúng số tài khoản còn lại.
14. QT-01, QT-04 với phiếu lô: người tạo tự duyệt → 403; kiểm soát viên khác chi nhánh → 403.
15. Hủy phiếu lô → không tạo gì; CCCD của lô dùng lại được ở lô mới.
16. Mail (Kafka của Testcontainers, `JavaMailSender` thay bằng mock): duyệt → mỗi khách 1 mail, người tạo 1 mail tổng kết, mọi dòng có `mail_sent_at`, phiếu Hoàn tất; mail lỗi ở khách thứ 3 → lần thử lại chỉ gửi từ khách thứ 3; địa chỉ của một khách bị từ chối → khách khác vẫn có mail, mail tổng kết nêu số dòng, phiếu Hoàn tất; từ chối → người tạo nhận mail kèm lý do; trả về → mail kèm danh sách dòng hỏng.
17. `ticket` với phiếu lô: danh sách, Chờ duyệt có tên file, số dòng; lọc `customerId`, `accountId`, `requestingUnit` ra phiếu lô; chi tiết tài khoản mở theo lô có Mở bởi, Duyệt mở bởi; mô tả audit không lỗi; `edit-data`, PUT với phiếu lô → 400; `customer-check` với CCCD trong lô chưa xử lý xong → `IN_BATCH`.
18. Khởi động lại: lô `CHECKING` có sẵn trong database → sau khi app khởi động là `FAILED`.
19. Lô 1.000 dòng kiểm tra xong và duyệt xong trên Postgres của Testcontainers (đo tay một lần; không đặt ngưỡng thời gian cứng trong test).

Quy trình (camunda-bpm-assert): test 25 của `ticket.md` (nhánh `BATCH_ROWS_INVALID` về `revise`) giữ nguyên; thêm test nhánh duyệt của phiếu lô dừng ở `mailSent`.

Frontend (Vitest + React Testing Library):

20. Màn Import: chặn file không phải `.xlsx` và file trên 5 MB trước khi gửi; hỏi tiến độ tới khi `CHECKED` thì dừng; nút Gửi khóa khi không có dòng hợp lệ, chữ nút theo số khách; 409 khi gửi thì báo và tải lại; `FAILED` hiện Alert; mở `?lo=` thì hiện đúng lô; lô không có (404) thì báo ngay, chỉ gọi 1 lần.
21. Trang 2.4 phiếu lô: ô tìm gọi API với `q`; người tạo thấy ô chọn và nút gửi lại khi phiếu Bị từ chối, người khác không thấy; duyệt trả `REJECTED` thì hiện cảnh báo.
22. Tạo phiếu: `customer-check` trả `IN_BATCH` thì khóa Tiếp tục.
23. Tổng quan: ô "Mở theo lô từ Excel" mở `/bao-cao/import`; phiếu lô trong các danh sách hiện số khách và tên file.

## 15. Nhánh và Pull Request

Cả import nằm trong 1 Pull Request (chốt 14/12/2026): V19, bucket `import`, POI, file mẫu, tải lên, kiểm tra nền, thread pool, khởi động lại, API xem lô, xem dòng, file lỗi, file gốc, `SecurityConfig`; gửi, duyệt tạo cả lô, trả về, từ chối, bỏ dòng và gửi lại, hủy; mail theo lô, phiếu lô sang Hoàn tất; các chỗ sửa ở mục 11; màn 3.11 và phần phiếu lô ở trang 2.4, Chờ duyệt, Tất cả phiếu, Tạo phiếu, Tổng quan; audit.

- PR này kèm sửa bộ lọc Hành động ở màn Audit log: thêm Gửi lại, Hủy, Duyệt, Từ chối, Hoàn tất của phiếu, Tải file lên của lô import, Xuất báo cáo của báo cáo.
- Bucket `import` (private) trên Supabase: hỏi người dùng trước khi tạo; test dùng MinIO.

## 16. Xong khi

- Lan (Giao dịch viên, Tân Phú) bấm ô "Mở theo lô từ Excel" ở Tổng quan, tải file mẫu, điền 5 khách (1 dòng sai số CCCD), tải lên: thấy tiến độ rồi 4 hợp lệ, 1 lỗi; tải file lỗi thấy đúng dòng đó kèm lý do.
- Lan điền Đơn vị đề nghị, bấm Gửi → phiếu "Mở tài khoản theo lô (4 khách)" Chờ duyệt; tải lên file khác có 1 CCCD của lô đó → dòng đó lỗi QT-13.
- Khoa (Kiểm soát viên, Tân Phú) mở trang 2.4, xem Nội dung lô, tìm khách theo 4 số cuối CCCD, duyệt → 4 khách, 4 tài khoản Hoạt động; vài giây sau Mailpit có 4 mail cho khách và 1 mail tổng kết cho Lan, phiếu Hoàn tất; tài khoản mới có Mở bởi Lan, Duyệt mở bởi Khoa, Vòng đời "Mở tài khoản theo lô".
- Một khách của lô vừa được mở tài khoản bằng phiếu lẻ: Khoa bấm Duyệt thì lô bị trả về; Lan nhận mail kèm dòng hỏng, bấm Gửi lại; Khoa duyệt lần 2 thành công.
- Phúc (Admin) không thấy menu Import Excel, gõ thẳng URL ra trang 403, gọi API ra 403.
- `mvnw verify` và `npm test` xanh trên máy và trên GitHub Actions.

## 17. Đã chốt (12/12/2026)

Nghiệp vụ và giao diện, người dùng chốt; đã ghi vào `docs/01-chuc-nang.md` (CN-06, CN-11, CN-12, CN-14, CN-18, CN-24, QT-13, mục 7).

1. I1: QT-13 chặn CCCD đang ở dòng hợp lệ của lô đã gửi mà phiếu còn Chờ duyệt hoặc Bị từ chối. Lô chưa gửi không tính; phiếu bị hủy, dòng đã bỏ thì nhả CCCD. Phiếu Bị từ chối vẫn gửi lại được nên lô đó chưa xử lý xong; lô chưa gửi không xóa được, tính vào thì một file bỏ dở khóa CCCD mãi. Hai lô chưa gửi trùng CCCD bị chặn lúc gửi (I2).
2. I2: lúc gửi, dòng hợp lệ vừa thành lỗi (CCCD vừa có hồ sơ hoặc vừa vào phiếu lô khác) thì đổi sang Lỗi kèm lý do, báo "Có N dòng vừa thành lỗi, xem lại rồi bấm Gửi" và tải lại bảng; bấm Gửi lần nữa thì gửi các dòng còn hợp lệ. Không bắt tải file lại chỉ vì 1–2 dòng, vẫn giữ "dòng lỗi không bao giờ được gửi".
3. I3: CCCD lặp trong file thì mọi dòng có số đó đều lỗi ("CCCD lặp với dòng 12, 40"): hệ thống không biết dòng nào đúng, người dùng sửa trong file lỗi.
4. I4: CCCD đã có hồ sơ, kể cả hồ sơ chưa từng mở được tài khoản, là lỗi trong lô; khách đó mở bằng phiếu lẻ. Lô chỉ tạo khách hàng mới (CN-18); ghi đè hồ sơ như D6 của spec phiếu làm câu tạo cả lô phức tạp mà trường hợp này hiếm.
5. I5: lúc duyệt có dòng hỏng thì hệ thống tự đánh dấu các dòng đó "Đã bỏ" kèm lý do, phiếu về Bị từ chối, lịch sử ghi "Hệ thống trả về" kèm danh sách dòng, người tạo nhận mail; người tạo chỉ cần bấm Gửi lại (được bỏ thêm dòng). Dòng hỏng không duyệt được nữa; bắt người tạo tự tìm và bỏ thì thêm một bước dễ sót.
6. I6: bỏ dòng và gửi lại làm ngay ở trang 2.4: người tạo thấy ô chọn ở bảng khách khi phiếu Bị từ chối, nút "Bỏ n dòng đã chọn và gửi lại" (không chọn dòng nào thì "Gửi lại"); phải còn ít nhất 1 dòng, bỏ hết thì hủy phiếu. Bảng khách đã ở trang này và phiếu lô không sửa được gì khác (CN-12), nên không cần màn riêng như phiếu lẻ.
7. I7: lý do của phiếu lô do hệ thống ghi "Mở tài khoản theo lô: 186 khách từ file <tên file>"; trang 2.4 không hiện dòng Lý do, như bản thiết kế. Bảng phiếu bắt buộc có lý do mà CN-18 không có ô lý do; Đơn vị đề nghị đã cho biết lô từ đâu.
8. I8: ô Đơn vị đề nghị nằm trên vùng tải file như bản thiết kế, giá trị gửi lúc bấm Gửi, tối đa 150 ký tự. "Để lọc" của CN-18 là ô lọc "Đơn vị đề nghị" ở Tất cả phiếu (chứa chuỗi, không phân biệt hoa thường), hiện khi chọn loại Mở tài khoản theo lô.
9. I9: màn Tạo phiếu chặn phiếu lẻ cho CCCD đang nằm trong phiếu lô chưa xử lý xong: `customer-check` trả `IN_BATCH`, gửi phiếu thì 409. Không chặn thì lúc duyệt lô dòng đó hỏng và cả phiếu lô bị trả về; QT-13 chặn giữa 2 lô, đây là cùng ý theo chiều phiếu lẻ.
10. I10: lô chưa gửi chỉ người tải lên xem được; lô đã gửi thì mọi Giao dịch viên, Kiểm soát viên xem được lô, danh sách khách, file gốc, như xem phiếu và giấy tờ (QT-04, QT-10). File lỗi chỉ người tải lên tải được.
11. I11: màn 3.11 không có Tabs trong trang (menu đã có 2 mục) và không có notification toàn app khi kiểm tra xong: mã lô giữ trên URL `?lo=`, câu đổi thành "chạy nền, có thể rời trang và mở lại đường dẫn này". Không có danh sách lô đã tải, không xóa lô chưa gửi. Kiểm tra 1.000 dòng chỉ vài giây; notification toàn app cần một vòng hỏi chạy ở Layout cho mọi màn; lô bỏ dở không khóa gì (I1).
12. I12: mail tổng kết cho người tạo có mã phiếu, tên file, đơn vị đề nghị, số tài khoản đã tạo theo loại; không đính kèm danh sách khách (xem ở trang 2.4), để họ tên, số tài khoản của nhiều khách không đi ra khỏi hệ thống qua mail.

## 18. Kỹ thuật đã chốt (12/12/2026)

Phiên bản kiểm trên Maven Central, trang thay đổi của Apache POI và mã nguồn chính thức ngày 12/12/2026.

1. IT1: Apache POI `poi-ooxml` 5.5.1, dùng chung với spec `report`; ghim `commons-codec` 1.20.0 bằng thuộc tính `commons-codec.version` vì Spring Boot 3.5.16 quản lý 1.18.0 mà POI 5.5.1 khai báo 1.20.0 (đổi bản cho cả app nên chạy lại toàn bộ test). Không dùng 6.0.0 (22/10/2026): Java tối thiểu lên 17, bỏ một số hàm cũ, `DataFormatter` đổi cách đọc ô công thức. `log4j-api` mà POI dùng đã được `spring-boot-starter-logging` chuyển sang SLF4J, không thêm gì.
2. IT2: `@EnableAsync`, pool `importCheckExecutor` 2 luồng, hàng đợi 50, đúng chữ `@Async` của CN-18; đặt `spring.task.execution.mode: force` để vẫn có executor mặc định (mục 6.3); lô kẹt Đang kiểm tra lúc khởi động chuyển `FAILED` (mục 6.5). Không dùng job `@Scheduled` lấy lô ra kiểm.
3. IT3: ghi dòng bằng `SqlSessionTemplate` riêng với `ExecutorType.BATCH`, khối 100 dòng, mỗi khối 1 transaction: nhiều câu INSERT 1 dòng đi trong ít lượt, không cần `<foreach>`.
4. IT4: danh sách truyền vào SQL bằng mảng Postgres, `= ANY(#{cccds, typeHandler=org.apache.ibatis.type.ArrayTypeHandler})`: 1 tham số dù 1.000 phần tử, không cần `<foreach>`.
5. IT5: tạo cả lô bằng `INSERT ... SELECT` đọc `import_batch_row`, mỗi module ghi bảng của mình (`customer`, `account`): 4–5 câu lệnh thay vì vài nghìn, transaction và khóa phiếu giữ ngắn.
6. IT6: không sửa BPMN; API duyệt nhận ra quy trình đang ở `revise` thì tự đổi phiếu sang Bị từ chối, ghi lịch sử, outbox `TICKET_REJECTED` (mục 8.2). BPMN đã có đủ nhánh của phiếu lô và test.
7. IT7: phiếu lô được duyệt ghi sự kiện `TICKET_BATCH_APPROVED`; từ chối, trả về dùng `TICKET_REJECTED` có sẵn.
8. IT8: file mẫu tạo bằng code mỗi lần tải (tiêu đề dùng chung hằng số với phần kiểm tra, bảng mã loại tài khoản luôn mới); file lỗi dựng từ file gốc trên Storage vì V4 lưu ô sai là rỗng.
9. IT9: kiểm từng dòng bằng Bean Validation của `NewCustomerRequest`, để luật của màn Tạo phiếu và của import là một.

## 19. Chỗ khác bản thiết kế, file chức năng, spec phiếu

Làm theo file này. Hai điểm khác file chức năng (5, 8) đã sửa ở `docs/01-chuc-nang.md`.

1. Bản thiết kế 3.11 có Tabs Import, Export trong trang: bỏ (I11).
2. Bản thiết kế 3.11 ghi "xong sẽ có notification": đổi câu, giữ mã lô trên URL (I11).
3. Bản thiết kế 3.11 đặt ô Đơn vị đề nghị trước vùng tải file, CN-18 đặt ở bước Gửi: giữ chỗ của bản thiết kế, gửi giá trị lúc Gửi (I8).
4. Bản thiết kế 2.4 chưa có phần bỏ dòng, gửi lại của người tạo: thêm theo I6.
5. CN-18 bước 4 ghi "lô khác đang chờ duyệt", QT-13 ghi "lô khác chưa xử lý xong": tính cả phiếu Bị từ chối (I1).
6. `ticket.md` mục 8.1 ghi bước đổi trạng thái đứng trước bước `complete` để nhánh lỗi của phiếu lô đổi lại phiếu trong cùng transaction: với phiếu lô, file này ghi trạng thái sau `completeReview` (mục 8.2). Phiếu lẻ giữ thứ tự cũ.
7. Ghi chú trong bản thiết kế 3.11 còn nhắc Angular: bỏ, theo quyết định 11/12/2026.
8. CN-18 không nói tới lô kiểm tra hỏng giữa chừng: thêm trạng thái `FAILED` (mục 3.2).