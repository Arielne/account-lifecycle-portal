# Module xuất báo cáo

Spec cho module `report` (CN-19): màn 3.12 Xuất báo cáo, 3 báo cáo, file Excel bằng Apache POI, file PDF bằng JasperReports theo mẫu 3.14 với font tiếng Việt nhúng trong file, mỗi lần xuất ghi 1 dòng audit. Module chỉ đọc. Người dùng chốt ngày 12/12/2026: nghiệp vụ, giao diện ở mục 14; kỹ thuật ở mục 15. Điều kiện xong ở mục 13.

Đọc kèm: `docs/01-chuc-nang.md` CN-19, CN-26, QT-04, QT-05, QT-06; `docs/modules/ticket.md` mục 12 (audit); `docs/modules/importbatch.md` IT1 (bản POI dùng chung); bản thiết kế `BaoCaoExport` (3.12), `BaoCaoPDF` (3.14). Chỗ nào bản thiết kế khác file này thì làm theo file này (mục 16).

## 1. Làm và không làm

Làm:

- Màn 3.12 Xuất báo cáo ở `/bao-cao/export` (Giao dịch viên, Kiểm soát viên).
- 3 báo cáo: Danh sách tài khoản, Tài khoản ngủ đông, Phiếu đã duyệt; mỗi báo cáo xem trước 5 dòng đầu và số dòng, xuất Excel hoặc PDF.
- Mẫu PDF cho 3 báo cáo theo 3.14, chung phần đầu và chân trang; font Be Vietnam Pro nhúng trong PDF.
- Mỗi lần xuất ghi 1 dòng Audit log.

Không làm (CN-19): chạy nền, lưu lịch sử file, gửi báo cáo qua mail, hẹn giờ xuất.

## 2. File mới và file sửa

```
backend/src/main/java/io/github/arielne/alp/report/
│   ReportController, ReportService, ReportMapper + XML (chỉ SELECT);
│   AccountReportFilter, DormantReportFilter, ApprovedTicketReportFilter (DTO + Bean Validation);
│   ReportType (mã mẫu, tên file, cột), ReportRows (lớp dòng dữ liệu có getter);
│   ExcelReportWriter (POI), PdfReportRenderer (Jasper), ReportTemplates (biên dịch .jrxml lúc khởi động)
backend/src/main/resources/reports/       bc-tk-01.jrxml, bc-tk-02.jrxml, bc-pyc-01.jrxml, styles.jrtx
backend/src/main/resources/fonts/         BeVietnamPro-Regular.ttf, BeVietnamPro-Bold.ttf, OFL.txt, fonts.xml
backend/src/main/resources/jasperreports_extension.properties   khai báo font cho Jasper
backend/src/main/java/io/github/arielne/alp/auth/SecurityConfig.java   luật cho /api/reports/**
frontend/src/
├── pages/report/         màn 3.12
├── pages/audit/          nhãn REPORT, EXPORT
└── router.tsx            /bao-cao/export thay ComingSoonPage
```

- `report` chỉ đọc: Mapper JOIN `account`, `customer`, `account_type`, `branch`, `ticket`, `employee`, `account_status_history`, `import_batch`; không INSERT, UPDATE, DELETE; không gọi Service của module nghiệp vụ nào, chỉ `common` và `auth` (người đang đăng nhập). Không module nào gọi `report`.
- Danh sách chi nhánh, loại tài khoản cho bộ lọc: React gọi GET `/api/branches`, `/api/account-types` có sẵn (đã mở cho `MAKER`, `CHECKER`). Người duyệt: API riêng của `report` (mục 4).
- Thư viện thêm (đều có trong danh sách công nghệ, bản ở mục 15): Apache POI `poi-ooxml`; JasperReports `jasperreports`, `jasperreports-pdf`, `jasperreports-jdt`; OpenPDF.

## 3. Database

Không thêm bảng, không thêm script. Dữ liệu có sẵn đủ cho 3 báo cáo:

