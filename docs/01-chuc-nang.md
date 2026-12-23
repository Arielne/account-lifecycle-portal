# Danh sách chức năng

Tài liệu này ghi ai làm được gì trong Account Lifecycle Portal, có những màn hình nào và những quy tắc phải giữ. Sơ đồ Use Case và ERD vẽ dựa trên file này; code và test cũng đối chiếu với nó.

Nguồn: phiếu chốt đề tài, tài liệu thiết kế phần đăng nhập, bản thiết kế giao diện. Số màn (ví dụ 3.9) là số màn trong bản thiết kế giao diện.

Dùng file này để:

- Vẽ Use Case: mỗi vai trò ở mục 1 là một actor, mỗi chức năng `CN-xx` ở mục 4 là một use case.
- Vẽ ERD: mỗi đối tượng ở mục 2 là một bảng (hoặc vài bảng); các trạng thái là cột trạng thái của bảng đó.
- Viết code: mỗi API và mỗi màn ghi rõ nó làm chức năng `CN-xx` nào.
- Viết test: mỗi quy tắc `QT-xx` ở mục 5 có ít nhất một test chứng minh quy tắc được giữ.
- Viết tài liệu Word: chương phân tích yêu cầu lấy nội dung từ đây.
- Giữ phạm vi: chức năng nào không có trong file thì không làm. Muốn thêm thì sửa file này trước.

## 1. Vai trò

| Vai trò | Role trong KeyCloak | Làm được | Không làm được |
| --- | --- | --- | --- |
| Giao dịch viên | `MAKER` | Tra cứu khách hàng, tài khoản; tạo phiếu, sửa và gửi lại phiếu bị từ chối, hủy phiếu của mình; import mở tài khoản theo lô; xuất báo cáo | Duyệt phiếu; quản trị danh mục, nhân viên |
| Kiểm soát viên | `CHECKER` | Tra cứu khách hàng, tài khoản; duyệt hoặc từ chối phiếu; xuất báo cáo | Tạo phiếu; duyệt phiếu do chính mình tạo |
| Admin | `ADMIN` | Quản lý danh mục Loại tài khoản và Chi nhánh; quản lý nhân viên (thêm, sửa, gán role, gán chi nhánh, khóa); xem Audit log | Xem hoặc thay đổi khách hàng, tài khoản, phiếu |
| Chờ cấp quyền | (chưa có role) | Đăng nhập được nhưng chỉ thấy trang "Tài khoản đang chờ cấp quyền" và nút Đăng xuất | Mọi chức năng khác |
| Hệ thống | (không đăng nhập) | Việc tự chạy: gửi mail sau khi duyệt, chuyển tài khoản sang Ngủ đông mỗi đêm, ghi Audit log | |

Ghi chú:

- Một nhân viên có thể giữ cả `MAKER` và `CHECKER` (tài khoản demo `anh.vd`). Menu là hợp các role, nhưng người đó vẫn không duyệt được phiếu do chính mình tạo.
- Admin chỉ gán được role Giao dịch viên hoặc Kiểm soát viên khi nhân viên đã có chi nhánh.
- Admin không giữ thêm role Giao dịch viên hoặc Kiểm soát viên, vì Admin không được xem khách hàng, tài khoản, phiếu. Gán role có Admin đi cùng 1 trong 2 role đó thì báo lỗi.
- Được thêm role thì nhân viên phải đăng nhập lại mới nhận quyền mới. Bị bỏ role thì phiên đang mở bị đẩy ra ở thao tác kế tiếp, để role vừa bỏ không còn dùng được.
- Không có nút đổi người dùng. Muốn đổi tài khoản thì đăng xuất rồi đăng nhập tài khoản khác.

## 2. Đối tượng nghiệp vụ

| Đối tượng | Ghi chú |
| --- | --- |
| Khách hàng | Chỉ khách hàng cá nhân, định danh bằng số CCCD/Căn cước 12 chữ số. Một CCCD là một khách hàng. Hồ sơ luôn đủ thông tin như màn Tạo phiếu (chỉ giới tính không bắt buộc), dù mở lẻ hay theo lô. |
| Tài khoản | Thuộc 1 khách hàng (chỉ 1 chủ), 1 loại tài khoản, 1 chi nhánh mở. Có 5 trạng thái (mục 2.1). Số tài khoản sinh bằng Sequence. Có ngày giao dịch gần nhất: ngoài đời do core banking cung cấp; trong bài lấy từ dữ liệu mẫu, tài khoản mới mở thì lấy ngày mở, tài khoản Ngủ đông được kích hoạt lại thì lấy ngày duyệt phiếu Kích hoạt lại (để số tháng không giao dịch đếm lại từ đầu). Ngoài 2 lúc đó app không cập nhật ngày này vì không có giao dịch tiền. |
| Phiếu yêu cầu | Mọi thay đổi trạng thái tài khoản do người làm đều đi qua phiếu. Mỗi phiếu chạy 1 quy trình Camunda. Mã phiếu dạng `PYC-2026-0001`, sinh bằng Sequence. |
| Giấy tờ đính kèm | File đính kèm phiếu, lưu ở Supabase Storage (bucket `giay-to`). |
| Lô import | 1 file Excel mở tài khoản theo lô. Lưu ở bảng `import_batch` (thông tin lô, đơn vị đề nghị) và `import_batch_row` (từng dòng, đánh dấu đã gửi mail). File gốc lưu ở bucket `import`. |
| Loại tài khoản | Danh mục. Mỗi loại có cài đặt "Chuyển ngủ đông sau (tháng không giao dịch)": tài khoản loại này không giao dịch quá số tháng đó thì job ban đêm chuyển sang Ngủ đông. Đây không phải thời hạn của tài khoản. |
| Chi nhánh | Danh mục. Nơi mở tài khoản và nơi nhân viên làm việc. |
| Nhân viên | Tài khoản đăng nhập và role nằm ở KeyCloak; hồ sơ và chi nhánh nằm ở Supabase, nối bằng `keycloak_id`. DB của app không giữ bản sao role. |
| Audit log | Nhật ký thao tác. Chỉ đọc, không sửa, không xóa. |

### 2.1 Trạng thái tài khoản

| Trạng thái | Mã | Nghĩa |
| --- | --- | --- |
| Chờ mở | `PENDING_OPEN` | Có phiếu Mở tài khoản đang chờ duyệt |
| Hoạt động | `ACTIVE` | Dùng bình thường |
| Phong tỏa | `BLOCKED` | Tạm khóa theo phiếu Phong tỏa |
| Ngủ đông | `DORMANT` | Hệ thống tự chuyển khi lâu không giao dịch |
| Đã đóng | `CLOSED` | Trạng thái cuối, chỉ xem, không mở lại được |

Các lần chuyển trạng thái hợp lệ:

