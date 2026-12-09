# Báo cáo lược đồ CSDL v2

Người thiết kế: Võ Thành Đạt · Cập nhật: 28/11/2026
Căn cứ: TEAM12_SRS.docx mục 4.3 (Table 2–16) cho bảng và cột; HMS – Business Rules v1.2 cho ràng buộc (BR thắng SRS khi mâu thuẫn).

## 1. File

| File | Nội dung |
| --- | --- |
| `db/migration/V1__init_schema.sql` | 15 bảng theo SRS 4.3, PK UUID, 136 ràng buộc có tên (PK, FK, CHECK, UNIQUE, EXCLUDE), 8 unique index, 8 trigger và hàm `reservation_occupancy` |
| `db/migration/V2__seed_data.sql` | Dữ liệu mẫu theo Phụ lục BR v1.2 |
| `db/test/test_constraints.sql` | 237 case kiểm ràng buộc; mỗi case bị chặn phải bị chặn **đúng tên ràng buộc** mong đợi |
| `db/HMS_DB_Schema.md` | Tài liệu lược đồ: quyết định thiết kế, ERD, chống overbooking, truy vết BR → ràng buộc, những gì CSDL không kiểm |
| `db/DB_REPORT.md` | File này |
| `db/original_v1/` | Bản v1 (18/11/2026) giữ để đối chiếu, không dùng để chạy |

## 2. Đối chiếu SRS 4.3 ↔ cột vật lý

Quy tắc: tên vật lý = snake_case của tên SRS. Không có cột ngoài SRS. Không thiếu cột nào của SRS.

