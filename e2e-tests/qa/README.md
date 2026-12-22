# QA-01 · RTM, chuẩn TS01–07 và oracle

Phụ trách: Võ Đạt · Review: Văn Diễn · Căn cứ: SRS UC-01–13, BR v1.2, Test Plan, PL-01, sổ OPEN của `hms-domain`.

| File | Nội dung |
| --- | --- |
| `RTM.csv` | 157 ca, phủ 86/86 BR và UC-01–13. Mỗi ca có tiền điều kiện, input, expected, loại test, trạng thái, defect và nhãn chờ xác nhận |
| `oracles/money_oracles.json` | Ví dụ A–E đủ 15 khoản và 44 giá trị biên về tiền, làm tròn, tỷ lệ |
| `oracles/rbac_matrix.csv` | 20 hành động × 4 vai trò |
| `fixtures/money_reference_data.sql` | Loại phòng, phòng và voucher để chạy ví dụ B–E và biên ngày voucher |
| `AUTOMATED_TESTS.csv` | Test tự động nhắc tới từng BR. File này do script sinh |
| `qa01.py` | Bộ kiểm cho các file trên |

```bash
python e2e-tests/qa/qa01.py          # kiểm, mã thoát 1 nếu có lỗi
python e2e-tests/qa/qa01.py --write  # kiểm rồi sinh lại AUTOMATED_TESTS.csv
```

Expected được suy từ câu chữ BR và các quyết định OPEN/PL-01 đã chốt, không lấy từ kết quả chạy code. Script tính lại tiền theo BR bằng `Decimal` để bắt lỗi nhập, không gọi backend.

## Cách dùng RTM

- `tc_id` có dạng `<suite>-<BR>-<số thứ tự>`. Ghi `tc_id` vào tên test hoặc `@DisplayName` để truy vết.
- `tc_test_plan` nối sang mã ca trong Test Plan.
- Sau khi chạy, đổi `trang_thai` thành `Đạt`, `Không đạt` hoặc `Bị chặn`. Ca không đạt ghi mã issue vào `defect`.
- Ca có `cho_xac_nhan` chưa được khóa mã HTTP. Phần còn lại của expected vẫn dùng được.
- `AUTOMATED_TESTS.csv` chỉ cho biết thân test có nhắc BR, không chứng minh test đó phủ đủ biên trong RTM.

Khi mới lập, mọi ca ở trạng thái `Chưa chạy` vì RTM tính theo nghiệm thu trên API, DB và UI. Lớp thuần `hms-domain` đã có test riêng cho phần lớn BR.

## Tài khoản seed cho 4 vai trò

`db/migration/V2__seed_data.sql` đã có đủ tài khoản. Mật khẩu test ở Phụ lục BR.

| Vai trò | Username | Dùng cho |
| --- | --- | --- |
| ADMIN | `admin01` | Tài khoản, cấu hình, danh mục |
| MANAGER | `quanly01` | Giá, voucher, phòng, báo cáo |
| RECEPTIONIST | `letan01` | Đặt phòng, check-in/out, dịch vụ, giao việc dọn |
| HOUSEKEEPER | `donphong01`, `donphong02` | Dọn phòng, ca tranh chấp và sai chủ sở hữu |

Test BR-94 với hai Admin phải tự tạo Admin thứ hai, vì seed chỉ có một.

## Chuẩn suite TS01–07

Tên suite theo Test Plan. Cột "Đang có" là test trên `main@7c84488`.

| Suite | Ca Test Plan | Số ca RTM | Đang có | Còn thiếu ở E2E (QA-03) |
| --- | --- | --- | --- | --- |
| TS01 Xác thực, phân quyền | TC_AUTH_01–04 | 23 | `ts01-auth-rbac.spec.ts` (3 ca), `AuthApiIntegrationTest` | Đăng nhập Quản lý và kiểm màn mặc định của cả 4 vai trò, sai mật khẩu, hết phiên |
| TS02 Đặt phòng | TC_RES_01–04 | 40 | `ts02-booking-flow.spec.ts` chỉ mở form | Toàn bộ 4 ca |
| TS03 Check-in, check-out | TC_CIO_01–04 | 17 | `ts02-booking-flow.spec.ts` chỉ mở màn lễ tân | Toàn bộ 4 ca |
| TS04 Hóa đơn, thanh toán | TC_BILL_01–04 | 35 | `ts04-billing-bva.spec.ts` (2 ca, xem L6) | Toàn bộ 4 ca theo oracle A–E |
| TS05 Phòng, dọn phòng | TC_ROOM_01, TC_HK_01–03 | 24 | `ts02-booking-flow.spec.ts` có TC_HK_02, đọc kết quả từ `localStorage` của mock | TC_ROOM_01, TC_HK_01, TC_HK_03; chuyển TC_HK_02 sang API thật |
| TS06 Dịch vụ | TC_SVC_01–02 | 9 | `ts02-booking-flow.spec.ts` chỉ mở màn dịch vụ | Toàn bộ 2 ca |
| TS07 Báo cáo | TC_REP_01–02 | 9 | Chưa có | Toàn bộ 2 ca |

