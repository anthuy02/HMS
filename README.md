# Hotel Management System (HMS)

HMS là web app quản lý khách sạn của Nhóm 12. Ứng dụng hỗ trợ quản lý phòng, đặt theo đêm và theo giờ, nhận và trả phòng, ghi phí dịch vụ, xuất hóa đơn, giao việc dọn phòng và xem báo cáo theo quyền.

Hướng dẫn này dựng HMS từ source code với React và Vite, API Spring Boot và PostgreSQL 17. Dữ liệu mẫu được Flyway nạp vào PostgreSQL để đăng nhập và chạy thử nghiệp vụ.

## Cài đặt bằng Docker Compose

### 1. Chuẩn bị

- Windows hoặc macOS dùng Docker Desktop. Mở Docker Desktop và đợi Docker Engine sẵn sàng. Trên Linux có thể dùng Docker Engine với Compose plugin. [Hướng dẫn cài Docker Compose](https://docs.docker.com/compose/install/)
- Cần kết nối Internet cho lần build đầu để tải các Docker image và thư viện.
- Giải nén gói source đã nộp hoặc lấy source bằng Git nếu có quyền truy cập.

```sh
git clone https://github.com/anthuy02/HMS.git
cd HMS
```

Trong thư mục chứa `docker-compose.yml`, kiểm tra Docker đã sẵn sàng.

```sh
docker version
docker compose version
```

### 2. Dựng và chạy ứng dụng

```sh
docker compose up --build --wait --wait-timeout 240
docker compose ps
```

| Thành phần | Địa chỉ mặc định |
| --- | --- |
| Trang đăng nhập | [http://localhost:5173](http://localhost:5173) |
| Kiểm tra API | [http://localhost:8080/api/actuator/health](http://localhost:8080/api/actuator/health) |
| PostgreSQL | `localhost:5432`, database `hms_db`, user `hms_user` |

API kiểm tra sức khỏe trả về `{"status":"UP"}` khi backend đã sẵn sàng. Frontend gọi `/api` qua Nginx. Khi dùng volume mới, Flyway tự chạy migration để tạo schema, nạp dữ liệu mẫu và bổ sung thông tin hồ sơ nhân viên.

### 3. Đăng nhập và chạy thử

Tài khoản mẫu bên dưới dùng chung mật khẩu `Hotel@2026`. Các tài khoản này dành cho bản cài đặt đồ án trên máy cục bộ.

| Tên đăng nhập | Vai trò | Có thể thử |
| --- | --- | --- |
| `admin01` | Quản trị viên | Quản lý tài khoản, đặt lại mật khẩu, cấu hình cọc, phí dịch vụ và VAT |
| `quanly01` | Quản lý | Xem tổng quan và báo cáo |
| `letan01` | Lễ tân | Đặt phòng, nhận và trả phòng, ghi dịch vụ và giao việc dọn phòng |
| `donphong01` hoặc `donphong02` | Nhân viên buồng phòng | Nhận nhiệm vụ và xác nhận đã dọn xong |

Để thử một lượt, đăng nhập bằng `letan01`, tạo đơn nhận phòng hôm nay, gán phòng, check-in rồi check-out để phát hành hóa đơn. Sau đó giao việc dọn phòng và đăng nhập bằng tài khoản buồng phòng để hoàn tất. Dữ liệu phát sinh được lưu trong PostgreSQL. Bản đồ án dùng cổng thanh toán mô phỏng cho thu và hoàn tiền.

### 4. Kiểm tra dữ liệu và dừng ứng dụng

Các lệnh sau kiểm tra migration đã chạy thành công và tài khoản đã được nạp vào DB:

```sh
docker compose exec -T postgres-db psql -U hms_user -d hms_db -c "SELECT version, success FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank;"
docker compose exec -T postgres-db psql -U hms_user -d hms_db -c "SELECT username, role FROM users ORDER BY username;"
```

Dừng các dịch vụ bằng `docker compose down`. Dữ liệu được giữ trong volume `pgdata` và sẽ được dùng lại ở lần chạy tiếp theo. Khi cần một bộ dữ liệu mới để demo, chạy dưới tên project khác, ví dụ `docker compose -p hms-demo up --build --wait --wait-timeout 240` sau khi dừng project đang dùng các cổng mặc định.

Nếu Maven bị gián đoạn khi tải thư viện, chạy lại lệnh `docker compose up --build --wait --wait-timeout 240` sau khi kết nối ổn định. Nếu container đã được tạo nhưng ứng dụng chưa lên, xem log bằng `docker compose logs --tail=100 postgres-db backend-server frontend-client`.

Nếu cổng bị chiếm, có thể đặt `HMS_WEB_PORT`, `HMS_API_PORT` hoặc `HMS_DB_PORT` trước khi chạy Compose. Ví dụ đổi cổng web sang `5174` trong PowerShell:

```powershell
$env:HMS_WEB_PORT = '5174'
docker compose up --build --wait --wait-timeout 240
```

## Chạy trực tiếp trên Windows

Dùng cách này nếu đã cài PostgreSQL 17, JDK 17, Maven 3.9 và Node.js 22 LTS. Các lệnh dưới đây dùng PowerShell.

### 1. Tạo cơ sở dữ liệu

Khởi động PostgreSQL và đăng nhập bằng tài khoản quản trị PostgreSQL:

```powershell
psql -h 127.0.0.1 -U postgres -d postgres
```

Nếu PowerShell chưa nhận lệnh `psql`, mở **SQL Shell (psql)** từ menu Start và kết nối bằng thông tin trên.

Trong `psql`, tạo tài khoản và database trống. Dùng mật khẩu cục bộ của bạn ở cả câu lệnh SQL và bước cấu hình backend.

```sql
CREATE ROLE hms_user WITH LOGIN PASSWORD 'thay-bang-mat-khau-db-cuc-bo';
CREATE DATABASE hms_db OWNER hms_user;
```

Thoát `psql` bằng `\q`. Nếu PostgreSQL đang dùng cổng khác, sửa cổng trong lệnh `psql` và URL JDBC bên dưới.

### 2. Chạy backend

Từ thư mục gốc của source, build và chạy Spring Boot. Backend tự áp dụng Flyway vào database vừa tạo.

```powershell
$env:SPRING_PROFILES_ACTIVE = 'dev'
$env:SPRING_DATASOURCE_URL = 'jdbc:postgresql://localhost:5432/hms_db'
$env:SPRING_DATASOURCE_USERNAME = 'hms_user'
$env:SPRING_DATASOURCE_PASSWORD = 'thay-bang-mat-khau-db-cuc-bo'
mvn -pl backend -am package "-Dmaven.test.skip=true"
java -jar backend/target/hotel-management-system-backend-1.0.0.jar
```

Giữ terminal này mở và đợi [điểm kiểm tra API](http://localhost:8080/api/actuator/health) trả trạng thái `UP`.

### 3. Chạy frontend

Mở terminal PowerShell thứ hai tại thư mục gốc:

```powershell
cd frontend
npm.cmd ci
$env:VITE_USE_MOCK = 'false'
$env:VITE_API_BASE_URL = 'http://localhost:8080/api'
npm.cmd run dev -- --port 5173 --strictPort
```

Mở [http://localhost:5173](http://localhost:5173) và đăng nhập bằng tài khoản mẫu ở trên. Dùng `Ctrl+C` trong từng terminal để dừng frontend và backend.

## Tài liệu đi kèm

- [Đặc tả yêu cầu phần mềm (SRS)](docs/SRS_Hotel_Management_System.md)
- [Quy tắc nghiệp vụ](docs/BR_v1.2.md)
- [Hợp đồng API OpenAPI](docs/api-contract/openapi.yaml)
- [Kế hoạch kiểm thử](docs/Test_Plan_HMS.md)