- "Ngủ đông từ" là `changed_at` của dòng `account_status_history` mới nhất có `to_status = 'DORMANT'` (job Ngủ đông ghi bảng này, `ticket.md` mục 3.3, procedure ở V18). Tài khoản chuyển Ngủ đông trước khi có bảng này (không có dòng lịch sử) thì ô trống, và không ra khi lọc theo khoảng ngày chuyển ngủ đông.
- `account.opened_at` là kiểu `date`, so thẳng với ngày lọc. `ticket.reviewed_at`, `account_status_history.changed_at` là `timestamptz`: lọc theo ngày giờ Việt Nam (từ 00:00 ngày đầu tới trước 00:00 ngày sau ngày cuối). Ngày lọc ngoài năm 1900–2100 thì 400 (spec admin mục 3).
- Đo trên dữ liệu demo nếu thấy chậm thì thêm index bằng script mới; hiện chưa cần.

## 4. API

Mọi đường dẫn `/api/reports/**` thuộc `report`; `MAKER`, `CHECKER` dùng được; `ADMIN` luôn nhận 403.

| Method | Đường dẫn | Role | CN | Làm gì |
| --- | --- | --- | --- | --- |
| GET | `/api/reports/reviewers` | MAKER, CHECKER | CN-19 | Người đã từng duyệt phiếu (Đã duyệt, Hoàn tất): `id`, `fullName`, `branchName`, cho bộ lọc Người duyệt; không gọi KeyCloak |
| POST | `/api/reports/accounts/preview` | MAKER, CHECKER | CN-19 | Thân là bộ lọc (mục 5.1); trả `{ rows, total }`, `rows` là 5 dòng đầu |
| POST | `/api/reports/accounts/export?format=XLSX\|PDF` | MAKER, CHECKER | CN-19, CN-26 | Thân là bộ lọc; trả file (mục 6); audit `EXPORT` |
| POST | `/api/reports/dormant-accounts/preview` | MAKER, CHECKER | CN-19 | Như trên, bộ lọc mục 5.2 |
| POST | `/api/reports/dormant-accounts/export?format=XLSX\|PDF` | MAKER, CHECKER | CN-19, CN-26 | Như trên |
| POST | `/api/reports/approved-tickets/preview` | MAKER, CHECKER | CN-19 | Như trên, bộ lọc mục 5.3 |
| POST | `/api/reports/approved-tickets/export?format=XLSX\|PDF` | MAKER, CHECKER | CN-19, CN-26 | Như trên |

Mã lỗi, theo dạng lỗi chung ở spec admin mục 3:

| Mã | Khi nào | `message` |
| --- | --- | --- |
| 400 | Sai Bean Validation (ngày bắt đầu sau ngày kết thúc, thiếu khoảng ngày duyệt, trạng thái hay loại phiếu lạ, `format` lạ); PDF quá 2.000 dòng; Excel quá 50.000 dòng (R1) | `fieldErrors`; "Báo cáo có 2.345 dòng. PDF tối đa 2.000 dòng, hãy chọn Excel hoặc thu hẹp bộ lọc" |
| 401 | Chưa đăng nhập | |
| 403 | `ADMIN`, người chưa có role | |

- Bộ lọc gửi trong thân request (POST) vì có danh sách trạng thái; trình duyệt nhận file qua axios dạng blob (mục 8), như bản thiết kế.
- `SecurityConfig` thêm `/api/reports/**` cho `MAKER`, `CHECKER`, đặt trước luật chung `/api/**` (luật đó cho cả `ADMIN`).
- Id chi nhánh, loại tài khoản, người duyệt không có thì báo cáo không có dòng nào, không báo lỗi.

## 5. Ba báo cáo

Xem chi nhánh nào cũng được (QT-04: xem tài khoản và phiếu được mọi chi nhánh); bộ lọc Chi nhánh mặc định là chi nhánh của người xuất, có lựa chọn "Tất cả chi nhánh". Không báo cáo nào có điện thoại, email; CCCD chỉ ở báo cáo 1, đã che theo QT-05 (`PersonalDataMasker`, dạng `0790****1234`).

