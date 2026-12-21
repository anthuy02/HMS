# QA-02 Defect Report

Phạm vi đã chạy:
- Bộ Concurrency 100 vòng (`C01–C21`, tổng 2.100 vòng chạy đa luồng thật qua `MockMvc` + PostgreSQL 17 Testcontainers + kiểm tra bất biến DB cuối `I1–I8` sau mỗi vòng): **0 defect**.
- Bộ Fault Injection BR-91 & Idempotency BR-90 (`F01–F12`): **1 defect (`QA02-D01`)**.
- Bộ RBAC Matrix (20 hành động × 4 vai trò + không token + BR-77), Money Oracles A–E (15 khoản) + biên API, và toàn bộ 155 ca `dau_viec = QA-02` trong `RTM.csv`: **0 defect bổ sung**.

---

## QA02-D01: Thời điểm `locked_timestamp` (t) bị chốt và lưu trước bước 2 BR-91 nên retry sau lỗi bước 2 dùng sai thời điểm `t1` thay vì `t2`

- **Mức độ:** Trung bình
- **tc_id:** `TS04-BR91-01` (F02)
- **BR:** `BR-91`
- **Bước tái hiện:**
  1. Dựng một đơn `CHECKED_IN` hợp lệ (phòng `OCCUPIED`, `amountDue = 513.000`).
  2. Đặt `ClockProvider` tại `t1 = 2026-08-11T11:00:00+07:00` (`2026-08-11T04:00:00Z`).
  3. Tiêm lỗi vào bước 2 BR-91 (`JpaIdempotencyStoreAdapter#saveInProgressData` ném exception trước khi lưu dữ liệu bước 2).
  4. Gửi `POST /api/reservations/{id}/check-out` với `Idempotency-Key = K` và `{"paymentAmount": 513000}` -> yêu cầu thất bại do lỗi bước 2, không gọi gateway, không tạo hóa đơn.
  5. Bỏ tiêm lỗi, đổi `ClockProvider` sang `t2 = 2026-08-11T11:15:00+07:00` (`2026-08-11T04:15:00Z`).
  6. Retry `POST /api/reservations/{id}/check-out` với cùng `Idempotency-Key = K` và cùng body.
- **Kỳ vọng theo BR-91:**
  - Bước (1) khóa đơn/phòng; bước (2) tính số tiền và chốt thời điểm thực tế `t`, lưu cùng `Idempotency-Key`.
  - Lỗi ở bước (1) hoặc (2): không đổi gì; vì bước (2) chưa commit nên khi retry ở thời điểm `t2`, `actual_check_out_time` (`t`) phải là `t2 = 2026-08-11T04:15:00Z`.
- **Thực tế:**
  - Lần retry trả HTTP `200 OK`, nhưng truy vấn DB:
    `SELECT actual_check_out_time FROM reservations WHERE reservation_id = ?`
    trả về `2026-08-11T04:00:00Z` (`t1`) thay vì `2026-08-11T04:15:00Z` (`t2`).
  - Log thực tế từ `Qa02FaultInjectionTest#f02_ts04Br91_01_step2FailureAndRetry`:
    ```
    [QA-02][F02] t1=2026-08-11T04:00:00Z, t2=2026-08-11T04:15:00Z, actual_check_out_time=2026-08-11T04:00:00Z
    AssertionError: expected: 2026-08-11T04:15:00Z but was: 2026-08-11T04:00:00Z
    ```
  - Tác động nghiệp vụ: nếu lần gọi đầu thất bại ở bước 1/2 lúc `11:55` (chưa trễ) và lần retry diễn ra lúc `12:05` (đã qua mốc trễ 12:00 của BR-11), hệ thống vẫn tính theo `11:55` dù bước 2 chưa từng commit.
- **Vòng fail đầu tiên:** Tất định (lỗi ngay lần chạy đầu tiên; không phải concurrency).
- **File:dòng nghi vấn:**
  - `backend/hms-domain/src/main/java/com/hms/application/IdempotencyGuard.java:63-80` (`begin(...)` gọi `checkAndLock(idempotencyKey, requestHash, now, now)` trước bước 1/2 và trả `existingRecord.getLockedTimestamp()` khi `RESUME_INCOMPLETE` dù `response_body_json` bước 2 còn `NULL`).
  - `backend/src/main/java/com/team12/hms/infrastructure/persistence/adapter/JpaIdempotencyStoreAdapter.java:149-151` (`checkAndLock` commit ngay `locked_timestamp = t1` trong `auxExecutor` trước khi bước 2 chạy và không cập nhật lại `locked_timestamp` khi bước 2 chưa commit).
