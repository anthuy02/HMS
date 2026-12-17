# PL-01 · Biên bản đề xuất khóa đặc tả và API

| Mục | Giá trị |
| --- | --- |
| Phụ trách | An Thùy |
| Review theo kế hoạch | Văn Diễn |
| Phạm vi | HMS F01–F07, UC-01–UC-13, PostgreSQL v2, gateway mô phỏng |
| Mã nguồn đối chiếu | `main@aa91fd1`, đã chứa PR #5 (`286e5f2`) và DB-01 qua PR #8 (`df0181b`) |
| Trạng thái | An Thùy đã duyệt 6 quyết định. Bản cập nhật [OpenAPI](api-contract/openapi.yaml) sẵn sàng để review theo AGENTS.md |

Nguồn đối chiếu gồm [SRS](SRS_Hotel_Management_System.md), [BR v1.2](BR_v1.2.md), [sổ OPEN của domain](../backend/hms-domain/docs/OPEN_ITEMS.md), [Test Plan](Test_Plan_HMS.md), hợp đồng OpenAPI và mã controller trên commit đã nêu. Trạng thái **đã chốt** ở bảng OPEN chỉ phản ánh quyết định có trong sổ nguồn.

## G01–G10 và tiêu chí chấp nhận

| Mã | Nội dung để đưa vào baseline | Kiểm chứng và đầu việc |
| --- | --- | --- |
| G01 | BR-24/80 quyết định mốc no-show. NIGHTLY từ 12:00 ngày sau ngày check-in và HOURLY từ giờ bắt đầu + 1 giờ theo UTC+7. Tại mốc, hủy và check-in trả 409. Tác vụ quét chuyển đơn sang `NO_SHOW`, bỏ gán và ghi nhận mất cọc. An Thùy và Văn Diễn chốt tần suất quét trước BE-06. | TS02/03 kiểm sát trước, đúng và sau mốc, kể cả trước khi tác vụ quét chạy. BE-06/07, FE-05/06. |
| G02 | BR-50/53/55/88 quyết định 11 bước tính tiền. Phí 5% và VAT 10% là mặc định, đọc tỷ lệ đã lưu theo đơn. Tiền VNĐ nguyên, `HALF_UP` một lần ở điểm làm tròn của BR-50. | TS04 dùng oracle A–E. Cặp tổng hóa đơn và số dư lần lượt là (4.147.000, 3.247.000), (231.000, 0), (0, −300.000), (1.425.929, 1.055.558), (462.000, 342.000). BE-08/10, FE-07, QA-02. |
| G03 | BR-83–91 và OPEN-44–50 quyết định luồng tiền tại check-out. Cùng key và payload trong 24 giờ trả kết quả đã lưu hoặc tiếp tục bước ghi DB dở dang. Nếu gateway thành công rồi giao dịch ghi hóa đơn thất bại, giữ giao dịch tiền và xác nhận lại bằng cùng key. Đề xuất loại thao tác `POST /invoices/{id}/pay` khỏi hợp đồng phát hành sau khi FE chuyển hẳn sang check-out. | TS03/04 kiểm ba nhánh thu, 0, hoàn và lỗi ghi DB sau gateway. Dùng key khác khi có giao dịch check-out đang dở trả 409 theo OPEN-44. Văn Diễn và Vy Vy xác nhận kế hoạch chuyển endpoint trước BE-10/FE-07. |
| G04 | BR-75/77/79/124 và OPEN-23–26 là nguồn cho bảng quyền bên dưới. Kiểm quyền theo phương thức và hành động ngay tại API. | TS01 kiểm token thiếu/hết hạn, vai trò sai, payload sai và Admin cuối. An Thùy và Vy Vy đối chiếu thao tác, nút và URL trước BE-02/FE-02. |
| G05 | OPEN-42 đã chốt chuẩn hóa email null/rỗng/toàn ký tự trắng về null. BR-25/27 xác định đổi lịch và sửa khách là hai thao tác. Bỏ trường voucher để giữ và kiểm lại mã cũ, chuỗi rỗng để gỡ, gửi mã để thay. Đề xuất từ chối `voucherCode: null` trong yêu cầu đổi lịch để tránh nhầm với bỏ trường. | TS02 kiểm giữ lịch/cọc khi thất bại, các trạng thái khi sửa khách và payload chứa trường cấm. Văn Diễn và Vy Vy xác nhận payload, đường dẫn sửa khách và gán/bỏ gán trước BE-06/FE-05. |
| G06 | OPEN-34/35 đã chốt VIP nhập lúc tạo đơn, mặc định false và giữ qua sửa khách/đổi lịch. Voucher sau trim phải khớp `^[A-Z0-9]{1,30}$`, so khớp chính xác. Đề xuất khóa OPEN-2/3/4 ở phạm vi ghi dưới đây. | TS02/04 kiểm quá giờ HOURLY, lịch dương, đêm lễ qua giao thừa, cờ VIP và mã voucher. An Thùy chốt trước khi khóa oracle BE-05/08/09. |
| G07 | Dùng OPEN-31/32 đã chốt. Tiền hoàn là tổng `DEPOSIT_REFUND` và `CHECKOUT_REFUND` thành công ghi trong kỳ, gồm hoàn chênh lệch đổi lịch. Cọc mất là `depositPaid` còn lại của đơn có cờ mất cọc, theo ngày hủy/no-show. Doanh thu là tổng hóa đơn ISSUED theo ngày check-out. | TS07 kiểm kỳ rỗng trả số 0, mốc UTC+7, 366/367 ngày và ba chỉ số riêng. An Thùy và Văn Diễn đối chiếu cột DB trước BE-12/FE-10. |
| G08 | SRS §5.2 yêu cầu JWT ký số, trong khi OpenAPI và app dùng bearer UUID với phiên lưu server. Đề xuất cập nhật SRS theo bearer UUID, hạn 30 phút, thu hồi ngay theo BR-72–74/93. NFR theo SRS gồm tra cứu ≤2,0 s, tính tiền ≤1,5 s, thao tác chính ≤3 bước, bàn phím, TLS 1.2+, backup/restore và mục tiêu sẵn sàng 99% cần quan sát dài hạn. | An Thùy và Võ Đạt duyệt chuẩn token trước BE-02. Trước OPS-02, QA xác nhận tải và tập dữ liệu đo, ghi lệnh chạy và số đo, kiểm TLS và khôi phục DB trên staging. |
| G09 | BR-69/111–114 và OPEN-43 quyết định giao, nhận, hoàn tất. Quản lý/Lễ tân giao hoặc giao lại việc mở cho HOUSEKEEPER đang hoạt động. HOUSEKEEPER chỉ thấy việc của mình và việc chưa giao. DONE có `completedAt` và trong cùng giao dịch phòng chuyển từ CLEANING sang AVAILABLE. Bảo trì hủy việc mở. | TS05 kiểm 403 với việc đã giao cho người khác, 422 khi giao cho sai vai trò/người vô hiệu, 409 với chuyển trạng thái sai hoặc thua xung đột. BE-04/10/11, FE-09, QA-02. |
| G10 | Dùng TS01–07 theo Test Plan. Ba spec hiện có bao phủ một phần TS01, TS02/03/05/06 và TS04. Chạy mock để hồi quy UI, dùng Compose API thật, seed/reset và trace để nghiệm thu tích hợp. | Võ Đạt và An Thùy xác nhận mapping từng ca và bằng chứng trên API thật trong QA-01/OPS-01/QA-03. |

