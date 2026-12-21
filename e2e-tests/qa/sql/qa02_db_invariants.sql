-- =====================================================================
-- HMS QA-02: Kiem tra bat bien CSDL cuoi (I1 - I8)
-- Nguon duy nhat dung cho ca JUnit (DbInvariants) lan psql tren Compose.
-- Tra ve cac dong vi pham: (invariant_id, entity_id, detail).
-- 0 dong = DAT.
--
-- Cach tinh nguon cung theo BR-61 (va OPEN-33):
--   Nguon cung hoat dong cua mot loai phong = so phong thuoc loai do
--   chua bi xoa mem (NOT deleted) va khong o trang thai OUT_OF_SERVICE
--   (status <> 'OUT_OF_SERVICE').
-- Khoang chiem phong dung ham reservation_occupancy(...) trong V1__init_schema.sql
-- theo mui gio nghiep vu Asia/Ho_Chi_Minh (BR-06, BR-60).
-- =====================================================================

WITH
active_supply AS (
    SELECT rt.room_type_id,
           rt.room_type_name,
           COUNT(rm.room_id) FILTER (
               WHERE NOT rm.deleted AND rm.status <> 'OUT_OF_SERVICE'
           ) AS supply
    FROM room_types rt
    LEFT JOIN rooms rm ON rm.room_type_id = rt.room_type_id
    GROUP BY rt.room_type_id, rt.room_type_name
),
active_res AS (
    SELECT r.reservation_id,
           r.room_type_id,
           reservation_occupancy(
               r.booking_type,
               r.check_in_date,
               r.check_out_date,
               r.hourly_start_time,
               r.hourly_duration_hours
           ) AS occ
    FROM reservations r
    WHERE r.status IN ('CONFIRMED', 'CHECKED_IN')
),
-- I1: BR-61, BR-64 - Tai moi moc bat dau chiem phong cua don CONFIRMED/CHECKED_IN,
-- tong so don CONFIRMED + CHECKED_IN cung loai co khoang chiem chua moc do <= nguon cung.
i1_violations AS (
    SELECT 'I1'::text AS invariant_id,
           sp.room_type_id::text AS entity_id,
           format('room_type=%s start=%s demand=%s supply=%s',
                  s.room_type_name, sp.t_start, COUNT(ar.reservation_id), s.supply) AS detail
    FROM (
        SELECT DISTINCT room_type_id, lower(occ) AS t_start
        FROM active_res
    ) sp
    JOIN active_supply s ON s.room_type_id = sp.room_type_id
    JOIN active_res ar
      ON ar.room_type_id = sp.room_type_id
     AND ar.occ @> sp.t_start
    GROUP BY sp.room_type_id, s.room_type_name, sp.t_start, s.supply
    HAVING COUNT(ar.reservation_id) > s.supply
),
-- I2: BR-82 - Moi phong toi da 1 don CHECKED_IN; don CHECKED_IN phai co assigned_room_id va phong OCCUPIED.
i2_multi_checked_in AS (
    SELECT 'I2'::text AS invariant_id,
           r.assigned_room_id::text AS entity_id,
           format('room has %s CHECKED_IN reservations', COUNT(*)) AS detail
    FROM reservations r
    WHERE r.status = 'CHECKED_IN' AND r.assigned_room_id IS NOT NULL
    GROUP BY r.assigned_room_id
    HAVING COUNT(*) > 1
),
i2_room_mismatch AS (
    SELECT 'I2'::text AS invariant_id,
           r.reservation_id::text AS entity_id,
           format('CHECKED_IN reservation room=%s room_status=%s deleted=%s',
                  COALESCE(r.assigned_room_id::text, 'NULL'),
                  COALESCE(rm.status, 'MISSING'),
                  COALESCE(rm.deleted::text, 'NULL')) AS detail
    FROM reservations r
    LEFT JOIN rooms rm ON rm.room_id = r.assigned_room_id
    WHERE r.status = 'CHECKED_IN'
      AND (r.assigned_room_id IS NULL OR rm.room_id IS NULL OR rm.status <> 'OCCUPIED' OR rm.deleted)
),
-- I3: BR-86 - Moi don toi da 1 hoa don; toi da 1 CHECKOUT_CHARGE SUCCEEDED va 1 CHECKOUT_REFUND SUCCEEDED.
i3_multi_invoice AS (
    SELECT 'I3'::text AS invariant_id,
           i.reservation_id::text AS entity_id,
           format('reservation has %s invoices', COUNT(*)) AS detail
    FROM invoices i
    GROUP BY i.reservation_id
    HAVING COUNT(*) > 1
),
i3_multi_checkout_charge AS (
    SELECT 'I3'::text AS invariant_id,
           p.reservation_id::text AS entity_id,
           format('reservation has %s SUCCEEDED CHECKOUT_CHARGE txns', COUNT(*)) AS detail
    FROM payment_transactions p
    WHERE p.type = 'CHECKOUT_CHARGE' AND p.status = 'SUCCEEDED'
    GROUP BY p.reservation_id
    HAVING COUNT(*) > 1
),
i3_multi_checkout_refund AS (
    SELECT 'I3'::text AS invariant_id,
           p.reservation_id::text AS entity_id,
           format('reservation has %s SUCCEEDED CHECKOUT_REFUND txns', COUNT(*)) AS detail
    FROM payment_transactions p
    WHERE p.type = 'CHECKOUT_REFUND' AND p.status = 'SUCCEEDED'
    GROUP BY p.reservation_id
    HAVING COUNT(*) > 1
),
-- I4: BR-111, BR-114 - Moi phong toi da 1 nhiem vu PENDING hoac IN_PROGRESS.
i4_multi_open_task AS (
    SELECT 'I4'::text AS invariant_id,
           ct.room_id::text AS entity_id,
           format('room has %s open cleaning tasks', COUNT(*)) AS detail
    FROM cleaning_tasks ct
    WHERE ct.status IN ('PENDING', 'IN_PROGRESS')
    GROUP BY ct.room_id
    HAVING COUNT(*) > 1
),
-- I5: BR-26 - deposit_paid = SUM(DEPOSIT_CHARGE SUCCEEDED) - SUM(DEPOSIT_REFUND SUCCEEDED).
i5_deposit_mismatch AS (
    SELECT 'I5'::text AS invariant_id,
           r.reservation_id::text AS entity_id,
           format('deposit_paid=%s expected_net=%s (charged=%s refunded=%s)',
                  r.deposit_paid,
                  COALESCE(tx.net_deposit, 0),
                  COALESCE(tx.charged, 0),
                  COALESCE(tx.refunded, 0)) AS detail
    FROM reservations r
    LEFT JOIN (
        SELECT reservation_id,
               COALESCE(SUM(amount) FILTER (WHERE type = 'DEPOSIT_CHARGE' AND status = 'SUCCEEDED'), 0) AS charged,
               COALESCE(SUM(amount) FILTER (WHERE type = 'DEPOSIT_REFUND' AND status = 'SUCCEEDED'), 0) AS refunded,
               COALESCE(SUM(amount) FILTER (WHERE type = 'DEPOSIT_CHARGE' AND status = 'SUCCEEDED'), 0)
                 - COALESCE(SUM(amount) FILTER (WHERE type = 'DEPOSIT_REFUND' AND status = 'SUCCEEDED'), 0) AS net_deposit
        FROM payment_transactions
        WHERE reservation_id IS NOT NULL
        GROUP BY reservation_id
    ) tx ON tx.reservation_id = r.reservation_id
    WHERE r.deposit_paid <> COALESCE(tx.net_deposit, 0)
),
-- I6: BR-54, BR-83, BR-111 - Don CHECKED_OUT co dung 1 hoa don ISSUED va dung 1 nhiem vu don;
-- don khac CHECKED_OUT khong co hoa don ISSUED.
i6_checked_out_missing AS (
    SELECT 'I6'::text AS invariant_id,
           r.reservation_id::text AS entity_id,
           format('CHECKED_OUT reservation has issued_invoices=%s cleaning_tasks=%s',
                  COALESCE(inv.cnt, 0), COALESCE(ct.cnt, 0)) AS detail
    FROM reservations r
    LEFT JOIN (
        SELECT reservation_id, COUNT(*) AS cnt
        FROM invoices
        WHERE status = 'ISSUED'
        GROUP BY reservation_id
    ) inv ON inv.reservation_id = r.reservation_id
    LEFT JOIN (
        SELECT reservation_id, COUNT(*) AS cnt
        FROM cleaning_tasks
        GROUP BY reservation_id
    ) ct ON ct.reservation_id = r.reservation_id
    WHERE r.status = 'CHECKED_OUT'
      AND (COALESCE(inv.cnt, 0) <> 1 OR COALESCE(ct.cnt, 0) <> 1)
),
i6_non_checked_out_has_invoice AS (
    SELECT 'I6'::text AS invariant_id,
           r.reservation_id::text AS entity_id,
           format('reservation status=%s has %s ISSUED invoice(s)', r.status, COUNT(i.invoice_id)) AS detail
    FROM reservations r
    JOIN invoices i ON i.reservation_id = r.reservation_id AND i.status = 'ISSUED'
    WHERE r.status <> 'CHECKED_OUT'
    GROUP BY r.reservation_id, r.status
),
-- I7: BR-50, BR-84 - Don CHECKED_OUT: deposit_paid + SUM(CHECKOUT_CHARGE SUCCEEDED) - SUM(CHECKOUT_REFUND SUCCEEDED) = invoices.total_amount.
i7_checkout_balance AS (
    SELECT 'I7'::text AS invariant_id,
           r.reservation_id::text AS entity_id,
           format('deposit_paid(%s) + checkout_charge(%s) - checkout_refund(%s) = %s <> invoice.total_amount(%s)',
                  r.deposit_paid,
                  COALESCE(tx.co_charge, 0),
                  COALESCE(tx.co_refund, 0),
                  r.deposit_paid + COALESCE(tx.co_charge, 0) - COALESCE(tx.co_refund, 0),
                  i.total_amount) AS detail
    FROM reservations r
    JOIN invoices i ON i.reservation_id = r.reservation_id AND i.status = 'ISSUED'
    LEFT JOIN (
        SELECT reservation_id,
               COALESCE(SUM(amount) FILTER (WHERE type = 'CHECKOUT_CHARGE' AND status = 'SUCCEEDED'), 0) AS co_charge,
               COALESCE(SUM(amount) FILTER (WHERE type = 'CHECKOUT_REFUND' AND status = 'SUCCEEDED'), 0) AS co_refund
        FROM payment_transactions
        WHERE reservation_id IS NOT NULL
        GROUP BY reservation_id
    ) tx ON tx.reservation_id = r.reservation_id
    WHERE r.status = 'CHECKED_OUT'
      AND (r.deposit_paid + COALESCE(tx.co_charge, 0) - COALESCE(tx.co_refund, 0)) <> i.total_amount
),
-- I8: BR-91 - Giao dich CHECKOUT_* SUCCEEDED khong co hoa don tuong ung (tin hieu can doi soat).
i8_orphan_checkout_txn AS (
    SELECT 'I8'::text AS invariant_id,
           p.transaction_id::text AS entity_id,
           format('reservation_id=%s type=%s amount=%s invoice_id=%s has no ISSUED invoice',
                  COALESCE(p.reservation_id::text, 'NULL'),
                  p.type,
                  p.amount,
                  COALESCE(p.invoice_id::text, 'NULL')) AS detail
    FROM payment_transactions p
    LEFT JOIN invoices i ON i.reservation_id = p.reservation_id AND i.status = 'ISSUED'
    WHERE p.type IN ('CHECKOUT_CHARGE', 'CHECKOUT_REFUND')
      AND p.status = 'SUCCEEDED'
      AND (p.invoice_id IS NULL OR i.invoice_id IS NULL)
)
SELECT invariant_id, entity_id, detail FROM i1_violations
UNION ALL SELECT invariant_id, entity_id, detail FROM i2_multi_checked_in
UNION ALL SELECT invariant_id, entity_id, detail FROM i2_room_mismatch
UNION ALL SELECT invariant_id, entity_id, detail FROM i3_multi_invoice
UNION ALL SELECT invariant_id, entity_id, detail FROM i3_multi_checkout_charge
UNION ALL SELECT invariant_id, entity_id, detail FROM i3_multi_checkout_refund
UNION ALL SELECT invariant_id, entity_id, detail FROM i4_multi_open_task
UNION ALL SELECT invariant_id, entity_id, detail FROM i5_deposit_mismatch
UNION ALL SELECT invariant_id, entity_id, detail FROM i6_checked_out_missing
UNION ALL SELECT invariant_id, entity_id, detail FROM i6_non_checked_out_has_invoice
UNION ALL SELECT invariant_id, entity_id, detail FROM i7_checkout_balance
UNION ALL SELECT invariant_id, entity_id, detail FROM i8_orphan_checkout_txn
ORDER BY invariant_id, entity_id;