| SRS | Bảng vật lý | Cột SRS → cột vật lý (kiểu) |
| --- | --- | --- |
| Table 2 USERS | `users` | UserID → user_id (UUID PK) · Username → username (VARCHAR 30) · PasswordHash → password_hash (VARCHAR 255) · Role → role (VARCHAR 20) · Active → active (BOOLEAN) · FailedLoginAttempts → failed_login_attempts (SMALLINT) · LockedUntil → locked_until (TIMESTAMPTZ) · Version → version (BIGINT) |
| Table 3 AUTH_TOKENS | `auth_tokens` | TokenValue → token_value (VARCHAR 128 PK) · UserID → user_id (UUID FK) · RoleSnapshot → role_snapshot (VARCHAR 20) · IssuedAt → issued_at · ExpiresAt → expires_at (TIMESTAMPTZ) · Revoked → revoked (BOOLEAN) |
| Table 4 ROOM_TYPES | `room_types` | RoomTypeID → room_type_id (UUID PK) · RoomTypeName → room_type_name (VARCHAR 50) · BaseNightlyRate → base_nightly_rate (NUMERIC 15,0) · MaxCapacity → max_capacity (SMALLINT) |
| Table 5 ROOMS | `rooms` | RoomID → room_id · RoomNumber → room_number (VARCHAR 10) · RoomTypeID → room_type_id (FK) · Status → status · MaintenanceReason → maintenance_reason (VARCHAR 200) · EverUsed → ever_used · Deleted → deleted · Version → version |
| Table 6 RESERVATIONS | `reservations` | ReservationID → reservation_id · BookingType → booking_type · RoomTypeID → room_type_id · AssignedRoomID → assigned_room_id · CreatedByUserID → created_by_user_id · Status → status · GuestName → guest_name · GuestPhone → guest_phone · GuestEmail → guest_email · VIPGuest → vip_guest · AdultCount → adult_count · Child6to11Count → child_6to11_count · ChildUnder6Count → child_under6_count · CheckInDate → check_in_date · CheckOutDate → check_out_date (DATE) · HourlyStartTime → hourly_start_time (TIME) · HourlyDurationHours → hourly_duration_hours · DepositRequired → deposit_required · DepositPaid → deposit_paid · DepositForfeited → deposit_forfeited (BOOLEAN) · SnapNightlyRate → snap_nightly_rate · SnapVoucherCode/Type/Value/MaxDiscount → snap_voucher_code/type/value (NUMERIC 10,2)/max_discount · SnapDepositRatePercent → snap_deposit_rate_percent · SnapServiceFeeRatePercent → snap_service_fee_rate_percent · SnapVATRatePercent → snap_vat_rate_percent · CreatedAt → created_at · CancelledAt → cancelled_at · NoShowAt → no_show_at · ActualCheckInTime → actual_check_in_time · ActualCheckOutTime → actual_check_out_time · Version → version |
| Table 7 RESERVATION_HOLIDAY_NIGHTS | `reservation_holiday_nights` | ReservationID → reservation_id · MonthDay → month_day (VARCHAR 5); PK kép |
| Table 8 VOUCHERS | `vouchers` | Code → code (VARCHAR 30 PK) · Type → type · Value → value (NUMERIC 10,2) · MaxDiscount → max_discount · MinNights → min_nights · ValidFrom → valid_from · ValidTo → valid_to |
| Table 9 SYSTEM_CONFIG | `system_config` | ID → id (SMALLINT = 1) · DepositRatePercent → deposit_rate_percent · ServiceFeeRatePercent → service_fee_rate_percent · VATRatePercent → vat_rate_percent · UpdatedAt → updated_at |
| Table 10 HOLIDAYS | `holidays` | MonthDay → month_day (PK) · HolidayName → holiday_name |
| Table 11 SERVICE_CATALOG_ITEMS | `service_catalog_items` | Code → code (PK) · Name → name · Category → category · UnitPrice → unit_price · Active → active |
| Table 12 SERVICE_CHARGE_LINES | `service_charge_lines` | ChargeLineID → charge_line_id · ReservationID → reservation_id · CreatedByUserID → created_by_user_id · ServiceType → service_type · ItemCode → item_code (FK) · Quantity → quantity · UnitPriceSnapshot → unit_price_snapshot · DamageNote → damage_note |
| Table 13 CLEANING_TASKS | `cleaning_tasks` | TaskID → task_id · RoomID → room_id · ReservationID → reservation_id (UNIQUE) · AssignedHousekeeperID → assigned_housekeeper_id · Status → status · CreatedAt → created_at · CompletedAt → completed_at · Version → version |
| Table 14 INVOICES | `invoices` | InvoiceID → invoice_id · ReservationID → reservation_id (UNIQUE) · IssuedByUserID → issued_by_user_id · Status → status · RoomCharge → room_charge · HolidaySurcharge → holiday_surcharge · EarlyCheckInSurcharge → early_check_in_surcharge · LateCheckOutSurcharge → late_check_out_surcharge · ExtraAdultSurcharge → extra_adult_surcharge · ExtraChildSurcharge → extra_child_surcharge · Discount → discount · ServiceFeeBase → service_fee_base · ServiceFee → service_fee · ExtraServicesTotal → extra_services_total · TaxableAmount → taxable_amount · VATAmount → vat_amount · TotalAmount → total_amount · DepositPaid → deposit_paid · AmountDue → amount_due · IssuedAt → issued_at |
| Table 15 PAYMENT_TRANSACTIONS | `payment_transactions` | TransactionID → transaction_id (VARCHAR 64 PK) · ReservationID → reservation_id (nullable) · InvoiceID → invoice_id (nullable) · CreatedByUserID → created_by_user_id · Type → type · Amount → amount · Status → status · IdempotencyKey → idempotency_key (UNIQUE) · CreatedAt → created_at |
| Table 16 IDEMPOTENCY_RECORDS | `idempotency_records` | IdempotencyKey → idempotency_key (PK) · RequestHash → request_hash (CHAR 64) · ResponseStatus → response_status (nullable = đang xử lý) · ResponseBodyJSON → response_body_json (JSONB) · LockedTimestamp → locked_timestamp · CreatedAt → created_at |

### So với bản v1 (`db/original_v1/`)