Đề xuất cho G10: mỗi suite một file `tsNN-*.spec.ts`. Bản nghiệm thu chạy với `VITE_USE_MOCK=false` trên Compose, DB dựng lại từ đầu và bật trace.

## Oracle hóa đơn A–E (G02)

| Ví dụ | total | depositPaid | amountDue | Nhánh BR-84 |
| --- | --- | --- | --- | --- |
| A | 4.147.000 | 900.000 | 3.247.000 | Thu |
| B | 231.000 | 231.000 | 0 | Không gọi gateway |
| C | 0 | 300.000 | −300.000 | Hoàn |
| D | 1.425.929 | 370.371 | 1.055.558 | Thu |
| E | 462.000 | 120.000 | 342.000 | Thu |

Ví dụ B, D, E dùng giá đêm không có trong seed V2, nên phải nạp `money_reference_data.sql`. Chỉ nạp vào DB test API. Giao diện ở nhánh FE-01 báo lỗi khi gặp loại phòng ngoài STANDARD, DELUXE, SUITE. E2E trên giao diện dùng ví dụ A.

## Điểm lệch giữa tài liệu, test và BR

RTM theo BR ở mọi điểm dưới đây.

| Mã | Chỗ lệch | BR và cách xử lý |
| --- | --- | --- |
| L1 | Test Plan §6.2 ghi 11 phòng (101–104, 201–204, 301–303) | Phụ lục BR và seed V2 có 6 phòng: 101–103, 201–202, 301. Ca suất cuối cần SUITE chỉ có một phòng. Đề nghị Lead sửa Test Plan |
| L2 | Test Plan §5, ROOM_01 cho Admin đổi giá | BR-101: Admin đổi giá nhận 403. Đề nghị Lead sửa Test Plan |
| L3 | Test Plan TC_HK_03 ghi "cảnh báo/ngăn chặn" | BR-81: check-in vào phòng CLEANING bị từ chối. RTM dùng 409 |
| L4 | Sơ đồ trạng thái trong Test Plan dùng `Dirty` và thiếu OUT_OF_SERVICE | Trạng thái chuẩn là 5 trạng thái của BR-65 |
| L5 | Test Plan TC_AUTH_04 ghi `/api/admin/users` | OpenAPI dùng `/auth/users` |
| L6 | `ts04-billing-bva.spec.ts` dẫn BR-47 đến BR-49, là các BR không tồn tại. Ca "BVA 1" ghi kiểm giá trị âm và trên 100% nhưng chỉ nhập 10. Ca "3 nhánh số dư" chỉ kiểm có dòng chữ `Idempotency-Key` | Viết lại ở QA-03. Ô nhập chiết khấu tay trên hóa đơn cũng không có căn cứ: BR-40 đến BR-42 chỉ cho voucher và VIP. Cần báo FE-07 |
| L7 | Voucher seed không kiểm được biên `validFrom` và `validTo` như mong đợi: đêm 01/01 là đêm lễ nên bị BR-40 từ chối | Dùng voucher `QAWINDOW` trong fixture |
| L8 | `AGENTS.md` ghi TS01 → TS05 | Test Plan có TS01–07 |

## Chờ xác nhận