### Quyết định của An Thùy

| Mục | Kết quả |
| --- | --- |
| 1 · G08 | Đã duyệt bearer UUID lưu phiên phía server. Phiên 30 phút, thu hồi khi đăng xuất. Cập nhật SRS để đồng bộ. |
| 2 · G04 | Đã duyệt ma trận quyền BR-75/79/124. Admin quản trị hệ thống. Quản lý và Lễ tân thực hiện nghiệp vụ lễ tân theo bảng quyền bên dưới. |
| 3 · G03 | Đã duyệt thanh toán trong check-out. Bỏ endpoint thu riêng sau khi FE chuyển luồng. Retry cùng key. |
| 4 · G06 | Đã duyệt phụ thu quá giờ HOURLY bằng 0 trong bản phát hành. Lịch dương và snapshot ngày lễ theo BR-33/55/89. |
| 5 · G01 | Đã duyệt quét no-show mỗi phút. API kiểm mốc ngay khi nhận yêu cầu hủy hoặc check-in. |
| 6 · G05 | Đã duyệt bỏ trường để giữ và kiểm lại voucher, chuỗi rỗng để gỡ, mã mới để thay, null trả 422. |

OPEN-3/4 áp dụng lịch dương lặp hằng năm và giữ `Set<MonthDay>` để biểu diễn đêm lễ theo đơn. Các lựa chọn thiết kế ở cấp module có người phụ trách và mốc xử lý trong bảng G01–G10.

