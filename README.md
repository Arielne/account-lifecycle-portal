# Account Lifecycle Portal

Admin Portal quản lý vòng đời tài khoản ngân hàng của khách hàng cá nhân, có phê duyệt maker–checker. Đây là Final Assignment của kỳ thực tập.

> Toàn bộ dữ liệu trong project (tên người, số CCCD, số tài khoản) là dữ liệu giả.

## Trạng thái

Đã có: đăng nhập, danh mục, nhân viên, audit log, khách hàng, tài khoản, phiếu yêu cầu (tạo, duyệt, từ chối, sửa, hủy) và gửi mail kết quả qua Kafka. Chưa có: Tổng quan, job Ngủ đông, import theo lô, xuất báo cáo.

## Thư mục

| Thư mục | Nội dung |
| --- | --- |
| `docs/` | Tài liệu dự án. `01-chuc-nang.md`: danh sách chức năng theo vai trò |
| `docs/diagrams/` | Sơ đồ Use Case, ERD (bản gốc draw.io kèm ảnh PNG) và quy trình duyệt phiếu; xem [danh sách sơ đồ](docs/diagrams/README.md) |

## Công nghệ

- Frontend: React 19 + TypeScript + Vite, Ant Design 6, TanStack Query
- Frontend 2 màn báo cáo (Import Excel, Xuất báo cáo): Angular + NG-ZORRO, thư mục `frontend-angular/`, dùng chung cookie phiên với app React
- Backend: Java 21, Spring Boot 3.5, MyBatis, Camunda 7.24 (embedded)
- Đăng nhập: KeyCloak 26, session phía server (Spring Session trên Redis)
- Dữ liệu: Supabase (Postgres 17 và Storage)
- Khác: Kafka, Redis, Apache POI, JasperReports, Docker Compose

## Nhánh Git

- `main`: bản ổn định, chỉ nhận merge từ `develop` khi chốt bản
- `develop`: nhánh tích hợp, mọi Pull Request vào đây
- `feature/*`, `fix/*`, `hotfix/*`: nhánh làm việc
- `add/*`: nhánh thêm tài liệu và sơ đồ, ví dụ `add/docs`

Commit theo Conventional Commits, ví dụ `feat: thêm màn danh mục chi nhánh`.