### 5.1 Danh sách tài khoản (mẫu BC-TK-01)

- Lọc: `statuses` (chọn nhiều; bỏ trống là mọi trạng thái), `branchId` (bỏ trống là mọi chi nhánh), `openedFrom`, `openedTo` (ngày mở; có lọc thì tài khoản Chờ mở, chưa có ngày mở, không ra), `groupBy` `STATUS` hoặc `BRANCH`.
- Xếp: theo nhóm (trạng thái theo thứ tự Chờ mở, Hoạt động, Phong tỏa, Ngủ đông, Đã đóng; chi nhánh theo tên), rồi theo số tài khoản.
- Cột PDF (theo 3.14): STT, Số tài khoản, Chủ tài khoản, CCCD, Loại tài khoản, Ngày mở; đầu mỗi nhóm "Trạng thái: Hoạt động · 689 tài khoản" (hoặc "Chi nhánh: Tân Phú · 120 tài khoản"); cuối báo cáo "Tổng 724 · Hoạt động 689 · Phong tỏa 35".
- Cột Excel: Số tài khoản, Chủ tài khoản, CCCD, Loại tài khoản, Trạng thái, Chi nhánh, Ngày mở.
- Xem trước (theo bản thiết kế): Số tài khoản, Chủ tài khoản, Loại, Trạng thái, Ngày mở.

### 5.2 Tài khoản ngủ đông (mẫu BC-TK-02)

- Lọc: `branchId`, `accountTypeId`, `dormantFrom`, `dormantTo` (ngày chuyển Ngủ đông). Chỉ tài khoản đang ở trạng thái Ngủ đông.
- Xếp: Ngủ đông từ (cũ trước), rồi số tài khoản.
- Cột PDF và Excel: STT (chỉ PDF), Số tài khoản, Chủ tài khoản, Loại tài khoản, Chi nhánh, Giao dịch gần nhất, Ngủ đông từ; cuối báo cáo "Tổng N tài khoản" (R4).
- Xem trước: Số tài khoản, Chủ tài khoản, Loại, Giao dịch gần nhất, Ngủ đông từ.

### 5.3 Phiếu đã duyệt (mẫu BC-PYC-01)

- Lọc: `reviewedFrom`, `reviewedTo` (bắt buộc; màn đặt sẵn 30 ngày gần nhất), `type` (5 loại phiếu, kể cả phiếu lô), `reviewerId`. Gồm phiếu Đã duyệt và Hoàn tất (R2); phiếu do hệ thống trả về không tính vì đang Bị từ chối.
- Xếp: Duyệt lúc (cũ trước).
- Cột PDF và Excel: STT (chỉ PDF), Mã phiếu, Loại phiếu, Tài khoản (phiếu lô ghi "Theo lô · 186 tài khoản"), Chi nhánh, Người tạo, Người duyệt, Duyệt lúc; cuối báo cáo "Tổng N phiếu" (R4).
- Xem trước: Mã phiếu, Loại phiếu, Tài khoản, Người tạo, Người duyệt, Duyệt lúc.

## 6. Xem trước và xuất file

- Xem trước: cùng câu SELECT với `LIMIT 5`, kèm 1 câu `COUNT(*)`. "Ước tính N dòng" là số đếm lúc xem; lúc xuất đếm lại.
- Xuất: đếm trước; quá giới hạn thì 400, không đọc dữ liệu. Đọc mọi dòng theo thứ tự ở mục 5, tạo file trong bộ nhớ, trả về trong cùng request (CN-19: không chạy nền).
- Header trả về: `Content-Type` của xlsx hoặc `application/pdf`; `Content-Disposition: attachment` với tên file có `filename*` UTF-8; `X-Content-Type-Options: nosniff`; `Cache-Control: no-store`.
- Tên file theo bản thiết kế: `tai-khoan_TanPhu_19102026`, `tai-khoan-ngu-dong_19102026`, `phieu-da-duyet_19102026`, đuôi `.xlsx` hoặc `.pdf`. Phần chi nhánh là tên chi nhánh bỏ dấu, bỏ khoảng trắng; "Tất cả chi nhánh" thì bỏ phần này. Ngày là ngày xuất theo giờ Việt Nam.