| v1 | v2 | Lý do |
| --- | --- | --- |
| PK `BIGINT IDENTITY` | PK `UUID` | SRS dùng UUIDv4; domain nhận id truyền vào trước khi lưu |
| 16 bảng, có `reservation_child` | 15 bảng theo SRS | Số trẻ được đếm và chốt lúc đặt (BR-31) |
| `hourly_start` (timestamptz), `occupancy_start/end` | `check_in_date`, `hourly_start_time` (giờ địa phương) | Theo SRS; khoảng chiếm tính bằng hàm `reservation_occupancy` |
| `voucher_id` (FK), `voucher_min_nights_snap` | Snapshot voucher theo giá trị, không FK | SRS Table 6, BR-55 |
| `deposit_forfeited` NUMERIC | BOOLEAN | SRS; số tiền cọc mất = `deposit_paid` của đơn có cờ (mục 5) |
| `purpose` + `direction`, `gateway_txn_id` | `type` 4 giá trị, `transaction_id` sinh từ key | SRS Table 15 |
| `invoice.discount_source`, `check_out_at` | Không có | Không có trong SRS; doanh thu BR-122 theo `reservations.actual_check_out_time` |
| `cleaning_task.started_at`, `done_at`, `cancelled_at` | `completed_at` | SRS Table 13; thứ tự bước BR-112 giữ ở domain |
| Không có `ever_used`, `deleted`, `issued_by`, `created_by` trên giao dịch | Có | SRS Table 5, 14, 15; BR-93, BR-102 |

## 3. Kết quả chạy

Môi trường: Neon, PostgreSQL 17.12; client psql 17.12; `psql -X -v ON_ERROR_STOP=1`.

| Lần chạy (29/11/2026) | V1 | V2 | Test |
| --- | --- | --- | --- |
| Schema tạm, lần 1 | exit 0 (3,5 s) | exit 0 (1,1 s) | exit 0 (14,8 s), **237 passed / 0 failed** |
| Schema tạm, lần 2 | exit 0 (3,6 s) | exit 0 (1,1 s) | exit 0 (14,4 s), **237 / 0**, kết quả giống hệt lần 1 |
| Dựng lại `public` | exit 0 (3,9 s) | exit 0 (1,2 s) | exit 0 (14,2 s), **237 / 0** |

- Chỉ có NOTICE "extension already exists", không có ERROR, WARNING.
- Thời gian gồm độ trễ mạng tới Neon (Singapore).
- Sau khi dựng `public`: 15 bảng, 136 ràng buộc có tên, 8 unique index, 8 trigger, seed 5 user / 3 loại phòng / 6 phòng / 4 ngày lễ / 6 mục dịch vụ / 2 voucher / 1 cấu hình, 0 đơn (bộ test tự ROLLBACK).

**Kiểm chứng bộ test bắt được lỗi** (đột biến trên bản 21/11; các case mới ngày 29/11 chỉ PASS khi lỗi trả về đúng tên ràng buộc, chạy trong giao dịch rồi ROLLBACK):
- Đổi tên ràng buộc mong đợi của một case: 1 case FAIL, exit 3. Như vậy `expect_fail` không nhận "mọi lỗi".
- Bỏ CHECK giờ kết thúc ≤ 24:00 và trigger `ever_used`: 6 case FAIL, exit 3.

**Ràng buộc chưa có case chặn trực tiếp:** chủ yếu là PK, FK và CHECK giá trị enum (`ck_room_status`, `ck_task_status`, `ck_txn_status`, `ck_txn_type`, `ck_scl_type`, `ck_voucher_type`, `ck_catalog_category`). Trigger `trg_room_mark_ever_used` được kiểm gián tiếp qua case `expect_eq` "phòng 201 vẫn ghi nhận đã từng dùng".

### Tự chạy lại

Trên một DB PostgreSQL ≥ 14 **trống** (bộ test giả định chỉ có dữ liệu seed):
```bash
psql "$DB_URL" -X -v ON_ERROR_STOP=1 -f db/migration/V1__init_schema.sql
psql "$DB_URL" -X -v ON_ERROR_STOP=1 -f db/migration/V2__seed_data.sql
psql "$DB_URL" -X -v ON_ERROR_STOP=1 -f db/test/test_constraints.sql
```
Bước 3 in bảng kết quả từng case và dòng `passed | failed | total`. Có case sai thì lệnh trả mã thoát khác 0. **Bắt buộc có `ON_ERROR_STOP=1`**: thiếu cờ này thì psql vẫn trả 0 dù có case sai.

