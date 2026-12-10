# Sơ đồ

File `.drawio` là bản gốc để sửa, mở bằng draw.io (bản web app.diagrams.net hoặc bản cài trên máy). GitHub không hiển thị được file `.drawio`, nên mỗi trang sơ đồ có thêm một ảnh PNG xuất từ bản gốc để xem ngay trên GitHub.

Sửa file `.drawio` thì xuất lại ảnh PNG của trang đó trong cùng Pull Request, để ảnh không cũ hơn bản gốc.

## ERD

Bảng, cột, khóa của schema `app`. Bản gốc: [erd.drawio](erd.drawio).

![ERD](erd.png)

## Use Case

Bản gốc: [use-case.drawio](use-case.drawio), gồm 5 trang.

### 1. Tổng quát

![Use Case tổng quát](use-case-1-tong-quat.png)

### 2. Giao dịch viên

![Use Case của Giao dịch viên](use-case-2-giao-dich-vien.png)

### 3. Kiểm soát viên

![Use Case của Kiểm soát viên](use-case-3-kiem-soat-vien.png)

### 4. Admin

![Use Case của Admin](use-case-4-admin.png)

### 5. Đăng nhập và hệ thống

![Use Case đăng nhập và các việc hệ thống tự chạy](use-case-5-dang-nhap-he-thong.png)

## Quy trình duyệt phiếu (BPMN)

Quy trình Camunda chạy trong ứng dụng; bản gốc là `backend/src/main/resources/bpmn/ticket-approval.bpmn`.

![Quy trình duyệt phiếu](ticket-approval.png)