### 6.1 Excel

- `SXSSFWorkbook` (chỉ giữ 100 dòng trong bộ nhớ, phần đã ghi đẩy ra file tạm), 1 sheet, dòng 1 là tiêu đề cột, sau đó là dữ liệu (ghi chú của bản thiết kế 3.14: Excel chỉ có dòng tiêu đề và dữ liệu). Xóa file tạm của POI sau khi ghi xong.
- Tiêu đề in đậm, cố định dòng 1, có bộ lọc của Excel; độ rộng cột đặt sẵn (không tự đo, vì tự đo chậm và cần font trên máy chủ).
- Ngày là ô kiểu ngày `dd/mm/yyyy`, Duyệt lúc `dd/mm/yyyy hh:mm`; số tài khoản, CCCD đã che là ô chữ để không mất số 0.

### 6.2 PDF

- Mỗi báo cáo 1 file `.jrxml` (định dạng của JasperReports 7). Kiểu chữ, màu dùng chung file `styles.jrtx`; phần đầu và chân trang giống nhau ở 3 file (chép lại, vì ngắn).
- Theo 3.14: khổ A4 dọc; dải tiêu đề chỉ ở trang 1 ("NGÂN HÀNG DEMO", "Admin Portal · dữ liệu giả lập", bên phải "Mẫu: BC-TK-01" và "Xuất lúc"); tên báo cáo và dòng phụ ("Nhóm theo trạng thái"); khung tham số lọc (`$P{chiNhanh}`, `$P{trangThai}`, `$P{tuNgay}`, `$P{denNgay}`); dòng tiêu đề cột lặp ở mọi trang; đầu nhóm; dòng tổng ở trang cuối.
- Chân trang: "Người xuất: <họ tên> · <role> · <chi nhánh>" và "Trang 1 / 27" (tổng số trang tính lúc in xong, `evaluationTime="Report"`). Trang chưa phải trang cuối có thêm "Còn tiếp ở trang sau…": đặt trong `pageFooter`, còn `lastPageFooter` không có câu này.
- Dòng tổng không vừa trang dữ liệu cuối thì sang trang mới; trang đó vẫn có chân trang (`summaryWithPageHeaderAndFooter="true"`), trang trước có "Còn tiếp ở trang sau…".
- Độ rộng cột đo theo Be Vietnam Pro 9pt (chữ số rộng hẹp khác nhau), vừa giá trị dài nhất trên 1 dòng: STT "2000", số tài khoản 10 chữ số, CCCD đã che, ngày `dd/mm/yyyy`, mã phiếu `PYC-2026-9999`. Các ô này không xuống dòng, trừ Tài khoản của BC-PYC-01 (phiếu lô ghi "Theo lô · 186 tài khoản"). Duyệt lúc xuống dòng ở dấu cách (ngày trên, giờ dưới); cột tên, loại, chi nhánh được xuống dòng.
- Dòng tổng cuối báo cáo tính sẵn ở Java rồi truyền vào làm tham số.
- Dữ liệu truyền bằng `JRBeanCollectionDataSource` gồm các lớp có getter (Lombok `@Getter`): nguồn dữ liệu bean của Jasper đọc trường theo getter.
- 3 mẫu biên dịch 1 lần lúc khởi động, giữ trong bộ nhớ (RT3); mẫu hỏng thì app không khởi động được.
- PDF tối đa 2.000 dòng (CN-19). Báo cáo 0 dòng vẫn xuất được: có tiêu đề cột và dòng tổng 0, không có dải đầu nhóm.

## 7. Font tiếng Việt trong PDF