## 4. Những điểm đã xử lý so với nhận xét lược đồ v1

| Vấn đề | Xử lý trong v2 |
| --- | --- |
| Chống xóa phòng đã dùng (BR-102) | `ever_used` bật khi gán phòng và không tắt khi bỏ gán; chỉ xóa mềm/xóa cứng phòng AVAILABLE chưa từng dùng |
| Email (BR-09) | Giữ dạng `tên@miền`, tối đa 100 ký tự, không bắt dấu chấm, khớp lớp domain |
| HOURLY (BR-04) | 5 CHECK riêng: đủ trường, cùng ngày, bắt đầu 06:00–22:00, 1–10 giờ, kết thúc ≤ 24:00 |
| `invoice_id` của giao dịch (BR-91) | Chỉ có với giao dịch check-out, **không** bắt NOT NULL: giao dịch ghi ở bước (3), trước khi tạo hóa đơn ở bước (4) |
| `reservation_id` của giao dịch (BR-26, BR-91) | Cho phép rỗng với lần thu cọc ghi trước khi có đơn |
| Người xuất hóa đơn, người tạo giao dịch | `issued_by_user_id`, `created_by_user_id` NOT NULL |
| Lưu thời điểm t trước khi gọi gateway (BR-91 bước 2) | `idempotency_records.response_status` cho phép NULL (đang xử lý) |
| Đơn hủy, no-show còn giữ phòng (BR-08, BR-24) | `ck_res_released_room` |
| Test chỉ kiểm "có lỗi" | `expect_fail` so đúng tên ràng buộc; thêm biên trong sát mốc và kịch bản BR-60 nguyên văn |

## 5. Quyết định thiết kế đã chốt (Đạt, 21/11/2026)

Các quyết định dưới đây ghi theo số của bảng điểm mở chung `backend/hms-domain/docs/OPEN_ITEMS.md`. Comment trong `V1__init_schema.sql` còn dùng số cũ (OPEN-17 là OPEN-32, OPEN-18 là OPEN-33); xem mục "Ánh xạ số cũ" của bảng đó.

| Mã | BR | Quyết định |
| --- | --- | --- |
| OPEN-31 | BR-122, BR-25 | Dòng "tiền hoàn" của báo cáo kỳ = tổng `DEPOSIT_REFUND` và `CHECKOUT_REFUND` SUCCEEDED trong kỳ, gồm cả hoàn chênh lệch khi đổi lịch |
| OPEN-32 | BR-122, BR-21, BR-24 | Cọc mất của đơn = `deposit_paid` của đơn CANCELLED/NO_SHOW có `deposit_forfeited = TRUE`, tính theo `cancelled_at` / `no_show_at`; CSDL chặn cờ ở trạng thái khác |
| OPEN-33 | BR-102, BR-61, BR-120 | Xóa phòng là xóa mềm; phòng `deleted` không tính nguồn cung và báo cáo; số phòng được dùng lại; xóa cứng chỉ cho phòng AVAILABLE chưa từng dùng (để xóa được loại phòng) |

## 6. Hạn chế đã biết

- `NUMERIC(n,2)` làm tròn ngầm giá trị có hơn 2 chữ số thập phân (BR-44, BR-88). Việc từ chối thuộc domain.
- Khoảng chiếm so theo giờ địa phương, giả định mọi đơn cùng múi giờ Asia/Ho_Chi_Minh (BR-06); Việt Nam không có giờ mùa hè.
- CSDL không chứng minh được nhiệm vụ dọn phòng đã qua IN_PROGRESS trước DONE, vì SRS không có cột thời điểm bắt đầu.
- Hai voucher seed có hạn tới 31/12/2026 đúng theo Phụ lục BR; demo sau mốc này sẽ thấy voucher hết hạn.
- Chưa có bảng lịch sử Flyway trên DB đã dựng bằng psql: khi đưa Flyway vào, dựng lại schema hoặc dùng `baselineOnMigrate`.