| Câu hỏi | Ca bị ảnh hưởng | Đề xuất |
| --- | --- | --- |
| Gateway lỗi trả mã HTTP nào? | TS02-BR25-03, TS02-BR26-01, TS04-BR84-02 | 502, theo `ErrorCode.PAYMENT_GATEWAY_FAILED` của `hms-domain` |
| Trùng username trả 409 hay 422? Code hiện trả 422 | TS01-BR93-02 | Chọn một mã thống nhất cho mọi lỗi trùng |
| Trùng tên loại phòng | TS05-BR101-03 | 409, như trùng số phòng (TC_ROOM_01) và trùng ngày lễ (BR-89) |
| Trùng mã dịch vụ | TS06-BR110-02 | 409 |
| Đăng xuất lần hai với token đã thu hồi | TS01-BR73-01 | Chốt 200 hoặc 401 |
| Tạo đơn gửi ngày sinh trẻ hay số trẻ theo nhóm tuổi (BR-31)? OpenAPI chưa ghi | TS04-BR31-01 | Gửi ngày sinh như `CreateReservationCmd` của `hms-domain`; CSDL lưu số trẻ theo nhóm |

## QA-02 · Concurrency 100 vòng, Fault Injection BR-91, RBAC, Tiền & Bất biến DB

| File | Nội dung |
| --- | --- |
| `sql/qa02_db_invariants.sql` | Câu `SELECT` duy nhất kiểm 8 bất biến DB cuối I1–I8 (0 dòng = đạt), dùng chung cho JUnit và `psql` |
| `QA02_RESULTS.csv` | Kết quả thực thi toàn bộ 155 ca `dau_viec = QA-02` trong `RTM.csv` + 7 ca bổ sung (`QA02-C03/C09/C18/C20/C21/F08/F10`) |
| `QA02_DEFECTS.md` | Báo cáo lỗi (`QA02-Dnn`) phát hiện trong QA-02 kèm bước tái hiện, kỳ vọng BR và thực tế |
| `backend/src/test/java/com/team12/hms/qa/` | Bộ test tích hợp QA-02 (`Qa02IntegrationBase`, `Qa02DbInvariantsSelfTest`, `Qa02*ConcurrencyTest`, `Qa02FaultInjectionTest`, `Qa02RbacMatrixTest`, `Qa02MoneyOracleTest`, `Qa02BoundaryAndLifecycleTest`) |

### Lệnh chạy QA-02

```bash
# Chạy toàn bộ backend (vòng concurrency mặc định qa.rounds=10) + sinh báo cáo JaCoCo
mvn -q -pl backend -am clean verify

# Chạy riêng bộ concurrency 100 vòng (BRG-23) và fault injection BR-91
mvn -pl backend -am verify -Dqa.rounds=100 -Dtest='Qa02*ConcurrencyTest,Qa02FaultInjectionTest' -Dsurefire.failIfNoSpecifiedTests=false

# Kiểm tra tính nhất quán RTM, oracle tiền và QA02_RESULTS.csv
python e2e-tests/qa/qa01.py

# Đối chiếu dòng Đạt với report Surefire. Lần chạy 100 vòng ghi đè backend/target, nên chép report ra thư mục riêng sau mỗi lần chạy
python e2e-tests/qa/qa01.py --surefire <report backend> <report hms-domain> <report 100 vòng>
```

### `QA02_RESULTS.csv` chứng minh được gì

`QA02_RESULTS.csv` do người lập, nên cột `ket_qua` và `so_vong` tự nó không phải kết quả chạy.

- `qa01.py` không tham số chỉ kiểm CSV khớp RTM và hàm test có trong source. Test bị `@Disabled` vẫn qua bước này.
- `qa01.py --surefire` yêu cầu mọi test của dòng `Đạt` có trong report và không fail, error hay skip. Dòng ghi 100 vòng phải có dòng `completed rounds=N` với N ≥ 100 trong output của test. Test chỉ in dòng này sau khi vòng cuối qua hết assert (`QaRounds.logCompleted`), nên N là số vòng thực tế đã hoàn tất, không phải số vòng cấu hình.
- Backend CI chạy cả hai: job `qa-consistency` và job `qa02-evidence`. Job sau dùng report của chính lần CI đó.
- Script không kiểm được test có assert đủ expected của RTM hay không. Phần này vẫn phải rà bằng cột `bang_chung`.

### Kiểm bất biến DB cuối trên Docker Compose bằng `psql`

```bash
docker compose exec -T postgres psql -X -At -v ON_ERROR_STOP=1 -U hms_user -d hms_db -f - < e2e-tests/qa/sql/qa02_db_invariants.sql
```

