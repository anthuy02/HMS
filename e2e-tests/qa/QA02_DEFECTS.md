# QA-02 Defect Report

**Tổng kết hiện hành: 0 defect.**

Phạm vi đã chạy (sau Vòng sửa 1):
- Bộ Concurrency 100 vòng (`C01–C21`, tổng 2.100 vòng chạy đa luồng thật qua `MockMvc` + PostgreSQL 17 Testcontainers + kiểm tra bất biến DB cuối `I1–I8` sau mỗi vòng): **0 defect**.
- Bộ Fault Injection BR-91 & Idempotency BR-90 (`F01–F12`, đã chuẩn hóa oracle F02 theo `docs/BR_v1.2.md:164`): **0 defect**.
- Bộ RBAC Matrix (20 hành động × mọi endpoint gộp × 4 vai trò + không token + BR-77), Money Oracles A–E (15 khoản) + 44 giá trị biên, TS06 Service Boundaries, TS07 Report Oracles, và toàn bộ 155 ca `dau_viec = QA-02` trong `RTM.csv`: **0 defect**.

---

## Đã rút lại

### ~~QA02-D01~~ (Đã rút lại — lý do: oracle sai, `BR_v1.2.md:164`)

- **tc_id:** `TS04-BR91-01` (F02)
- **Lý do rút lại:** `docs/BR_v1.2.md` dòng 164 quy định rõ: *"Thời điểm check-out thực tế t được chốt ở lần gọi đầu tiên của một idempotency key (BR-91), nên retry không đổi phụ thu."* Do đó việc hệ thống giữ `actual_check_out_time = t1` khi retry sau lỗi bước 2 là **đúng với BR** (không phải lỗi code). Oracle ban đầu yêu cầu `t = t2` là sai và đã được sửa trong `Qa02FaultInjectionTest#f02_ts04Br91_01_step2FailureAndRetry` (`t1 = 11:55`, `t2 = 12:05`, assert `actual_check_out_time = t1`, `late = 0`, `total = 693.000`, `amountDue = 513.000`).