| Từ | Sang | Khi nào |
| --- | --- | --- |
| (chưa có) | Chờ mở | Giao dịch viên gửi phiếu Mở tài khoản |
| Chờ mở | Hoạt động | Phiếu Mở tài khoản được duyệt |
| Chờ mở | Đã đóng | Người tạo hủy phiếu Mở tài khoản |
| (chưa có) | Hoạt động | Phiếu Mở tài khoản theo lô được duyệt (tài khoản tạo thẳng ở trạng thái Hoạt động) |
| Hoạt động | Phong tỏa | Phiếu Phong tỏa được duyệt |
| Phong tỏa | Hoạt động | Phiếu Gỡ phong tỏa được duyệt |
| Ngủ đông | Hoạt động | Phiếu Kích hoạt lại được duyệt |
| Hoạt động | Ngủ đông | Job ban đêm: không giao dịch quá số tháng "Chuyển ngủ đông sau" của loại tài khoản |
| Hoạt động, Phong tỏa, Ngủ đông | Đã đóng | Phiếu Đóng tài khoản được duyệt |

Tài khoản được sinh ra theo 2 cách:

- Mở từng tài khoản: tài khoản tạo ngay lúc gửi phiếu, ở trạng thái Chờ mở. Duyệt xong mới sang Hoạt động; người tạo hủy phiếu thì sang Đã đóng.
- Mở theo lô: lúc gửi phiếu chưa tạo tài khoản nào. Trong lúc chờ duyệt, dữ liệu nằm ở bảng `import_batch_row`, mỗi dòng đóng vai "chờ mở". Duyệt xong mới tạo cả lô, vào thẳng Hoạt động. Phiếu lô bị từ chối hoặc bị hủy thì không có tài khoản nào được tạo.

Phiếu lô không tạo trước tài khoản Chờ mở vì: lô bị hủy sẽ để lại hàng trăm tài khoản Đã đóng chưa từng dùng và đốt mất số tài khoản; dòng sai sửa ngay trong lô rồi gửi lại; "tạo hết hoặc không tạo gì" làm gọn trong 1 transaction lúc duyệt; Tổng quan không bị đếm thêm tài khoản của phiếu chưa duyệt.

Code dùng State pattern cho phần này: mỗi trạng thái là một lớp, tự biết được chuyển sang đâu. Lần chuyển nào không có trong bảng thì báo lỗi.

### 2.2 Loại phiếu

| Loại phiếu | Mã | Đối tượng | Giấy tờ cần có |
| --- | --- | --- | --- |
| Mở tài khoản | `MO_TAI_KHOAN` | Khách hàng mới, hoặc khách đã có hồ sơ (mở thêm tài khoản) | CCCD 2 mặt, đơn đề nghị mở tài khoản có chữ ký |
| Phong tỏa | `PHONG_TOA` | 1 tài khoản Hoạt động | Đơn đề nghị phong tỏa hoặc văn bản yêu cầu |
| Gỡ phong tỏa / Kích hoạt lại | `GO_PHONG_TOA` | 1 tài khoản Phong tỏa hoặc Ngủ đông | Đơn đề nghị gỡ phong tỏa, CCCD |
| Đóng tài khoản | `DONG_TAI_KHOAN` | 1 tài khoản Hoạt động, Phong tỏa hoặc Ngủ đông | Đơn đề nghị đóng tài khoản có chữ ký |
| Mở tài khoản theo lô | `MO_TK_THEO_LO` | Nhiều khách hàng mới từ 1 file Excel | (không cần, dữ liệu nằm trong file) |

Phiếu `GO_PHONG_TOA` hiện tên "Gỡ phong tỏa" khi tài khoản đang Phong tỏa, và "Kích hoạt lại" khi tài khoản đang Ngủ đông.

### 2.3 Trạng thái phiếu

| Trạng thái | Mã | Nghĩa |
| --- | --- | --- |
| Chờ duyệt | `PENDING_APPROVAL` | Đang ở bước kiểm soát viên |
| Bị từ chối | `REJECTED` | Trả về giao dịch viên sửa |
| Đã duyệt | `APPROVED` | Đã duyệt, hệ thống đang gửi mail |
| Hoàn tất | `COMPLETED` | Đã gửi mail (địa chỉ bị từ chối thì bỏ qua), phiếu đóng |
| Đã hủy | `CANCELLED` | Người tạo rút phiếu khi phiếu đang Chờ duyệt hoặc Bị từ chối |

Luồng quy trình: Giao dịch viên tạo phiếu → Kiểm soát viên duyệt → Hệ thống gửi mail → Hoàn tất. Nhánh từ chối: Kiểm soát viên từ chối → phiếu về Giao dịch viên sửa → gửi lại → Chờ duyệt.

## 3. Màn hình theo vai trò

| Màn | Route | Giao dịch viên | Kiểm soát viên | Admin |
| --- | --- | --- | --- | --- |
| 2.2 Tổng quan | `/` | Có | Có | Có |
| 3.6 Khách hàng, 3.7 Chi tiết khách hàng | `/khach-hang` | Có | Có | |
| 3.8 Tài khoản, 2.3 Chi tiết tài khoản | `/tai-khoan` | Có | Có | |
| 3.9 Tạo phiếu (cũng dùng để sửa và gửi lại phiếu bị từ chối) | `/phieu/tao-moi`, `/phieu/:id/sua` | Có | | |
| 3.10 Phiếu chờ duyệt | `/phieu/cho-duyet` | | Có | |
| 3.10 Tất cả phiếu, 2.4 Chi tiết phiếu | `/phieu` | Có | Có | |
| 3.2 Danh mục Loại tài khoản | `/danh-muc/loai-tai-khoan` | | | Có |
| 3.3 Danh mục Chi nhánh | `/danh-muc/chi-nhanh` | | | Có |
| 3.4 Nhân viên | `/nhan-vien` | | | Có |
| 3.11 Import Excel | `/bao-cao/import` | Có | | |
| 3.12 Xuất báo cáo | `/bao-cao/export` | Có | Có | |
| 3.5 Audit log | `/audit-log` | | | Có |

Màn dùng chung: 2.1 Layout (menu theo role, header có tên, chi nhánh, role và nút Đăng xuất), 3.1 Đăng nhập (trang của KeyCloak), 3.13 Trạng thái phụ (bảng rỗng, đang tải, 403, 404, 500, chờ cấp quyền), 3.14 Mẫu báo cáo PDF.

Ẩn menu chưa đủ: route trong React cũng chặn theo role, và backend chặn thêm một lần nữa. Gõ thẳng URL trái quyền thì ra trang 403.

Mọi màn, kể cả 3.11 Import Excel và 3.12 Xuất báo cáo, nằm trong một app React (quyết định ngày 11/12/2026 ở mục 7).

## 4. Chức năng chi tiết

Mã `CN-xx` dùng để nối với Use Case, API và test.

### 4.1 Đăng nhập và tài khoản người dùng

Phần này do KeyCloak làm, app không tự viết trang đăng nhập hay lưu mật khẩu.

