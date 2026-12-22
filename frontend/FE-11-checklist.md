# FE-11 — Rà soát giao diện tích hợp

Nhánh `fix/hms-fe-11-ui-integration` được cập nhật tới `main` tại `2f42ef6` (gồm PR #39). Môi trường kiểm thử gồm Chromium ở chiều rộng 360 px và 1440 px, PostgreSQL, Spring Boot và bản build Vite chạy qua Nginx với API thật trên staging Compose cục bộ.

Truy vết SRS Usability và BR-06, BR-53, BR-77, BR-90 theo bảng phân công FE-11.

## Kết quả theo màn

| Phạm vi | Mục kiểm | Minh chứng |
| --- | --- | --- |
| F01 · Đăng nhập và quản lý nhân viên | Đăng nhập bốn vai trò, quyền truy cập, thu hồi phiên và mở hộp thoại với dữ liệu liên hệ rỗng. | `*-users-admin01.png`, `staging-smoke-clean.log`, `playwright-mock.log` |
| F02 · Phòng | Cuộn bảng 360 px tới cột thao tác, mở sửa phòng và bấm Escape để quay lại nút mở. Smoke kiểm tạo, sửa, xóa mềm, bảo trì và quyền loại phòng. | `*-rooms-quanly01.png`, `staging-ui.log`, `staging-smoke-clean.log` |
| F03 · Đặt phòng | Mở lịch bằng Enter, đối chiếu ngày hôm nay theo UTC+7 khi ngày trình duyệt khác, bấm Escape để quay lại nút mở. Gán trước phòng trống cùng hạng bằng phím mũi tên và Enter. Tạo đơn NIGHTLY bằng API để kiểm các bước tiếp theo. | `360-lich-utc7-ban-phim.png`, `360-gan-phong-ban-phim.png`, `staging-ui.log`, `staging-stay.log` |
| F04 · Bàn lễ tân | Nhận phòng đã gán ở 360 px. Gửi form thêm phí hai lần liên tiếp, kiểm chỉ có một request và số dư cập nhật. | `*-front-desk-quanly01.png`, `staging-stay.log` |
| F05 · Hóa đơn | Trả phòng với API thật, đối chiếu số hóa đơn trên UI và phản hồi. Mở danh sách hóa đơn trên 360 px và 1440 px. | `360-hoa-don-check-out.png`, `*-billing-quanly01.png`, `staging-stay.log` |
| F06 · Dịch vụ và dọn phòng | Kiểm tiền VNĐ và số lượng trên mobile, gửi kép chỉ tạo một request. Kiểm tải, lỗi 503, thử lại và danh mục rỗng bằng phản hồi mô phỏng. Lễ tân giao việc, nhân viên nhận và hoàn tất, API xác nhận phòng về `AVAILABLE`. Gửi lại thao tác bắt đầu sau khi hoàn tất trả `409 ILLEGAL_STATE_TRANSITION`. | `360-them-dich-vu.png`, `360-dich-vu-*.png`, `360-nhan-viec-don-phong.png`, `staging-states.log`, `staging-stay.log` |
| F07 · Tổng quan, báo cáo và cài đặt | Đọc số liệu và cài đặt theo quyền. Form thông tin khách sạn và nút đổi logo hiển thị đủ ở 360 px. Kiểm ngày UTC+7, biên kỳ và tổng tiền trong test báo cáo. | `*-reports-admin01.png`, `360-system-settings-admin01.png`, `staging-ui.log`, `reports.log` |

## Bàn giao

- Bản Vite dùng `VITE_USE_MOCK=false` và `VITE_API_BASE_URL=/api`, tạo tại `frontend/dist/` và đóng gói thành `frontend/fe11.local/2f42ef6/FE-11-build-vite.zip`. Giải nén vào web root có SPA fallback và proxy `/api` tới backend HMS, như cấu hình `frontend/nginx.conf`.
- Gói `frontend/fe11.local/2f42ef6/FE-11-minh-chung-ui.zip` gồm 28 ảnh Chromium 360/1440 px và log theo bảng trên, cùng 5 ảnh của các đợt cập nhật Tổng quan, đặt phòng và Báo cáo. Các ảnh của vòng đầu nằm trong thư mục `evidence/` cạnh file ZIP.
- Khảo sát 32 lượt mở màn theo vai trò và kích thước. Lint, build Vite, Playwright mock 44/44, staging smoke trên dữ liệu seed sạch và luồng lưu trú trên API thật đều đạt. Test báo cáo và test idempotency theo hợp đồng API cũng đạt.

## Lệnh kiểm thử

Chạy từ thư mục `frontend`.

- `npm run lint` và `npm run build` với `VITE_USE_MOCK=false`, `VITE_API_BASE_URL=/api`.
- `npm run test:e2e -- --workers=1 --retries=0 --output=fe11.local/2f42ef6/playwright-mock` với `VITE_USE_MOCK=true` và `NODE_PATH` trỏ tới `frontend/node_modules`.
- `npm run test:staging` với `HMS_SMOKE_BASE_URL` trỏ tới staging Compose mới seed dữ liệu. Script đưa phòng 101 vào bảo trì nên dùng dữ liệu seed sạch cho mỗi lượt.
- `npm run test:reports` với phản hồi API mô phỏng.
- `npm run test:stay-idempotency` với `VITE_USE_MOCK=false` để kiểm các tình huống gửi lại theo hợp đồng API bằng phản hồi mô phỏng.

## Cập nhật sau khi xem staging

- [Tạo đặt phòng](src/features/f03-reservations/components/BookingForm.tsx) đã gửi được đơn theo đêm và theo giờ qua API thật. Staging xác nhận HTTP 201, ngày sinh trẻ em và lỗi voucher 422 có thể sửa rồi gửi lại. Khi phản hồi 201 bị mất, bấm Thử lại sau F5 gửi cùng nội dung và `Idempotency-Key`. API trả về đúng đơn đã tạo.
- Tiến độ tạo đơn dở được lưu theo tài khoản trong bộ nhớ phiên của tab để phục hồi yêu cầu cũ. Form API thật gửi ngày sinh trẻ em để backend phân nhóm tuổi. Hợp đồng tạo đơn hiện chưa có trường ghi chú.
- Tổng quan Quản lý và Admin dùng lại lời chào, ô ngày, bốn thẻ KPI và bốn khối của giao diện cũ. Biểu đồ hiện doanh thu thực tế và tổng số phòng ở giữa vòng. Danh sách của Quản lý xếp theo ngày nhận gần ngày vận hành khi API chưa trả thời điểm tạo. Lịch trong ngày lấy các lượt nhận và trả phòng từ đơn thật. Admin xem số tổng hợp theo quyền.
- Đã kiểm tra trực tiếp tại `http://127.0.0.1:32774/overview?ui=classic`. Trên cùng bản build, bấm **Theo giờ** và **Tạo đặt phòng** bằng tài khoản Quản lý nhận HTTP 201. Nginx staging yêu cầu trình duyệt kiểm tra lại HTML khi tải trang.
- Ảnh bổ sung tại `frontend/fe11.local/overview-live/`. Smoke cập nhật qua trên dữ liệu seed sạch, gồm ca tạo đơn theo giờ từ form. Playwright mock qua 43 ca trong lượt chính. Ca đăng xuất liên tab qua khi chạy riêng sau khi tiến trình Windows của lượt chính thoát đột ngột.
- Báo cáo giữ bố cục và dữ liệu BE-12 hiện hữu, dùng `CurrencyDisplay` trong bảng và các hiệu ứng thẻ, cột doanh thu có sẵn. Ba thẻ tài chính dùng chung hiệu ứng đếm số của Tổng quan và giữ định dạng VNĐ. Biểu đồ vòng có khoảng hở giữa các cung và giữ nguyên bộ đếm tổng khi kết thúc hover. Ảnh `bao-cao-hien-tai.png` và `tinh-trang-phong.png` ghi nhận bản cập nhật trên staging.