## Ma trận quyền theo BR-75/79/124

| Tài nguyên hoặc thao tác | Admin | Quản lý | Lễ tân | Buồng phòng |
| --- | --- | --- | --- | --- |
| Phiên tài khoản của chính mình | Có | Có | Có | Có |
| Quản lý tài khoản | Có | 403 | 403 | 403 |
| Cấu hình cọc/phí/VAT, ngày lễ và danh mục dịch vụ | Đọc/ghi | Đọc | Đọc | 403 |
| Phòng, loại phòng và bảo trì | Đọc/ghi | Đọc/ghi | Đọc | Đọc trạng thái |
| Giá và voucher | Đọc | Đọc/ghi | Đọc | 403 |
| Đơn, lưu trú, phát sinh dịch vụ và hóa đơn | 403 | Có | Có | 403 |
| Giao hoặc giao lại nhiệm vụ | 403 | Có | Có | 403 |
| Danh sách và thực hiện nhiệm vụ | 403 | Đọc | Đọc | Đọc theo phạm vi, nhận và hoàn tất |
| Báo cáo | Đầy đủ | Đầy đủ | Trạng thái phòng và vận hành hôm nay | 403 |

- **BR-77/94** · Khi còn đúng hai Admin và cả hai đồng thời yêu cầu hạ quyền nhau, chỉ một yêu cầu thành công và còn đúng một Admin hoạt động. Nếu yêu cầu bên thua đã qua xác thực, lần kiểm tra quyền trong giao dịch trả 403 vì vai trò đã đổi. Nếu yêu cầu đến bước xác thực sau khi phiên bị thu hồi, API trả 401. Mã 409 áp dụng khi người thao tác vẫn có quyền Admin nhưng yêu cầu vi phạm quy tắc bảo vệ Admin.
- **BE-04** · API hiện tại chỉ cho Manager gọi `POST /room-types` vì payload bắt buộc có giá. Khi triển khai quản lý loại phòng, tách hoặc kiểm quyền cập nhật giá riêng để Admin có thể quản lý loại phòng theo ma trận mà vẫn chỉ được xem giá.
- **FE-02** · Gọi `PATCH /auth/users/{id}/toggle-active`. Khi tạo tài khoản, gửi `username`, `role`, `password` và có thể bổ sung `fullName`, `email`, `phone` từ migration V3. API dùng username làm tên hiển thị khi chưa có họ tên. `PUT /auth/users/{id}` vẫn chỉ thay đổi vai trò.

## Baseline API đề xuất và khoảng cách hiện tại