| Mã | Chức năng | Ai | Ghi chú |
| --- | --- | --- | --- |
| CN-01 | Đăng nhập | Mọi người | Trang đăng nhập của KeyCloak. Backend giữ token trong session ở Redis, trình duyệt chỉ có cookie phiên. |
| CN-02 | Đăng xuất | Mọi người | Xóa session ở backend rồi đăng xuất luôn ở KeyCloak. Nút ở góc phải header, có trên mọi màn. |
| CN-03 | Đăng ký | Người chưa có tài khoản | Trang đăng ký của KeyCloak. Đăng ký xong ở trạng thái Chờ cấp quyền đến khi Admin gán role và chi nhánh. |
| CN-04 | Quên mật khẩu | Mọi người | KeyCloak gửi mail đặt lại mật khẩu qua Mailpit. Mật khẩu hash bằng Argon2 (mặc định của KeyCloak). |
| CN-05 | Xem trang chờ cấp quyền | Chờ cấp quyền | Hiện khi đăng nhập thành công nhưng chưa có role. Chỉ có nút Đăng xuất. Hệ thống gửi mail khi tài khoản được kích hoạt. |

### 4.2 Tổng quan

| Mã | Chức năng | Ai | Ghi chú |
| --- | --- | --- | --- |
| CN-06 | Xem tổng quan | Mọi role | Việc đang chờ người dùng nằm trên cùng. Kiểm soát viên: số phiếu đang chờ mình duyệt và số phiếu đã chờ quá 24 giờ (cách tính ở CN-14), nút "Duyệt từ phiếu cũ nhất" mở màn Chờ duyệt ở phiếu gửi sớm nhất; dưới là danh sách phiếu chờ, phiếu quá 24 giờ tô màu cảnh báo. Chỉ tính phiếu của chi nhánh mình, đã loại phiếu do mình tạo. Giao dịch viên: thẻ "Phiếu bị trả lại, cần sửa" (chỉ hiện khi có phiếu Bị từ chối; có lý do từ chối và nút "Sửa và gửi lại"; nhiều phiếu thì xếp dọc, bị từ chối sớm nhất ở trên); hàng "Tạo phiếu nhanh", mỗi ô một loại phiếu lẻ, bấm vào thì vào thẳng bước 2 của Tạo phiếu (CN-11), và ô "Mở theo lô từ Excel" mở màn Import (CN-18); khối "Phiếu của tôi" gồm phiếu đang chờ duyệt (kèm thời gian chờ, gửi sớm nhất ở trên) và phiếu xong gần đây (Đã duyệt hoặc Hoàn tất, duyệt gần nhất ở trên, không gồm phiếu Đã hủy). Admin: số nhân viên chờ cấp quyền và danh sách của họ, mỗi người có nút "Gán role" mở thẳng ô gán role của người đó ở màn Nhân viên (CN-22); số này đếm từ danh sách nhân viên như số ở mục menu Nhân viên, vì role chỉ lưu ở KeyCloak. Người giữ cả Giao dịch viên và Kiểm soát viên thấy các khối theo thứ tự: phiếu bị trả lại, phiếu chờ mình duyệt, Tạo phiếu nhanh, Phiếu của tôi. Giao dịch viên và Kiểm soát viên có thêm 1 hàng nhỏ cuối màn: số tài khoản theo 5 trạng thái, đếm tài khoản của mọi chi nhánh như màn Tài khoản, bấm một trạng thái thì mở danh sách Tài khoản đã lọc theo trạng thái đó. Mỗi danh sách trên màn hiện tối đa 5 dòng, tiêu đề vẫn ghi tổng số. Không có khối "Hoạt động gần đây" ở role nào. Số liệu tính bằng Function trong DB, trừ số nhân viên chờ cấp quyền. |

### 4.3 Khách hàng và tài khoản

| Mã | Chức năng | Ai | Ghi chú |
| --- | --- | --- | --- |
| CN-07 | Tra cứu khách hàng | Giao dịch viên, Kiểm soát viên | Xem được khách hàng của mọi chi nhánh. Tìm theo họ tên (gần đúng, gõ không dấu cũng được) hoặc theo số CCCD (đủ 12 số, khớp tuyệt đối). Bảng có phân trang; cột Tài khoản hiện mỗi tài khoản của khách bằng một Tag trạng thái. |
| CN-08 | Xem chi tiết khách hàng | Giao dịch viên, Kiểm soát viên | Thông tin khách (CCCD, điện thoại, email đã che từ backend), tab Tài khoản và tab Phiếu yêu cầu. Giao dịch viên có nút "Mở thêm tài khoản": sang Tạo phiếu với khách hàng đã điền sẵn. |
| CN-09 | Tra cứu tài khoản | Giao dịch viên, Kiểm soát viên | Xem được tài khoản của mọi chi nhánh. Tìm theo số tài khoản; lọc theo trạng thái (chọn nhiều), loại tài khoản, chi nhánh. Tài khoản đang có phiếu Chờ duyệt hoặc Bị từ chối có dấu hiệu riêng, Tooltip ghi mã phiếu. |
| CN-10 | Xem chi tiết tài khoản | Giao dịch viên, Kiểm soát viên | Thông tin tài khoản, lịch sử phiếu, Timeline vòng đời. Nút thao tác chỉ hiện với Giao dịch viên và đổi theo trạng thái (mục 2.1); bấm nút thì sang Tạo phiếu với loại phiếu và tài khoản đã điền sẵn. Tài khoản đang có phiếu Chờ duyệt hoặc Bị từ chối thì khóa mọi nút; muốn làm phiếu khác thì hủy phiếu cũ trước. Tài khoản Đã đóng không còn nút nào. |

### 4.4 Phiếu yêu cầu