- Be Vietnam Pro, bản Regular và Bold, lấy từ kho `google/fonts` (giấy phép SIL Open Font License 1.1, có bộ chữ tiếng Việt); để kèm `OFL.txt` cạnh file font (RT4).
- Khai báo bằng font extension của Jasper: `jasperreports_extension.properties` đăng ký file `fonts.xml` (cùng 2 khóa mà module `jasperreports-fonts` chính thức dùng: `net.sf.jasperreports.extension.registry.factory.simple.font.families` và `net.sf.jasperreports.extension.simple.font.families.<tên>`). `fonts.xml` khai họ font "Be Vietnam Pro" với file thường, file đậm, `pdfEncoding` `Identity-H`, `pdfEmbedded` true, để PDF mang theo font và hiện đúng dấu trên máy không cài font.
- Mọi chữ trong `.jrxml` dùng `fontName="Be Vietnam Pro"` (R5).
- Image chạy backend (`eclipse-temurin` 21 JRE Alpine) đã cài `fontconfig` và `ttf-dejavu` (đọc trong Dockerfile chính thức của image), nên phần đo chữ của Java chạy được khi không có màn hình; font của báo cáo nằm trong jar, không phụ thuộc font của máy.

## 8. Màn 3.12 Xuất báo cáo

- Route `/bao-cao/export` (`MAKER`, `CHECKER`): `pages/report/ExportPage` thay `ComingSoonPage`. Không có Tabs trong trang (menu "Báo cáo & Import" đã có 2 mục).
- 3 thẻ chọn loại báo cáo (Radio dạng thẻ), dưới là Form lọc của loại đang chọn:
  - Danh sách tài khoản: Trạng thái (Select nhiều), Chi nhánh (mặc định chi nhánh của mình), Ngày mở (RangePicker), Nhóm theo (Trạng thái | Chi nhánh).
  - Tài khoản ngủ đông: Chi nhánh, Loại tài khoản, Chuyển ngủ đông trong khoảng.
  - Phiếu đã duyệt: Duyệt trong khoảng (bắt buộc, mặc định 30 ngày gần nhất), Loại phiếu, Người duyệt.
- Định dạng: Excel (.xlsx) | PDF, kèm chữ "PDF tối đa 2.000 dòng; nhiều hơn thì chọn Excel."
- Xem trước: bảng 5 dòng đầu và "5 dòng đầu · ước tính N dòng" (từ 5 dòng trở xuống chỉ "Ước tính N dòng", 0 dòng thì "Không có dòng nào"); tự tải lại khi đổi bộ lọc, đợi 0,4 giây sau lần đổi cuối (R6); Form chưa hợp lệ thì chưa gọi.
- Chọn PDF mà số dòng trên 2.000: nút Xuất khóa, Alert nhắc chọn Excel. Quá 50.000 dòng thì khóa cả Excel.
- Nút "Xuất báo cáo": đang chạy thì quay vòng, chữ "Đang tạo file…"; xong thì lưu file bằng link tạm từ blob, `message.success` "Đã tải <tên file>". Bấm đúp chỉ tải một file. Lỗi: đọc blob lỗi ra JSON để hiện `message` của backend.
- Chữ nhỏ cuối thẻ: "Mỗi lần xuất ghi 1 dòng vào Audit log."

## 9. Audit log

| `object_type` | Nhãn đối tượng | `action` và nhãn |
| --- | --- | --- |
| `REPORT` | Báo cáo | `EXPORT` Xuất báo cáo |

- `@Audited(action = "EXPORT", objectType = "REPORT")` ở hàm xuất; `object_id` là mã mẫu (`BC-TK-01`, `BC-TK-02`, `BC-PYC-01`); mô tả "Danh sách tài khoản · PDF · 724 dòng · Tân Phú · Hoạt động, Phong tỏa · mở 01/10/2026–19/10/2026".
- Xem trước không ghi (chỉ đọc, chưa xuất). Xuất bị 400 không ghi (AuditAspect chỉ ghi khi hàm chạy xong).
- Dòng audit ghi trước khi file tới trình duyệt: người dùng hủy tải giữa chừng thì vẫn có dòng; chấp nhận.
- Nhãn đã có trong `pages/audit/auditLabels.ts` từ PR import (mục 12).