## 7. Vòng sửa theo nhận xét nhóm trưởng (29/11/2026)

| Nhận xét | Xử lý | Case kiểm |
| --- | --- | --- |
| `ever_used` có thể bị đặt ngược về FALSE | `trg_room_ever_used_monotonic`: chặn TRUE → FALSE | Đặt ngược về FALSE; đặt ngược và xóa trong cùng lệnh |
| Mã voucher chưa giới hạn chữ/số viết hoa (SRS Table 8) | `ck_voucher_code_format` `^[A-Z0-9]{1,30}$` thay cho kiểm "không rỗng"; bỏ `ux_voucher_code_ci` (PK đã bảo đảm duy nhất); snapshot trên đơn dùng cùng định dạng (`ck_res_voucher_snap_code_format`) | Chữ thường, ký tự đặc biệt, toàn khoảng trắng, 30 ký tự OK, 31 ký tự, trùng mã |
| Loại phòng của đơn và phòng được gán (BR-81) | `trg_res_room_type_match` (đơn CONFIRMED, CHECKED_IN); `trg_room_type_change_guard` (không đổi loại phòng đang gán cho đơn hiệu lực; phòng chỉ có lịch sử vẫn đổi được theo BR-102) | Gán phòng khác loại; đổi loại đơn; đổi loại phòng đang gán; đổi loại phòng chưa gán và phòng có lịch sử (OK) |
| Các quan hệ chéo bảng khác | `fk_txn_invoice_same_reservation` (BR-86, BR-91); `fk_scl_item_category` (BR-34, BR-35, BR-110); `trg_task_room_match` (BR-111); `trg_task_assignee_housekeeper` (BR-113) | Hóa đơn của đơn khác; minibar dùng mục giặt ủi và ngược lại; nhiệm vụ sai phòng; giao cho Lễ tân, cho HOUSEKEEPER bị vô hiệu hóa |

Bộ test tăng từ 219 lên 237 case. Lớp domain hiện chưa kiểm định dạng mã voucher (`Voucher.create` chỉ kiểm không rỗng), nên cần thống nhất để API trả 400 thay vì lỗi CSDL; đã ghi thành điểm mở OPEN-35.

## 8. Đối chiếu JPA ↔ lược đồ v2 (DB-01, 10/12/2026)

Phạm vi: `backend/src/main/java/com/team12/hms/infrastructure/persistence` (entity, repository, adapter). Domain, service, controller không đổi.

### Kết quả chạy

| Kiểm | Kết quả |
| --- | --- |
| PostgreSQL | 17.12 (`postgres:17-alpine`, `docker compose up -d postgres-db`) |
| Bộ ràng buộc trên DB riêng `hms_ctest` | 237 / 0 / 237, log `db/test/constraints_run_20261210.log` |
| Flyway trên DB trắng | Áp dụng V1, V2 |
| `ddl-auto: validate` | Trước khi sửa: lỗi `missing column [token] in table [auth_tokens]`. Sau khi sửa: qua cả 15 bảng |
| API với seed | Đăng nhập `admin01`, `letan01` (mật khẩu seed V2); `GET /rooms`, `/room-types`, `/config` trả 200 đúng dữ liệu seed; token có TTL 30 phút, `role_snapshot` đúng vai trò; đăng xuất đặt `revoked = true` |

### Quy tắc map