| Mã | Chức năng | Ai | Ghi chú |
| --- | --- | --- | --- |
| CN-11 | Tạo phiếu | Giao dịch viên | 4 bước: chọn loại phiếu → khách hàng hoặc tài khoản → lý do và giấy tờ → xác nhận. Bắt đầu từ hàng "Tạo phiếu nhanh" ở Tổng quan thì loại phiếu đã chọn sẵn, bỏ bước 1. Chi tiết ở dưới bảng. |
| CN-12 | Sửa và gửi lại phiếu bị từ chối | Giao dịch viên (người tạo) | Sửa theo lý do từ chối rồi gửi lại; phiếu quay về Chờ duyệt, số lần gửi tăng thêm 1. Sửa được lý do và giấy tờ (thêm file, bỏ file; file bị bỏ vẫn được giữ lại, chỉ không còn thuộc phiếu); phiếu Mở tài khoản cho khách mới sửa được cả hồ sơ khách, kể cả số CCCD. Không đổi loại phiếu, tài khoản, khách hàng. Phiếu lô chỉ được bỏ dòng ở trang chi tiết phiếu rồi gửi lại, không sửa dòng, phải còn ít nhất 1 dòng (xem CN-18). |
| CN-13 | Hủy phiếu | Giao dịch viên (người tạo) | Chỉ khi phiếu Chờ duyệt hoặc Bị từ chối. Bắt nhập lý do hủy (tối đa 500 ký tự). Người tạo đã bị khóa thì Giao dịch viên cùng chi nhánh với phiếu được hủy thay (không được sửa). Phiếu sang Đã hủy, backend dừng quy trình Camunda. Phiếu Mở tài khoản bị hủy thì tài khoản Chờ mở sang Đã đóng. Phiếu bị từ chối mà người tạo không sửa, không hủy thì tài khoản giữ nguyên Chờ mở; hệ thống không tự hủy. Hủy phiếu Mở tài khoản cho khách mới thì hồ sơ khách vẫn được giữ. |
| CN-14 | Xem danh sách phiếu | Giao dịch viên, Kiểm soát viên | Tab theo trạng thái (Tất cả, Chờ duyệt, Đã duyệt, Bị từ chối, Hoàn tất, Đã hủy), mỗi tab kèm số phiếu theo các bộ lọc khác đang bật; lọc theo mã phiếu, loại phiếu, chi nhánh, khoảng ngày tạo phiếu; chọn loại Mở tài khoản theo lô thì lọc thêm được theo Đơn vị đề nghị (chứa chuỗi, không phân biệt hoa thường). "Tất cả phiếu" xem được phiếu của mọi chi nhánh. Màn Chờ duyệt của Kiểm soát viên chia 2 cột: bên trái là danh sách, bên phải là chi tiết phiếu đang chọn (CN-15) kèm nút Duyệt, Từ chối. Duyệt hoặc từ chối xong thì tải lại danh sách từ backend theo bộ lọc đang bật rồi tự mở phiếu đầu danh sách; nút Duyệt, Từ chối khóa trong lúc đang gửi và tới khi phiếu kế tải xong, để bấm nhanh không xử lý nhầm phiếu kế. Phiếu vừa bị người khác xử lý (QT-11) thì hiện thông báo rồi tải lại danh sách. Không giữ chỗ phiếu cho người đang xem: 2 Kiểm soát viên cùng chi nhánh có thể cùng mở một phiếu, người bấm sau nhận thông báo của QT-11. Danh sách chỉ có phiếu thuộc chi nhánh mình (không có bộ lọc chi nhánh), không gồm phiếu do mình tạo, phiếu gửi sớm nhất ở trên, chờ quá 24 giờ thì tô màu cảnh báo, không có nút duyệt nhanh. Thời gian chờ tính từ lần gửi gần nhất (phiếu bị trả về thì tính từ lần gửi lại), theo giờ đồng hồ kể cả đêm và ngày nghỉ, backend tính sẵn theo giờ server; thứ tự "gửi sớm nhất" dùng cùng mốc. Phiếu gửi lại có nhãn "Gửi lại lần N" để thấy phiếu đã bị trả về mấy lần; N là số lần gửi lại (gửi lại 1 lần là "Gửi lại lần 1"). Mục menu Chờ duyệt có số phiếu đang chờ mình duyệt. Phiếu lô không duyệt hoặc từ chối ở cột phải: cột phải chỉ có số dòng và nút mở trang 2.4, nơi có bảng khách trong lô. Trên điện thoại, bấm vào phiếu thì mở trang 2.4. Duyệt hoặc từ chối ở trang 2.4 xong thì quay về màn Chờ duyệt, danh sách tải lại. Tab "Tất cả phiếu" giữ nguyên. |
| CN-15 | Xem chi tiết phiếu | Giao dịch viên, Kiểm soát viên | Steps cho biết phiếu đang ở bước nào; ngày tạo phiếu và số lần gửi; nội dung yêu cầu (trạng thái trước → sau); giấy tờ đính kèm (xem và tải, không xóa); Timeline lịch sử xử lý. Phiếu lô có thêm bảng khách trong lô, phân trang ở backend. Phần thân chi tiết phiếu (Steps, nội dung, giấy tờ, Timeline) là một component dùng chung cho trang 2.4 và cột phải của màn Chờ duyệt (CN-14). |
| CN-16 | Duyệt phiếu | Kiểm soát viên | Hỏi xác nhận trước khi duyệt, câu hỏi nhắc "Hãy chắc bạn đã đối chiếu giấy tờ đính kèm"; không bắt phải mở từng giấy tờ trước. Backend kiểm tra người duyệt khác người tạo và cùng chi nhánh với phiếu rồi mới báo Camunda hoàn thành task. Kiểm soát viên khác chi nhánh mở phiếu thì không có nút Duyệt, Từ chối. Phiếu lô: xem CN-18. |
| CN-17 | Từ chối phiếu | Kiểm soát viên | Bắt buộc nhập lý do (tối đa 500 ký tự). Phiếu về Bị từ chối; hệ thống gửi mail cho người tạo kèm lý do (CN-24). Trạng thái tài khoản không đổi. Cùng kiểm tra như CN-16. |

Chi tiết CN-11 (Tạo phiếu):

1. Chọn 1 trong 4 loại phiếu ở mục 2.2 (trừ phiếu lô, phiếu lô tạo từ màn Import).
2. Phiếu Mở tài khoản: chọn "Khách hàng mới" thì nhập hồ sơ (họ tên, ngày sinh, giới tính, số CCCD, ngày cấp, nơi cấp, điện thoại, email nhận thông báo, địa chỉ thường trú, loại tài khoản), khách phải từ đủ 15 tuổi (QT-14); chọn "Khách hàng đã có" thì tìm theo đủ 12 số CCCD rồi chọn loại tài khoản mở thêm. Ô CCCD kiểm tra ngay: số đã có hồ sơ thì báo; riêng hồ sơ chưa từng mở được tài khoản nào (chỉ có tài khoản Đã đóng do hủy phiếu mở) thì báo trước rồi cho gửi, phiếu mới ghi đè hồ sơ đó; số đang nằm trong phiếu lô chưa xử lý xong thì báo và không cho đi tiếp (QT-13). Khách đã có mà hồ sơ đang chờ duyệt ở một phiếu Mở tài khoản khác thì không chọn được. Các phiếu khác: tìm tài khoản theo số; tài khoản phải đang ở trạng thái cho phép và không có phiếu nào đang Chờ duyệt hoặc Bị từ chối, nếu không thì báo lỗi dưới ô tìm và khóa nút Tiếp tục.
3. Nhập lý do (tối đa 500 ký tự) và đính kèm giấy tờ: PDF, JPG, PNG; tối đa 5 file, mỗi file tối đa 5 MB.
4. Xem lại toàn bộ, tick "Tôi đã đối chiếu thông tin với giấy tờ gốc của khách hàng" rồi gửi.

Sau khi gửi: phiếu Chờ duyệt, quy trình Camunda bắt đầu. Phiếu Mở tài khoản tạo luôn hồ sơ khách hàng (nếu là khách mới) và tài khoản ở trạng thái Chờ mở. Chi nhánh mở là chi nhánh của giao dịch viên, không chọn. Phiếu đã gửi không sửa được cho tới khi bị trả về.