## 10. Bảo vệ dữ liệu

- QT-06: xem trước, Excel, PDF đều không có điện thoại, email; CCCD đã che theo QT-05.
- Báo cáo tải về là file người dùng giữ trên máy: dòng audit cho biết ai xuất gì, lúc nào, lọc ra sao.
- Log không ghi nội dung dòng; chỉ ghi loại báo cáo, định dạng, số dòng.

## 11. Thứ tự làm và test

Thứ tự trong mỗi Pull Request: backend và test backend trước, giao diện sau.

Backend, test nhanh (`*Test`):

1. Mỗi API ở mục 4: chưa đăng nhập → 401; `ADMIN` → 403; người chưa có role → 403; `MAKER`, `CHECKER` → 200 (QT-07).
2. Bean Validation: ngày bắt đầu sau ngày kết thúc → 400; Phiếu đã duyệt thiếu khoảng ngày → 400; `format=DOCX` → 400; trạng thái lạ → 400.
3. Giới hạn: PDF 2.001 dòng → 400 với câu nhắc chọn Excel; PDF 2.000 dòng qua; Excel 50.001 dòng → 400 (R1).
4. Tên file: có chi nhánh ra `tai-khoan_TanPhu_19102026.xlsx`; "Tất cả chi nhánh" bỏ phần chi nhánh; ngày lấy theo giờ Việt Nam (23:30 ngày 18 giờ UTC ra ngày 19).
5. File Excel: dòng tiêu đề đúng cột của mục 5; ô ngày là kiểu ngày; CCCD đã che; không có cột điện thoại, email (QT-06).
6. Mô tả audit đúng dạng ở mục 9.

Backend, test chậm (`*IT`, Testcontainers Postgres có dữ liệu mẫu):

7. Danh sách tài khoản: lọc nhiều trạng thái, chi nhánh, khoảng ngày mở (tài khoản Chờ mở không ra khi lọc ngày mở); nhóm theo trạng thái xếp đúng thứ tự.
8. Ngủ đông: "Ngủ đông từ" lấy dòng lịch sử mới nhất; tài khoản không có dòng lịch sử thì ô trống và không ra khi lọc khoảng ngày.
9. Phiếu đã duyệt: có phiếu Đã duyệt và Hoàn tất, không có phiếu Chờ duyệt, Bị từ chối, Đã hủy; lọc người duyệt, loại phiếu (kể cả phiếu lô); khoảng ngày theo giờ Việt Nam ở 2 đầu.
10. Xem trước trả 5 dòng và đúng tổng số dòng.
11. Khởi động app biên dịch đủ 3 mẫu (bắt lỗi mẫu và lỗi lệch bản thư viện, RT2).
12. Xuất PDF 60 dòng: file bắt đầu bằng `%PDF`; đọc lại bằng OpenPDF thấy font Be Vietnam Pro được nhúng, có chữ "Hoạt động", "Trang 1 / 2"; xuất Excel đọc lại bằng POI thấy đủ dòng. Thêm test nhanh vẽ thẳng 3 mẫu: giá trị rộng nhất (chữ số 0 và 4, mã phiếu, STT 2000) đọc lại còn nguyên; dòng tổng sang trang riêng vẫn có chân trang. Khoảng ngày không có dữ liệu: cả 3 báo cáo xem trước 0 dòng, xuất Excel chỉ có dòng tiêu đề, xuất PDF 1 trang với dòng tổng 0; bỏ trống mọi ô lọc là không lọc.
13. Mỗi lần xuất thêm đúng 1 dòng audit `EXPORT`, `REPORT`; xem trước và xuất bị 400 không thêm dòng nào. Cả 3 báo cáo xuất được khi chạy ngoài transaction của test, như khi chạy thật.

Frontend (Vitest + React Testing Library):