- **Lỗi REST** · Giữ cấu trúc `status`, `error`, `message`, `timestamp` của OpenAPI. Đề xuất thêm `code` ổn định cho FE/QA, ánh xạ từ `ErrorCode` nếu domain đã có. Kiểm token trước (401), quyền tiếp theo (403), rồi cú pháp/tham số (400), xung đột trạng thái và đồng thời (409), dữ liệu nghiệp vụ sai hoặc key reused khác payload (422). Riêng cấu hình voucher sai là 400 theo OPEN-35.
- **F01/F02** · OpenAPI có `GET /auth/me` nhưng `AuthController` chưa có mapping. Bổ sung hợp đồng đặt lại mật khẩu và xác định thao tác kích hoạt/vô hiệu. Tách quyền đọc cấu hình và quyền sửa. Áp dụng quyền giá theo hành động, kể cả khi giá nằm trong payload loại phòng. Kiểm endpoint xóa phòng theo BR-102 và OPEN-33.
- **F03/F04** · Giữ đường dẫn `/reservations` cho tạo đơn, kiểm tồn, hủy, đổi lịch, check-in và check-out. OpenAPI có đổi lịch nhưng `ReservationController` chưa có mapping. Bổ sung hợp đồng sửa khách và gán/bỏ gán. Đặt `Idempotency-Key` bắt buộc cho tạo, hủy, đổi lịch, check-in và check-out. Chuẩn hóa request, kết quả replay và lỗi của từng endpoint.
- **F05** · Số dư tạm và hóa đơn chỉ đọc theo quyền. Xác định schema check-out gồm hóa đơn, trạng thái đơn/phòng và kết quả thanh toán. Thấy đường thu riêng trong cả OpenAPI lẫn `BillingController`. Quyết định G03 cần được phản ánh đồng thời ở FE, API và TS04.
- **F06** · Danh mục dịch vụ hiện có GET. BR-110 cần hợp đồng Admin thêm/sửa/vô hiệu. `PATCH /cleaning-tasks/{id}/status` phục vụ nhận và hoàn tất. Bổ sung thao tác giao/giao lại riêng cho Quản lý/Lễ tân và mã lỗi theo G09.
- **F07** · `ReportController` có `GET /reports/room-status` nhưng OpenAPI chưa có đường dẫn này. Chuẩn hóa response danh sách trạng thái, vận hành hôm nay và ba nhóm số tiền. Đối chiếu quyền theo BR-124.

YAML phản ánh các quyết định đã duyệt liên quan đến endpoint hiện có. Các endpoint còn thiếu và schema chi tiết được giao cho các đầu việc triển khai nêu trong G01–G10. Việc đối chiếu PL-01 là kiểm tra tĩnh, còn kiểm chứng endpoint thuộc các đầu việc triển khai.

## Đầu vào RTM

| Use case | BR chính | API hoặc thao tác | Suite nghiệm thu |
| --- | --- | --- | --- |
| UC-01/02 | 70–79, 93–94 | Phiên, tài khoản | TS01 |
| UC-03 | 79, 88–89, 110 | Cấu hình, ngày lễ, danh mục | TS01, TS04, TS06 |
| UC-04 | 61, 65, 69, 92, 100–104 | Phòng, loại phòng, bảo trì | TS05 |
| UC-05 | 40–44, 55, 75, 79, 103 | Giá và voucher | TS01, TS04, TS05 |
| UC-06 | 06, 120–124 | Báo cáo quản trị | TS07 |
| UC-07 | 01–09, 20–27, 55, 60–64, 90–92 | Đặt, kiểm tồn, sửa, đổi lịch, hủy, gán phòng | TS02 |
| UC-08 | 08, 10, 24, 65–66, 80–82, 90, 92 | Check-in | TS03 |
| UC-09 | 50–55, 83–87, 90–92, 111 | Số dư, check-out, hóa đơn | TS03, TS04 |
| UC-10 | 34–37, 55, 110 | Phát sinh dịch vụ/hư hại | TS06 |
| UC-11 | 69, 111, 113–114 | Danh sách và giao việc | TS05 |
| UC-12 | 06, 120, 124 | Vận hành hôm nay | TS07 |
| UC-13 | 65, 112–114 | Nhận và hoàn tất việc dọn | TS05 |

An Thùy phụ trách PL-01, BE-01, BE-02, FE-01 và OPS-01. Võ Đạt phụ trách DB-01/QA-01. Văn Diễn phụ trách BE-03 và Vy Vy phụ trách BE-05. Hai đầu việc BE-03/05 do An Thùy review theo bảng phân công. Mỗi nhóm mang các tiêu chí kiểm chứng tương ứng sang nhánh thực hiện và RTM.