### 4.5 Import và báo cáo

| Mã | Chức năng | Ai | Ghi chú |
| --- | --- | --- | --- |
| CN-18 | Import mở tài khoản theo lô | Giao dịch viên | Chi tiết ở dưới bảng. |
| CN-19 | Xuất báo cáo | Giao dịch viên, Kiểm soát viên | 3 loại báo cáo: Danh sách tài khoản (lọc theo trạng thái, chi nhánh, ngày mở; nhóm theo trạng thái hoặc chi nhánh), Tài khoản ngủ đông (lọc theo chi nhánh, loại tài khoản, khoảng ngày chuyển ngủ đông; kèm ngày giao dịch gần nhất), Phiếu đã duyệt (lọc theo khoảng ngày duyệt, loại phiếu, người duyệt). Định dạng Excel (Apache POI) hoặc PDF (JasperReports); PDF tối đa 2.000 dòng, nhiều hơn thì chọn Excel; Excel tối đa 50.000 dòng. Có xem trước 5 dòng đầu và số dòng ước tính, tự tải lại khi đổi bộ lọc. Bấm Xuất thì nút quay vòng, file tải thẳng về máy; không chạy nền, không lưu lịch sử file. Mỗi lần xuất ghi 1 dòng Audit log. Lọc chi nhánh mặc định là chi nhánh của người xuất, chọn được "Tất cả chi nhánh". Phiếu đã duyệt gồm phiếu Đã duyệt và Hoàn tất của mọi chi nhánh, bắt buộc chọn khoảng ngày duyệt (mặc định 30 ngày gần nhất). Không báo cáo nào có điện thoại, email; CCCD chỉ có ở Danh sách tài khoản và đã che (QT-05). PDF theo mẫu 3.14: 3 mẫu BC-TK-01, BC-TK-02, BC-PYC-01 chung phần đầu và chân trang, chỉ Danh sách tài khoản chia nhóm; nhúng font Be Vietnam Pro để chữ có dấu hiện đúng trên mọi máy. |

Chi tiết CN-18 (Import theo lô):

1. Tải file Excel mẫu. File mẫu có đủ các cột như màn Tạo phiếu: Họ tên, Ngày sinh, Giới tính (không bắt buộc), Số CCCD, Ngày cấp, Nơi cấp, Điện thoại, Email nhận thông báo, Địa chỉ thường trú, Mã loại tài khoản. Cột CCCD và Điện thoại để kiểu Text để không mất số 0 ở đầu.
2. Điền mỗi dòng một khách hàng mới, đủ các cột bắt buộc.
3. Tải file lên. Trong request, backend chỉ kiểm tra nhanh cả file: đúng `.xlsx`, tối đa 5 MB, đúng dòng tiêu đề của file mẫu, tối đa 1.000 dòng. Sai thì báo lỗi ngay, không tạo lô. Đúng thì lưu file gốc vào bucket `import`, tạo lô ở trạng thái "Đang kiểm tra" và trả mã lô về ngay.
4. Kiểm tra từng dòng chạy nền (`@Async` với thread pool giới hạn số lô kiểm tra cùng lúc). Mỗi dòng ghi kết quả Hợp lệ hoặc Lỗi kèm lý do vào `import_batch_row`, cập nhật tiến độ; xong thì lô sang "Kiểm tra xong". Không kiểm tra được (đọc file lỗi, hệ thống đang bận, backend khởi động lại giữa chừng) thì lô sang "Lỗi kiểm tra", người dùng tải file lên lại. React hỏi tiến độ qua `GET /api/imports/{id}` 2 giây một lần; mã lô giữ trên đường dẫn của màn, rời trang rồi mở lại vẫn thấy lô. Không có thông báo toàn app khi kiểm tra xong, không có danh sách các lô đã tải. Lỗi thường gặp: thiếu cột bắt buộc (ví dụ thiếu nơi cấp CCCD); số CCCD không đủ 12 chữ số; điện thoại sai định dạng; CCCD đã có hồ sơ khách hàng, kể cả hồ sơ chưa từng mở được tài khoản (khách cũ thì dùng Mở thêm tài khoản); CCCD lặp trong cùng file (mọi dòng có số đó đều lỗi); CCCD đang nằm trong phiếu lô khác chưa xử lý xong (QT-13); mã loại tài khoản không tồn tại; email sai dạng hoặc có dấu; ngày sinh không ở quá khứ; khách chưa đủ 15 tuổi (QT-14).
5. Sửa dòng lỗi: bấm "Tải file lỗi" để lấy file Excel cùng cột với file mẫu, thêm cột "Lý do lỗi". Sửa trong Excel rồi tải lên thành một lô mới; lô mới đi lại từ bước 3. Dòng lỗi của lô cũ không bao giờ được gửi.
6. Gửi: các dòng hợp lệ gộp thành 1 phiếu Mở tài khoản theo lô (`POST /api/imports/{id}/submit`), dù file có 1 dòng hay nhiều dòng. Dòng lỗi không được gửi. Lúc gửi, backend kiểm tra lại CCCD: dòng vừa thành lỗi thì đổi sang Lỗi kèm lý do và báo cho người gửi, bấm Gửi lần nữa thì gửi các dòng còn hợp lệ. Lý do của phiếu do hệ thống ghi (số khách và tên file). Có thể điền "Đơn vị đề nghị" (không bắt buộc, tối đa 150 ký tự, chỉ là chữ, ví dụ tên công ty hay trường gửi danh sách) để ghi nhận và lọc ở Tất cả phiếu (CN-14); ô nằm trên vùng tải file, giá trị gửi lúc bấm Gửi. Khách trong lô vẫn là khách hàng cá nhân.

Quy tắc của phiếu lô:

- 1 file = 1 phiếu = 1 quy trình Camunda.
- Phần chạy nền chỉ ghi vào `import_batch` và `import_batch_row`. Bảng khách hàng và tài khoản chỉ được ghi một lần, lúc kiểm soát viên duyệt.
- Lúc gửi chưa tạo tài khoản nào. Kiểm soát viên duyệt xong mới tạo khách hàng và tài khoản (trạng thái Hoạt động), trong 1 transaction: tạo hết hoặc không tạo gì.
- Trước khi tạo, kiểm tra lại CCCD một lần nữa. Có dòng hỏng thì hệ thống tự bỏ các dòng đó khỏi phiếu, phiếu về Bị từ chối, lịch sử ghi "Hệ thống trả về" kèm danh sách dòng hỏng, người tạo nhận mail.
- Phiếu lô bị trả về (bị từ chối hoặc có dòng hỏng): người tạo chỉ được bỏ các dòng có vấn đề rồi gửi lại, ngay ở bảng khách của trang chi tiết phiếu (2.4); phải còn ít nhất 1 dòng, bỏ hết thì hủy phiếu. Người bị bỏ ra đưa vào một lô mới. Không sửa từng dòng trên màn hình. Người tạo cũng có thể hủy phiếu.
- Lô chưa gửi chỉ người tải lên xem được; lô đã gửi thì Giao dịch viên, Kiểm soát viên xem được lô, danh sách khách, file gốc như xem phiếu (QT-04, QT-10). File lỗi chỉ người tải lên tải được.
- Cả lô phát 1 sự kiện Kafka. Phần đọc sự kiện gửi 1 mail tổng kết cho người tạo lô (mã phiếu, tên file, đơn vị đề nghị, số tài khoản theo loại; không đính kèm danh sách khách) và 1 mail cho từng khách (số tài khoản của khách đó). Mỗi dòng đánh dấu đã gửi mail ngay khi gửi xong, chạy lại thì chỉ gửi cho người chưa nhận. Gửi đủ thì phiếu sang Hoàn tất. Địa chỉ bị máy chủ mail từ chối thì bỏ qua, mail tổng kết nêu các dòng đó.

### 4.6 Quản trị

| Mã | Chức năng | Ai | Ghi chú |
| --- | --- | --- | --- |
| CN-20 | Quản lý loại tài khoản | Admin | Thêm, sửa, xóa, tìm. Mã loại: 2–10 ký tự in hoa hoặc số, không trùng, không sửa được sau khi tạo. Có tên, mô tả, số tháng "Chuyển ngủ đông sau (tháng không giao dịch)". Giảm số tháng thì ngay đêm đó job có thể chuyển nhiều tài khoản sang Ngủ đông cùng lúc; mỗi lần sửa ghi Audit log. Không xóa được khi còn tài khoản dùng loại này (nút Xóa khóa, Tooltip ghi số tài khoản đang dùng). Danh mục được cache ở Redis (Cache-Aside). |
| CN-21 | Quản lý chi nhánh | Admin | Thêm, sửa, xóa, tìm. Mã chi nhánh không trùng (kiểm tra ngay khi nhập), có tên, địa chỉ, số điện thoại 10–11 chữ số. Không xóa được khi chi nhánh còn nhân viên hoặc tài khoản. Cache ở Redis như loại tài khoản. |
| CN-22 | Quản lý nhân viên | Admin | Xem danh sách, tìm, lọc theo chi nhánh, role, trạng thái; nhân viên Chờ cấp quyền luôn ở đầu danh sách. Thêm nhân viên: tạo tài khoản trên KeyCloak, KeyCloak gửi mail để người đó tự đặt mật khẩu, rồi lưu hồ sơ. Sửa hồ sơ. Gán chi nhánh làm việc. Gán role (ghi vào KeyCloak; Admin không đi cùng Giao dịch viên hoặc Kiểm soát viên; không bỏ được role Giao dịch viên của người còn phiếu Chờ duyệt hoặc Bị từ chối do họ tạo, phải xử lý xong các phiếu đó trước). Khóa hoặc mở khóa (hỏi xác nhận, đồng bộ sang KeyCloak). Trạng thái nhân viên: Hoạt động, Đã khóa, Chờ cấp quyền. Mục menu Nhân viên có số nhân viên đang Chờ cấp quyền, hết người chờ thì không hiện số. Mở màn từ nút "Gán role" của Tổng quan (`?gan-role=<id>`) thì mở sẵn ô gán role của người đó nếu người đó đang Chờ cấp quyền. Role chỉ lưu ở KeyCloak: khi tải danh sách, backend gọi Admin API lấy thành viên của từng role (3 lần gọi) rồi ghép với hồ sơ trong DB; lọc theo role thì lấy danh sách `keycloak_id` từ KeyCloak rồi lọc hồ sơ theo danh sách đó. Người không có role nào là Chờ cấp quyền. |
| CN-23 | Xem Audit log | Admin | Chỉ đọc. Lọc theo người thực hiện, khoảng thời gian, hành động, đối tượng. Cột Mô tả viết bằng lời nghiệp vụ (ví dụ "Hoạt động → Phong tỏa · theo phiếu PYC-2026-0415"). Chỉ dòng sửa dữ liệu từ 2 trường trở lên mới mở rộng được, để xem bảng trước và sau; tên trường hiện bằng nhãn tiếng Việt, giá trị hiện bằng nhãn (không hiện mã như `BLOCKED`). Mã request và tên bước kỹ thuật lưu trong DB để tra lỗi, không hiện trên màn. |

### 4.7 Việc hệ thống tự làm

| Mã | Chức năng | Chạy khi | Ghi chú |
| --- | --- | --- | --- |
| CN-24 | Gửi mail kết quả | Phiếu được duyệt hoặc bị từ chối | Service task của Camunda; sự kiện đi qua Kafka theo Outbox pattern; mail gửi qua Mailpit. Duyệt phiếu lẻ: mail tới khách hàng và giao dịch viên, gửi xong thì phiếu sang Hoàn tất. Địa chỉ của khách bị máy chủ mail từ chối thì bỏ qua mail đó, phiếu vẫn sang Hoàn tất, mail cho giao dịch viên nhắc báo khách bằng cách khác. Duyệt phiếu lô: xem quy tắc phiếu lô ở CN-18. Từ chối, hoặc phiếu lô bị hệ thống trả về vì có dòng hỏng: mail tới người tạo kèm lý do hoặc danh sách dòng hỏng. |
| CN-25 | Chuyển tài khoản sang Ngủ đông | Mỗi đêm | pg_cron gọi Stored Procedure: tài khoản Hoạt động không giao dịch quá số tháng "Chuyển ngủ đông sau" của loại tài khoản thì chuyển sang Ngủ đông. Số tháng tính từ ngày giao dịch gần nhất của tài khoản (mục 2); lần chạy 0 giờ của ngày tròn số tháng thì chuyển (giao dịch gần nhất 11/12/2025, loại 12 tháng: chuyển lúc 0 giờ ngày 11/12/2026). Bỏ qua tài khoản đang có phiếu Chờ duyệt, xét lại ở đêm sau khi phiếu xong; tài khoản có phiếu Bị từ chối vẫn được chuyển. Ghi Audit log với người thực hiện là "Hệ thống (job)", mỗi tài khoản được chuyển 1 dòng. |
| CN-26 | Ghi Audit log | Mỗi thao tác ghi dữ liệu | Dùng AOP. Ghi cho mọi API ghi, mỗi lần xuất báo cáo và các bước Camunda. Lưu người làm, thời gian, hành động, đối tượng, mô tả, IP, giá trị trước và sau. |

## 5. Quy tắc chung

