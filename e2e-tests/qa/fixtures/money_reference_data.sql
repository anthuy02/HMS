-- QA-01: dữ liệu bổ sung để chạy ví dụ tính tiền B, C, D, E và biên ngày voucher (BR-40).
-- Nạp SAU migration V1, V2 trên DB test riêng. Chạy lại nhiều lần không tạo dòng trùng.
-- KHÔNG nạp vào DB chạy giao diện: room.service.ts (nhánh FE-01) chỉ nhận STANDARD, DELUXE, SUITE
-- và báo lỗi với loại phòng khác.
--
-- Ví dụ A: dùng seed V2 (DELUXE 1.000.000, SALE10, MB05, LD01).
-- Ví dụ C: DELUXE 1.000.000 + QAFIX1M.

INSERT INTO room_types (room_type_name, max_capacity, base_nightly_rate)
SELECT v.name, v.capacity, v.rate
FROM (VALUES ('QA_B', 2,  770000),
             ('QA_D', 2, 1234570),
             ('QA_E', 2,  800000)) AS v(name, capacity, rate)
WHERE NOT EXISTS (SELECT 1 FROM room_types t WHERE t.room_type_name = v.name);

INSERT INTO rooms (room_number, room_type_id)
SELECT v.num, t.room_type_id
FROM (VALUES ('QAB1', 'QA_B'), ('QAD1', 'QA_D'), ('QAE1', 'QA_E')) AS v(num, type_name)
JOIN room_types t ON t.room_type_name = v.type_name
WHERE NOT EXISTS (SELECT 1 FROM rooms r WHERE r.room_number = v.num AND NOT r.deleted);

INSERT INTO vouchers (code, type, value, max_discount, min_nights, valid_from, valid_to) VALUES
    ('QAFIX570K', 'FIXED',    570000.00, NULL, 1, DATE '2026-01-01', DATE '2027-12-31'),
    ('QAFIX1M',   'FIXED',   1000000.00, NULL, 1, DATE '2026-01-01', DATE '2027-12-31'),
    ('QAWINDOW',  'PERCENT',      10.00, NULL, 1, DATE '2027-03-10', DATE '2027-03-20')
ON CONFLICT (code) DO NOTHING;