14. Đổi loại báo cáo thì đổi Form lọc; Phiếu đã duyệt thiếu khoảng ngày thì không gọi xem trước; từ 5 dòng trở xuống thì không ghi "5 dòng đầu"; chọn PDF khi trên 2.000 dòng thì nút Xuất khóa kèm cảnh báo; xuất thì nút hiện "Đang tạo file…", xong hiện tên file; lỗi hiện câu của backend.

Kiểm tay:

15. Chạy backend trong Docker (image JRE Alpine), xuất PDF cả 3 báo cáo: chữ có dấu hiện đúng, mở được trên máy không cài Be Vietnam Pro. Test IT chạy trên JDK của máy nên không thay được bước này.

## 12. Nhánh và Pull Request

Cả báo cáo nằm trong 1 Pull Request, mở sau PR import vì dùng POI của PR đó (chốt 14/12/2026): API xem trước, xuất Excel và PDF cho 3 báo cáo, JasperReports, OpenPDF, font, 3 mẫu `.jrxml`, API người duyệt, audit, `SecurityConfig`; màn 3.12; kiểm tay PDF trong Docker.

- Nhãn `REPORT`, `EXPORT` của màn Audit log đã thêm ở PR import, cùng lúc sửa bộ lọc Hành động.

## 13. Xong khi

- Lan (Giao dịch viên, Tân Phú) xuất Danh sách tài khoản của Tân Phú, nhóm theo trạng thái, dạng PDF: file `tai-khoan_TanPhu_<ngày>.pdf` có dải tiêu đề ở trang 1, tiêu đề cột ở mọi trang, đầu nhóm, "Trang x / y", dòng tổng; chữ có dấu đúng. Xuất Excel cùng bộ lọc ra cùng số dòng.
- Khoa (Kiểm soát viên) xuất Phiếu đã duyệt trong tháng, có cả phiếu lô.
- Bộ lọc ra hơn 2.000 dòng thì không xuất được PDF, màn nhắc chọn Excel.
- Phúc (Admin) không thấy menu Xuất báo cáo, gõ thẳng URL ra trang 403, gọi API ra 403.
- Màn Audit log có 1 dòng cho mỗi lần xuất, mô tả đủ loại báo cáo, định dạng, số dòng, bộ lọc.
- Backend chạy trong Docker xuất PDF đúng chữ có dấu.
- `mvnw verify` và `npm test` xanh trên máy và trên GitHub Actions.

## 14. Đã chốt (12/12/2026)

Nghiệp vụ và giao diện, người dùng chốt; đã ghi vào `docs/01-chuc-nang.md` (CN-19, mục 7).

1. R1: Excel tối đa 50.000 dòng; quá thì 400, màn khóa nút Xuất và nhắc thu hẹp bộ lọc. CN-19 chỉ ghi giới hạn của PDF; file tạo trong bộ nhớ trong 1 request (không chạy nền), nên cần một trần để 1 lần xuất không chiếm hết bộ nhớ và kết nối.
2. R2: báo cáo Phiếu đã duyệt gồm phiếu Đã duyệt và Hoàn tất (Hoàn tất là đã duyệt và đã gửi mail), mọi chi nhánh, có cột Chi nhánh; khoảng ngày duyệt bắt buộc, màn đặt sẵn 30 ngày gần nhất. Người đọc báo cáo cần mọi phiếu đã được duyệt dù mail đã đi hay chưa; QT-04 cho xem phiếu mọi chi nhánh.
3. R3: cột của từng báo cáo theo mục 5; CCCD chỉ ở Danh sách tài khoản và đã che; không báo cáo nào có điện thoại, email; Excel có thêm cột Trạng thái, Chi nhánh thay cho phần đầu nhóm của PDF. QT-06 không cho đưa bản đầy đủ ra khi chỉ để xem.
4. R4: mẫu PDF BC-TK-02 (Tài khoản ngủ đông), BC-PYC-01 (Phiếu đã duyệt) chung phần đầu, chân trang với BC-TK-01, không chia nhóm, cuối báo cáo có dòng tổng. Bản thiết kế chỉ vẽ BC-TK-01 và chỉ yêu cầu 3 loại giữ chung phần đầu, chân trang; CN-19 chỉ nói nhóm cho Danh sách tài khoản.
5. R5: PDF chỉ dùng Be Vietnam Pro (thường, đậm) cho mọi chữ, kể cả số tài khoản, mã phiếu: 1 họ font thì ít file phải nhúng và quản lý giấy phép, file PDF nhỏ hơn. Không nhúng JetBrains Mono như bản thiết kế 3.14.
6. R6: xem trước tự tải lại khi đổi bộ lọc, đợi 0,4 giây sau lần đổi cuối, không có nút "Xem trước": bảng chỉ 5 dòng và 1 câu đếm, người dùng thấy ngay bộ lọc ra bao nhiêu dòng trước khi chọn PDF hay Excel.