| Mã | Quy tắc |
| --- | --- |
| QT-01 | Người duyệt phải khác người tạo phiếu. Backend so `keycloak_id` của hai người trước khi báo Camunda; giao diện khóa nút Duyệt, Từ chối và hiện Tooltip "Bạn không thể duyệt phiếu do chính mình tạo" chỉ là lớp chặn thứ hai. |
| QT-02 | Mọi thay đổi trạng thái tài khoản do người làm đều đi qua phiếu. Ngoại lệ duy nhất là job chuyển Ngủ đông. |
| QT-03 | Một tài khoản chỉ có tối đa 1 phiếu đang mở, tức là đang Chờ duyệt hoặc Bị từ chối. Muốn tạo phiếu khác thì hủy phiếu cũ trước. |
| QT-04 | Chi nhánh mở tài khoản là chi nhánh của giao dịch viên. Phiếu thuộc chi nhánh của người tạo, và chỉ kiểm soát viên cùng chi nhánh được duyệt hoặc từ chối. Xem khách hàng, tài khoản và phiếu thì được mọi chi nhánh. Backend lấy chi nhánh từ hồ sơ của người trong session, không nhận chi nhánh do frontend gửi lên. |
| QT-05 | Số CCCD chỉ kiểm tra đủ 12 chữ số, không phân tích gì thêm để hạn chế xử lý thông tin cá nhân. Lưu dạng chuỗi. Màn hình hiện che phần giữa (ví dụ `0790****1234`); ô nhập hiện đủ khi đang gõ, che lại khi rời ô. |
| QT-06 | CCCD, điện thoại, email của khách hàng che từ backend, không gửi bản đầy đủ xuống trình duyệt khi chỉ để xem. |
| QT-07 | Phân quyền kiểm tra ở backend cho mọi API. Frontend (React) chỉ ẩn menu và chặn route để người dùng không thấy những gì không dùng được. |
| QT-08 | Danh mục đang được dùng thì không xóa được. |
| QT-09 | Audit log không có API sửa hay xóa. |
| QT-10 | File đính kèm và file import chỉ tải qua backend. Backend kiểm tra người đó có quyền xem phiếu rồi mới trả file; không có link công khai. Backend kiểm tra loại file thật, không chỉ xem đuôi file. Tên file khi lưu là UUID. |
| QT-11 | Hai kiểm soát viên cùng mở một phiếu: người bấm sau nhận thông báo "Phiếu này vừa được người khác xử lý", không xử lý lần hai. |
| QT-12 | Toàn bộ dữ liệu trong project là dữ liệu giả. Không dùng số CCCD thật hay tên, logo ngân hàng thật. Nơi cấp CCCD trong dữ liệu mẫu ghi "Cục CS QLHC về TTXH" như trên thẻ thật: đây là ngoại lệ duy nhất về tên tổ chức, vì dòng này giống nhau trên mọi thẻ. |
| QT-13 | Một CCCD không được nằm cùng lúc trong 2 phiếu lô chưa xử lý xong (phiếu Chờ duyệt hoặc Bị từ chối; lô chưa gửi không tính; phiếu bị hủy hay dòng đã bỏ thì nhả CCCD). Lúc kiểm tra file và lúc gửi, CCCD đã có hồ sơ hoặc đang nằm trong phiếu lô khác chưa xử lý xong thì dòng đó bị báo lỗi. Phiếu Mở tài khoản lẻ cho CCCD đang nằm trong phiếu lô chưa xử lý xong cũng bị chặn. |
| QT-14 | Khách hàng phải từ đủ 15 tuổi mới mở được tài khoản, tính theo ngày ở Việt Nam lúc gửi phiếu hoặc lúc kiểm tra file import. Dưới 15 tuổi phải mở qua người đại diện theo pháp luật, app không làm việc này (mục 6). Khách từ 15 đến 17 tuổi mở được như khách người lớn. |

## 6. Ngoài phạm vi

- Tài khoản doanh nghiệp và hồ sơ khách hàng doanh nghiệp. "Đơn vị đề nghị" của phiếu lô chỉ là một ô chữ.
- Tài khoản đồng sở hữu (một tài khoản nhiều chủ).
- Mở tài khoản cho khách dưới 15 tuổi qua người đại diện theo pháp luật (QT-14).
- Giao dịch tiền: nạp, rút, chuyển khoản, số dư.
- Nút đổi người dùng ngay trong app.
- Sơ đồ quy trình BPMN trong app. Sơ đồ vẽ bằng Camunda Modeler, chỉ đặt trong tài liệu và báo cáo.
- Lưu lịch sử các file báo cáo đã xuất.
- Link công khai khi demo; demo chạy trên máy bằng localhost.
- Tự viết đăng nhập, đăng ký, hash mật khẩu (KeyCloak làm).

## 7. Quyết định và điểm còn mở

Các quyết định ngày 20/10/2026 đã ghi vào đúng mục ở trên. Quyết định sau đó, cũng đã ghi vào đúng mục:

- 30/10/2026: giữ React cho phần chính. Angular chỉ làm 2 màn 3.11 Import Excel, 3.12 Xuất báo cáo và bộ khung: header và menu bằng NG-ZORRO, chặn route theo role, xử lý 401, trang 403, 404. Nginx chuyển `/bao-cao/` tới app Angular (thư mục `frontend-angular/`), hai app dùng chung cookie phiên (mục 3). Dựng bộ khung trước, làm 2 màn sau.
- 31/10/2026: đổi thiết kế màn 2.2 Tổng quan và 3.10 Phiếu chờ duyệt (CN-06, CN-11, CN-14, CN-15). Tổng quan cho người dùng thấy việc đang chờ mình trước. Bỏ "Hoạt động gần đây" vì khối này trôi rất nhanh khi nhiều người cùng làm nên không giúp được ai, và Giao dịch viên, Kiểm soát viên không có quyền xem Audit log. Phiếu chờ duyệt chia 2 cột và tự mở phiếu kế tiếp, vì Kiểm soát viên duyệt nhiều phiếu liên tiếp mà bản cũ phải qua lại giữa 2 trang cho từng phiếu.
- 05/11/2026: chốt các điểm phát sinh khi đối chiếu bản thiết kế 31/10. Thời gian chờ tính từ lần gửi gần nhất, backend tính sẵn (CN-14). Người giữ cả Giao dịch viên và Kiểm soát viên thấy phiếu bị trả lại trước (CN-06); Admin không kiêm 2 role đó (mục 1, CN-22). Phiếu lô chỉ duyệt hoặc từ chối ở trang 2.4 (CN-14). Không bắt mở giấy tờ trước khi duyệt (CN-16). Tự mở phiếu kế tiếp theo danh sách tải lại từ backend, nút khóa tới khi phiếu kế tải xong (CN-14). Thêm các trường hợp biên: duyệt ở trang 2.4 xong thì quay về màn Chờ duyệt; phiếu gửi lại có nhãn "Gửi lại lần N"; 24 giờ tính theo giờ đồng hồ; không giữ chỗ phiếu cho người đang xem (CN-14, CN-15); hộp xác nhận nhắc đối chiếu giấy tờ (CN-16). Chỗ nào bản thiết kế ghi khác thì theo file này.
- 05/11/2026, khi soạn spec phiếu (`docs/modules/ticket.md` mục 16): nhãn "Gửi lại lần N" đếm số lần gửi lại (CN-14); sửa phiếu bị từ chối được sửa hồ sơ khách mới, thêm và bỏ giấy tờ, file bị bỏ vẫn được giữ làm dấu vết (CN-12); hủy phiếu bắt nhập lý do, người tạo đã bị khóa thì Giao dịch viên cùng chi nhánh hủy thay để phiếu không kẹt mãi (CN-13); hủy phiếu mở cho khách mới vẫn giữ hồ sơ, nhưng hồ sơ chưa từng mở được tài khoản thì phiếu sau được ghi đè, để hồ sơ nhập sai không giữ số CCCD mãi; hồ sơ đang chờ duyệt không chọn được làm "Khách hàng đã có" (CN-11); tab trạng thái có số phiếu, lọc theo ngày tạo, menu Chờ duyệt có số phiếu chờ (CN-14); kiểm soát viên khác chi nhánh không thấy nút duyệt (CN-16); job Ngủ đông bỏ qua tài khoản có phiếu Chờ duyệt (CN-25); route sửa phiếu `/phieu/:id/sua` (mục 3).
- 13/11/2026, sau khi rà lỗi: duyệt phiếu Kích hoạt lại thì ngày giao dịch gần nhất của tài khoản là ngày duyệt, nếu không job Ngủ đông chuyển tài khoản về Ngủ đông ngay đêm đó (mục 2, CN-25). Admin không bỏ được role Giao dịch viên của người còn phiếu Chờ duyệt hoặc Bị từ chối, vì người hết role không hủy được phiếu của mình và không ai hủy thay được (chỉ hủy thay khi người tạo bị khóa), tài khoản sẽ kẹt ở "có phiếu mở" (CN-22, QT-03).
- 14/11/2026, chốt 3 điểm còn lại sau khi rà lỗi: nơi cấp CCCD trong dữ liệu mẫu giữ "Cục CS QLHC về TTXH" (QT-12). Chi tiết khách hàng không hiện địa chỉ dù bản thiết kế có ô này: địa chỉ là thông tin cá nhân mà màn tra cứu không cần tới (CN-08). Không làm nút "Mở tài khoản cho khách mới" ở màn Khách hàng có trong bản thiết kế 3.6: mở tài khoản cho khách mới đã có ở mục menu Tạo phiếu. Mục menu Nhân viên có số nhân viên Chờ cấp quyền như bản thiết kế 2.1 (CN-22).
- 11/12/2026: bỏ app Angular, thay cho quyết định 30/10/2026. Hai màn 3.11 Import Excel và 3.12 Xuất báo cáo làm bằng React như mọi màn khác, giữ 2 route `/bao-cao/import`, `/bao-cao/export` đã có trong menu (mục 3); backend không đổi, Nginx không cần luật riêng cho `/bao-cao/`. Lý do: tới ngày 05/12/2026, hạn để bộ khung Angular dùng chung được đăng nhập với app React, bộ khung vẫn chưa có, nên làm theo phương án dự phòng đặt ra lúc chọn Angular.
- 11/12/2026, chốt spec Tổng quan (`docs/modules/dashboard.md` mục 12): số nhân viên chờ cấp quyền đếm từ danh sách nhân viên vì role chỉ ở KeyCloak; hàng trạng thái tài khoản đếm mọi chi nhánh; thẻ phiếu bị trả lại chỉ có "Sửa và gửi lại", muốn hủy thì vào trang chi tiết phiếu; ô "Mở theo lô từ Excel" thêm cùng màn Import; "Phiếu của tôi" không gồm phiếu Đã hủy và không có link "Xem tất cả"; mỗi danh sách tối đa 5 dòng; nút "Gán role" mở thẳng ô gán role ở màn Nhân viên; không tự tải lại theo chu kỳ (CN-06, CN-22).
- 12/12/2026, khi soạn spec job Ngủ đông (`docs/modules/customer-account.md` mục 11): tài khoản sang Ngủ đông ở lần chạy 0 giờ của ngày tròn số tháng, cùng mốc với lịch sử Ngủ đông của dữ liệu mẫu; mỗi tài khoản được chuyển ghi 1 dòng Audit log thay cho 1 dòng gộp cả lần chạy như bản thiết kế 3.5, để Admin thấy đúng tài khoản nào bị chuyển (CN-25). Gỡ phong tỏa vẫn giữ ngày giao dịch gần nhất (mục 2), nên tài khoản bị Phong tỏa lâu có thể sang Ngủ đông ngay đêm được gỡ.
- 12/12/2026, chốt spec import theo lô (`docs/modules/importbatch.md` mục 17) và xuất báo cáo (`docs/modules/report.md` mục 14). Import: QT-13 tính phiếu lô Chờ duyệt hoặc Bị từ chối, không tính lô chưa gửi, và chặn cả phiếu lẻ cho CCCD đang nằm trong phiếu lô (QT-13, CN-11); lúc gửi kiểm tra lại CCCD, dòng vừa thành lỗi bị loại rồi bấm Gửi lần nữa; CCCD lặp thì mọi dòng có số đó đều lỗi; CCCD đã có hồ sơ, kể cả hồ sơ chưa từng mở được tài khoản, là lỗi; duyệt gặp dòng hỏng thì hệ thống tự bỏ dòng và trả phiếu về người tạo; bỏ dòng và gửi lại ở trang 2.4 (CN-12); lý do của phiếu lô do hệ thống ghi; Đơn vị đề nghị tối đa 150 ký tự, lọc được ở Tất cả phiếu (CN-14); lô chưa gửi chỉ người tải lên xem, file lỗi chỉ người tải lên tải; thêm trạng thái lô "Lỗi kiểm tra"; mã lô giữ trên đường dẫn, không có thông báo toàn app; mail tổng kết không đính kèm danh sách khách (CN-18, CN-24); Tổng quan có ô "Mở theo lô từ Excel" (CN-06). Báo cáo: Excel tối đa 50.000 dòng; Phiếu đã duyệt gồm Đã duyệt và Hoàn tất, bắt buộc khoảng ngày duyệt; không có điện thoại, email, CCCD đã che; 3 mẫu PDF chung phần đầu và chân trang, chỉ dùng font Be Vietnam Pro; xem trước tự tải lại khi đổi bộ lọc (CN-19).
- 23/12/2026: khách hàng phải từ đủ 15 tuổi, áp dụng cho phiếu Mở tài khoản và file import (QT-14, CN-11, CN-18). Trước đó app chỉ kiểm ngày sinh ở quá khứ nên trẻ em cũng mở được. Lấy mốc 15 tuổi theo quy định về mở tài khoản thanh toán: từ đủ 15 tuổi được tự mở, nhỏ hơn thì qua người đại diện.

Hiện không còn điểm nào cần chốt.