| Mục | Quy tắc |
| --- | --- |
| Khóa chính UUID | Tên cột theo v2 (`user_id`, `room_id`…); ứng dụng sinh trong `@PrePersist`, không dùng `@GeneratedValue` |
| Enum (VARCHAR + CHECK) | Giữ `String` trong entity; giá trị hợp lệ ghi ở Javadoc, CSDL chặn bằng CHECK. Chuyển sang enum của domain ở adapter (BE-01 chọn hms-domain) |
| Khóa lạc quan | `@Version Long` ở `users` (BR-94), `rooms`, `reservations` (BR-92), `cleaning_tasks` (BR-114); `room_types` khóa bằng `FOR UPDATE` nên không có version |
| Thời gian | TIMESTAMPTZ → `Instant`; DATE → `LocalDate`; TIME → `LocalTime` (giờ địa phương, BR-06) |
| Số | NUMERIC → `BigDecimal`; SMALLINT → `short`/`Short` (Hibernate báo lệch kiểu nếu dùng `int`) |
| Kiểu đặc biệt | `request_hash` CHAR(64) → `@JdbcTypeCode(SqlTypes.CHAR)`; `response_body_json` JSONB → `@JdbcTypeCode(SqlTypes.JSON)` |
| Cột có DEFAULT now() | Hibernate ghi NULL tường minh nên DEFAULT không áp dụng; entity đặt giá trị trong `@PrePersist` nếu ứng dụng chưa đặt |
| `rooms.ever_used` | Chỉ đọc (`insertable = false, updatable = false`): trigger đặt TRUE khi gán phòng và cấm đặt ngược (BR-102) |
| Cọc (BR-26, OPEN-32) | `deposit_required`, `deposit_paid` là tiền; `deposit_forfeited` là cờ. Số cọc mất = `deposit_paid` khi cờ bật |

### Từng bảng

| Bảng | Entity | Trước DB-01 | Sau DB-01 |
| --- | --- | --- | --- |
| `users` | `UserEntity` | Cột `id`, `full_name`, `phone`, `email`, `is_active`, `failed_attempts`, `created_at`; thiếu `version` | Đủ 8 cột v2 |
| `auth_tokens` | `AuthTokenEntity` | PK `token` UUID; thiếu `role_snapshot`, `revoked` | PK `token_value` VARCHAR(128); đủ 6 cột |
| `room_types` | `RoomTypeEntity` | Cột `id`, `name` | Đủ 4 cột |
| `rooms` | `RoomEntity` | Cột `id`, `floor`; thiếu `ever_used`, `version` | Đủ 8 cột |
| `reservations` | `ReservationEntity` | Cột `id`, `reservation_code`, `room_id`, `child_count`, `total_price`; `deposit_forfeited` là số; thiếu 18 cột v2 | Đủ 34 cột |
| `reservation_holiday_nights` | `ReservationHolidayNightEntity` | Chưa có | Mới, khóa kép `@IdClass` |
| `vouchers` | `VoucherEntity` | Chưa có | Mới |
| `system_config` | `SystemConfigEntity` | PK UUID sinh tự động; thiếu `updated_at` | PK SMALLINT = 1; đủ 5 cột |
| `holidays` | `HolidayEntity` | Chưa có | Mới |
| `service_catalog_items` | `ServiceCatalogItemEntity` | Chưa có | Mới |
| `service_charge_lines` | `ServiceChargeLineEntity` | Chưa có | Mới |
| `cleaning_tasks` | `CleaningTaskEntity` | PK sinh tự động | Đủ 8 cột |
| `invoices` | `InvoiceEntity` | Cột `id`, `invoice_number`, `created_at`, tên cột phụ thu, giảm giá, cọc khác v2; thiếu `issued_by_user_id`, `service_fee_base`, `taxable_amount` | Đủ 20 cột |
| `payment_transactions` | `PaymentTransactionEntity` | Chưa có | Mới |
| `idempotency_records` | `IdempotencyRecordEntity` | Chưa có | Mới |

### Chỗ hở còn lại (domain cũ `com.team12.hms.domain`, chờ BE-01 chuyển sang hms-domain)

- Domain cũ không có `created_by_user_id`, số trẻ em theo nhóm tuổi, VIP, snapshot tỷ lệ và voucher của đơn, và `issued_by_user_id` của hóa đơn. Tạo đơn mới và phát hành hóa đơn bằng service cũ sẽ bị CSDL từ chối (NOT NULL). Đây là hành vi đúng của lưới an toàn.
- v2 không có mã đơn, email người dùng, tầng phòng, họ tên: `findByReservationCode`, `findByEmail` trả rỗng; `floor = 0`; `fullName` lấy bằng username.
- Domain cũ không giữ giá trị token khi đọc lại (`AuthToken` tự sinh UUID mới); bộ lọc hiện chỉ dùng `userId`.