Kết quả rỗng (0 dòng) nghĩa là toàn bộ bất biến I1–I8 đều đạt.

### Bảng đối chiếu 44 giá trị biên (`money_oracles.json`)

| # | BR | `fn` | `args` | `expected` | Test kiểm |
| :---: | :---: | :--- | :--- | :---: | :--- |
| 1 | BR-04 | `hourly` | `[800000, 1]` | `240000` | `BillingServiceTest#calcHourlyCharge_boundariesAndRounding` (hms-domain) |
| 2 | BR-04 | `hourly` | `[800000, 3]` | `240000` | `BillingServiceTest#calcHourlyCharge_boundariesAndRounding` (hms-domain) |
| 3 | BR-04 | `hourly` | `[800000, 4]` | `320000` | `BillingServiceTest#calcHourlyCharge_boundariesAndRounding` (hms-domain) |
| 4 | BR-04 | `hourly` | `[800000, 10]` | `800000` | `BillingServiceTest#calcHourlyCharge_boundariesAndRounding` (hms-domain) |
| 5 | BR-04 | `hourly` | `[1234565, 1]` | `370370` | `BillingServiceTest#calcHourlyCharge_boundariesAndRounding` (hms-domain) |
| 6 | BR-20 | `deposit` | `[1000005]` | `300002` | `Qa02BoundaryAndLifecycleTest#ts02_br09_br32_and_ts04_br20_br40_boundaries` (API) & `BillingServiceTest#calcDepositRequired_roundingAndHourly` (hms-domain) |
| 7 | BR-20 | `deposit` | `[1]` | `0` | `Qa02BoundaryAndLifecycleTest#ts02_br09_br32_and_ts04_br20_br40_boundaries` (API) & `BillingServiceTest#calcDepositRequired_roundingAndHourly` (hms-domain) |
| 8 | BR-21 | `refund` | `[370371, "24:00:00"]` | `370371` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 9 | BR-21 | `refund` | `[370371, "23:59:59"]` | `185186` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 10 | BR-21 | `refund` | `[370371, "12:00:00"]` | `185186` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 11 | BR-21 | `refund` | `[370371, "11:59:59"]` | `0` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 12 | BR-10 | `early` | `[600000, "05:59:59"]` | `600000` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 13 | BR-10 | `early` | `[600000, "06:00:00"]` | `300000` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 14 | BR-10 | `early` | `[600000, "11:59:59"]` | `300000` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 15 | BR-10 | `early` | `[600000, "12:00:00"]` | `180000` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 16 | BR-10 | `early` | `[600000, "13:59:59"]` | `180000` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 17 | BR-10 | `early` | `[600000, "14:00:00"]` | `0` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 18 | BR-11 | `late` | `[600000, "12:00:00"]` | `0` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 19 | BR-11 | `late` | `[600000, "12:00:01"]` | `180000` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 20 | BR-11 | `late` | `[600000, "15:00:00"]` | `180000` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 21 | BR-11 | `late` | `[600000, "15:00:01"]` | `300000` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 22 | BR-11 | `late` | `[600000, "18:00:00"]` | `300000` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 23 | BR-11 | `late` | `[600000, "18:00:01"]` | `600000` | `Qa02MoneyOracleTest#apiObservableMoneyBoundariesMatchOracles` (API) |
| 24 | BR-30 | `extra_adult` | `[2, 2]` | `0` | `BillingServiceTest#extraPersonAndHolidaySurcharges` (hms-domain) |
| 25 | BR-30 | `extra_adult` | `[3, 2]` | `400000` | `BillingServiceTest#extraPersonAndHolidaySurcharges` (hms-domain) |
| 26 | BR-30 | `extra_adult` | `[4, 2]` | `800000` | `BillingServiceTest#extraPersonAndHolidaySurcharges` (hms-domain) |
| 27 | BR-31 | `extra_child` | `[1, 2]` | `200000` | `BillingServiceTest#extraPersonAndHolidaySurcharges` (hms-domain) |
| 28 | BR-33 | `holiday_stay` | `["2027-04-28", 2, 600000]` | `0` | `HolidayCalendarTest#newYearStay_countsOneHolidayNight` / `aprilStay_checkOutOnHolidayNotCounted` / `allNightsAreHolidays` (hms-domain) |
| 29 | BR-33 | `holiday_stay` | `["2027-04-29", 2, 600000]` | `120000` | `HolidayCalendarTest#newYearStay_countsOneHolidayNight` / `aprilStay_checkOutOnHolidayNotCounted` / `allNightsAreHolidays` (hms-domain) |
| 30 | BR-33 | `holiday_stay` | `["2027-04-30", 2, 600000]` | `240000` | `HolidayCalendarTest#newYearStay_countsOneHolidayNight` / `aprilStay_checkOutOnHolidayNotCounted` / `allNightsAreHolidays` (hms-domain) |
| 31 | BR-33 | `holiday_stay` | `["2026-12-31", 2, 600000]` | `120000` | `HolidayCalendarTest#newYearStay_countsOneHolidayNight` / `aprilStay_checkOutOnHolidayNotCounted` / `allNightsAreHolidays` (hms-domain) |
| 32 | BR-40 | `discount` | `[1200000, 2, false, ["PERCENT", "10", 200000]]` | `120000` | `DiscountSelectorTest#percentVoucherCapAndRounding` / `vipDiscountBoundariesAndRounding` / `compareVoucherAndVip` / `capAtRoomCharge` (hms-domain) |
| 33 | BR-40 | `discount` | `[3000000, 3, false, ["PERCENT", "10", 200000]]` | `200000` | `DiscountSelectorTest#percentVoucherCapAndRounding` / `vipDiscountBoundariesAndRounding` / `compareVoucherAndVip` / `capAtRoomCharge` (hms-domain) |
| 34 | BR-41 | `discount` | `[1800000, 3, true, null]` | `0` | `DiscountSelectorTest#percentVoucherCapAndRounding` / `vipDiscountBoundariesAndRounding` / `compareVoucherAndVip` / `capAtRoomCharge` (hms-domain) |
| 35 | BR-41 | `discount` | `[2400000, 4, true, null]` | `240000` | `DiscountSelectorTest#percentVoucherCapAndRounding` / `vipDiscountBoundariesAndRounding` / `compareVoucherAndVip` / `capAtRoomCharge` (hms-domain) |
| 36 | BR-42 | `discount` | `[2400000, 4, true, ["PERCENT", "10", 200000]]` | `240000` | `DiscountSelectorTest#percentVoucherCapAndRounding` / `vipDiscountBoundariesAndRounding` / `compareVoucherAndVip` / `capAtRoomCharge` (hms-domain) |
| 37 | BR-42 | `discount` | `[2400000, 4, true, ["FIXED", "300000", null]]` | `300000` | `DiscountSelectorTest#percentVoucherCapAndRounding` / `vipDiscountBoundariesAndRounding` / `compareVoucherAndVip` / `capAtRoomCharge` (hms-domain) |
| 38 | BR-42 | `discount` | `[3000000, 5, true, ["FIXED", "300000", null]]` | `300000` | `DiscountSelectorTest#percentVoucherCapAndRounding` / `vipDiscountBoundariesAndRounding` / `compareVoucherAndVip` / `capAtRoomCharge` (hms-domain) |
| 39 | BR-43 | `discount` | `[600000, 1, false, ["FIXED", "1000000", null]]` | `600000` | `DiscountSelectorTest#percentVoucherCapAndRounding` / `vipDiscountBoundariesAndRounding` / `compareVoucherAndVip` / `capAtRoomCharge` (hms-domain) |
| 40 | BR-51 | `percent` | `[1234570, "5"]` | `61729` | `BillingServiceTest#calculateInvoice_exampleD` / `calculateInvoice_br52VatHalfUpRounding` (hms-domain) |
| 41 | BR-52 | `percent` | `[1296295, "10"]` | `129630` | `BillingServiceTest#calculateInvoice_exampleD` / `calculateInvoice_br52VatHalfUpRounding` (hms-domain) |
| 42 | BR-121 | `cancel_rate` | `[1, 3]` | `33.3` | `ReportCalculatorTest#calcCancellationRatePercent_boundaries` (hms-domain) |
| 43 | BR-121 | `cancel_rate` | `[2, 3]` | `66.7` | `ReportCalculatorTest#calcCancellationRatePercent_boundaries` (hms-domain) |
| 44 | BR-121 | `cancel_rate` | `[0, 0]` | `0` | `ReportCalculatorTest#calcCancellationRatePercent_boundaries` (hms-domain) |