## 15. Kỹ thuật đã chốt (12/12/2026)

Phiên bản và phụ thuộc kiểm trên Maven Central, change log và mã nguồn chính thức của JasperReports, Spring Boot ngày 12/12/2026.

1. RT1: Apache POI theo IT1 của `docs/modules/importbatch.md`; Excel ghi bằng `SXSSFWorkbook`, giữ ít dòng trong bộ nhớ khi file lớn.
2. RT2: JasperReports 7.0.8 (07/07/2026). Spring Boot 3.5.16 quản lý Jackson 2.21.4 cho cả app, nên Jasper chạy với Jackson 2.21.4 dù khai báo bản nào: 7.0.8 khai báo Jackson 2.18.8 (chạy trên bản mới hơn bản nó được build), còn 7.1.0, 7.1.1 khai báo 2.22.x (chạy trên bản cũ hơn, có thể thiếu hàm). Phần 7.1.x thêm báo cáo này không cần. Test IT số 11, 12 bắt lỗi lệch bản.
3. RT3: biên dịch mẫu `.jrxml` lúc khởi động bằng `jasperreports-jdt` (trình biên dịch Eclipse ECJ 3.21.0), giữ kết quả trong bộ nhớ. Image chạy backend là JRE, không có `javac`; `JasperCompileManager` thử JDT trước rồi mới tới `javac` của JDK. Không biên dịch sẵn lúc build bằng `jasperreports-maven-plugin`.
4. RT4: `jasperreports-pdf` loại trừ OpenPDF bản riêng của Jaspersoft (`1.3.43.jaspersoft.2`, không có trên Maven Central), khai báo `com.github.librepdf:openpdf:1.3.43` từ Maven Central. Change log 7.0.8 ghi Jasper chạy được với OpenPDF 1.3.43 gốc; bản của Jaspersoft chỉ cần cho phần gắn thẻ PDF/UA, báo cáo này không dùng. Pom chỉ lấy thư viện từ Maven Central.
5. RT5: Be Vietnam Pro Regular và Bold khai bằng font extension tự viết (mục 7), không dùng `jasperreports-fonts` (DejaVu, khoảng 4,9 MB, khác font bản thiết kế).

## 16. Chỗ khác bản thiết kế, file chức năng

Làm theo file này. Điểm khác file chức năng (5) đã sửa ở `docs/01-chuc-nang.md`.

1. Bản thiết kế 3.14 che CCCD dạng `079******214`; file này che theo QT-05 (`0790****1234`), giống mọi màn khác.
2. Bản thiết kế 3.12, 3.14 còn ghi "(Angular)" ở tên bảng vẽ: làm bằng React theo quyết định 11/12/2026.
3. Bản thiết kế 3.12 có Tabs Import, Export trong trang: bỏ, menu đã có 2 mục.
4. Bản thiết kế 3.14 dùng thêm JetBrains Mono: theo R5; độ rộng cột của 3 mẫu đo theo Be Vietnam Pro (mục 6.2).
5. CN-19 chưa có giới hạn số dòng của Excel: theo R1.
6. Bản thiết kế chỉ vẽ mẫu PDF cho Danh sách tài khoản: 2 mẫu còn lại theo R4.