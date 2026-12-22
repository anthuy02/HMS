package com.team12.hms.qa;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tự kiểm file {@code qa02_db_invariants.sql}: chứng minh mỗi bất biến I1–I8 hoặc bắt được trạng thái sai
 * qua câu SELECT, hoặc đã được chính ràng buộc DB chặn trước. Mọi thay đổi đều rollback.
 */
class Qa02DbInvariantsSelfTest extends Qa02IntegrationBase {

    @Autowired
    PlatformTransactionManager txManager;

    private void runInRollbackTx(Runnable action) {
        TransactionTemplate tt = new TransactionTemplate(txManager);
        tt.executeWithoutResult(status -> {
            status.setRollbackOnly();
            action.run();
        });
    }

    @Test
    @DisplayName("SelfTest I1: vượt nguồn cung loại phòng (BR-61, BR-64)")
    void i1DetectsOverbookedRoomType() {
        runInRollbackTx(() -> {
            UUID clerk = userId("letan01");
            UUID rt = createRoomTypeSql("SELFI1", 600000, 2);
            createRoomSql(rt, "AVAILABLE"); // nguồn cung = 1

            for (int i = 0; i < 2; i++) {
                UUID resId = UUID.randomUUID();
                jdbc.update("""
                        INSERT INTO reservations (
                            reservation_id, booking_type, room_type_id, created_by_user_id, status,
                            guest_name, guest_phone, adult_count, check_in_date, check_out_date,
                            deposit_required, deposit_paid, snap_nightly_rate,
                            snap_deposit_rate_percent, snap_service_fee_rate_percent, snap_vat_rate_percent
                        ) VALUES (?, 'NIGHTLY', ?, ?, 'CONFIRMED', 'Self I1', '0901234567', 1,
                                  DATE '2027-05-01', DATE '2027-05-02', 0, 0, 600000, 30, 5, 10)
                        """, resId, rt, clerk);
            }

            List<DbInvariants.Violation> violations = DbInvariants.findViolations(jdbc);
            assertThat(violations).anyMatch(v -> "I1".equals(v.invariantId()) && rt.toString().equals(v.entityId()));
        });
    }

    @Test
    @DisplayName("SelfTest I2: 2 đơn CHECKED_IN bị ràng buộc DB chặn; phòng không OCCUPIED bị I2 bắt (BR-82)")
    void i2DetectsRoomMismatchAndDbBlocksDoubleCheckedIn() {
        runInRollbackTx(() -> {
            UUID clerk = userId("letan01");
            UUID rt = createRoomTypeSql("SELFI2", 600000, 2);
            UUID room = createRoomSql(rt, "AVAILABLE"); // cố tình để AVAILABLE thay vì OCCUPIED
            UUID res1 = createCheckedInReservationSql(
                    rt, room, clerk, LocalDate.of(2027, 5, 10), LocalDate.of(2027, 5, 11),
                    Instant.parse("2027-05-10T07:00:00Z"), 600000, 180000, 180000
            );

            List<DbInvariants.Violation> violations = DbInvariants.findViolations(jdbc);
            assertThat(violations).anyMatch(v -> "I2".equals(v.invariantId()) && res1.toString().equals(v.entityId()));

            // Phần 2: chèn đơn CHECKED_IN thứ 2 vào cùng phòng -> ràng buộc DB chặn trước (ux_res_one_checked_in_per_room / ex_res_room_no_overlap)
            assertThatThrownBy(() -> createCheckedInReservationSql(
                    rt, room, clerk, LocalDate.of(2027, 5, 12), LocalDate.of(2027, 5, 13),
                    Instant.parse("2027-05-12T07:00:00Z"), 600000, 180000, 180000
            )).isInstanceOf(DataIntegrityViolationException.class)
              .hasMessageContaining("ux_res_one_checked_in_per_room");
        });
    }

    @Test
    @DisplayName("SelfTest I3: ràng buộc DB chặn trước hóa đơn trùng và giao dịch checkout trùng (BR-86)")
    void i3BlockedByDbConstraints() {
        runInRollbackTx(() -> {
            UUID clerk = userId("letan01");
            UUID rt = createRoomTypeSql("SELFI3", 600000, 2);
            UUID room = createRoomSql(rt, "OCCUPIED");
            UUID res = createCheckedInReservationSql(
                    rt, room, clerk, LocalDate.of(2027, 6, 1), LocalDate.of(2027, 6, 2),
                    Instant.parse("2027-06-01T07:00:00Z"), 600000, 180000, 180000
            );

            String insertInv = """
                    INSERT INTO invoices (
                        reservation_id, issued_by_user_id, status, room_charge, service_fee_base,
                        service_fee, taxable_amount, vat_amount, total_amount, deposit_paid, amount_due
                    ) VALUES (?, ?, 'ISSUED', 600000, 600000, 30000, 630000, 63000, 693000, 180000, 513000)
                    """;
            jdbc.update(insertInv, res, clerk);
            assertThatThrownBy(() -> jdbc.update(insertInv, res, clerk))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("uq_inv_reservation");
        });

        runInRollbackTx(() -> {
            UUID clerk = userId("letan01");
            UUID rt = createRoomTypeSql("SELFI3B", 600000, 2);
            UUID room = createRoomSql(rt, "OCCUPIED");
            UUID res = createCheckedInReservationSql(
                    rt, room, clerk, LocalDate.of(2027, 6, 3), LocalDate.of(2027, 6, 4),
                    Instant.parse("2027-06-03T07:00:00Z"), 600000, 180000, 180000
            );

            String k1 = newKey();
            String k2 = newKey();
            String insertTx = """
                    INSERT INTO payment_transactions (
                        transaction_id, reservation_id, created_by_user_id, type, amount, status, idempotency_key
                    ) VALUES (?, ?, ?, 'CHECKOUT_CHARGE', 513000, 'SUCCEEDED', ?)
                    """;
            jdbc.update(insertTx, "TX-" + k1, res, clerk, k1);
            assertThatThrownBy(() -> jdbc.update(insertTx, "TX-" + k2, res, clerk, k2))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("ux_txn_one_checkout_charge");
        });
    }

    @Test
    @DisplayName("SelfTest I4: ràng buộc DB chặn trước 2 nhiệm vụ mở trên cùng phòng (BR-111, BR-114)")
    void i4BlockedByDbConstraint() {
        runInRollbackTx(() -> {
            UUID clerk = userId("letan01");
            UUID rt = createRoomTypeSql("SELFI4", 600000, 2);
            UUID room = createRoomSql(rt, "CLEANING");
            UUID res1 = UUID.randomUUID();
            UUID res2 = UUID.randomUUID();
            for (UUID r : List.of(res1, res2)) {
                jdbc.update("""
                        INSERT INTO reservations (
                            reservation_id, booking_type, room_type_id, assigned_room_id, created_by_user_id,
                            status, guest_name, guest_phone, adult_count, check_in_date, check_out_date,
                            actual_check_in_time, actual_check_out_time, deposit_required, deposit_paid,
                            snap_nightly_rate, snap_deposit_rate_percent, snap_service_fee_rate_percent, snap_vat_rate_percent
                        ) VALUES (?, 'NIGHTLY', ?, ?, ?, 'CHECKED_OUT', 'Self I4', '0901234567', 1,
                                  DATE '2027-06-05', DATE '2027-06-06',
                                  TIMESTAMPTZ '2027-06-05 14:00:00+07', TIMESTAMPTZ '2027-06-06 12:00:00+07',
                                  0, 0, 600000, 30, 5, 10)
                        """, r, rt, room, clerk);
            }
            jdbc.update("INSERT INTO cleaning_tasks (room_id, reservation_id, status) VALUES (?, ?, 'PENDING')", room, res1);
            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO cleaning_tasks (room_id, reservation_id, status) VALUES (?, ?, 'PENDING')", room, res2
            )).isInstanceOf(DataIntegrityViolationException.class)
              .hasMessageContaining("ux_task_one_open_per_room");
        });
    }

    @Test
    @DisplayName("SelfTest I5: deposit_paid lệch tổng giao dịch cọc (BR-26)")
    void i5DetectsDepositPaidMismatch() {
        runInRollbackTx(() -> {
            UUID clerk = userId("letan01");
            UUID rt = createRoomTypeSql("SELFI5", 600000, 2);
            UUID room = createRoomSql(rt, "OCCUPIED");
            UUID res = createCheckedInReservationSql(
                    rt, room, clerk, LocalDate.of(2027, 6, 10), LocalDate.of(2027, 6, 11),
                    Instant.parse("2027-06-10T07:00:00Z"), 600000, 180000, 180000
            );
            jdbc.update("UPDATE reservations SET deposit_paid = 150000 WHERE reservation_id = ?", res);

            List<DbInvariants.Violation> violations = DbInvariants.findViolations(jdbc);
            assertThat(violations).anyMatch(v -> "I5".equals(v.invariantId()) && res.toString().equals(v.entityId()));
        });
    }

    @Test
    @DisplayName("SelfTest I6: đơn CHECKED_OUT thiếu hóa đơn/nhiệm vụ hoặc đơn chưa CHECKED_OUT có hóa đơn (BR-54, BR-83)")
    void i6DetectsMissingInvoiceOrTaskOnCheckedOut() {
        runInRollbackTx(() -> {
            UUID clerk = userId("letan01");
            UUID rt = createRoomTypeSql("SELFI6", 600000, 2);
            UUID room = createRoomSql(rt, "CLEANING");
            UUID res = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO reservations (
                        reservation_id, booking_type, room_type_id, assigned_room_id, created_by_user_id,
                        status, guest_name, guest_phone, adult_count, check_in_date, check_out_date,
                        actual_check_in_time, actual_check_out_time, deposit_required, deposit_paid,
                        snap_nightly_rate, snap_deposit_rate_percent, snap_service_fee_rate_percent, snap_vat_rate_percent
                    ) VALUES (?, 'NIGHTLY', ?, ?, ?, 'CHECKED_OUT', 'Self I6', '0901234567', 1,
                              DATE '2027-06-12', DATE '2027-06-13',
                              TIMESTAMPTZ '2027-06-12 14:00:00+07', TIMESTAMPTZ '2027-06-13 12:00:00+07',
                              0, 0, 600000, 30, 5, 10)
                    """, res, rt, room, clerk);

            List<DbInvariants.Violation> violations = DbInvariants.findViolations(jdbc);
            assertThat(violations).anyMatch(v -> "I6".equals(v.invariantId()) && res.toString().equals(v.entityId()));
        });
    }

    @Test
    @DisplayName("SelfTest I7: tiền thu/hoàn check-out không khớp total_amount hóa đơn (BR-50, BR-84)")
    void i7DetectsCheckoutPaymentTotalMismatch() {
        runInRollbackTx(() -> {
            UUID clerk = userId("letan01");
            UUID rt = createRoomTypeSql("SELFI7", 600000, 2);
            UUID room = createRoomSql(rt, "CLEANING");
            UUID res = createCheckedInReservationSql(
                    rt, room, clerk, LocalDate.of(2027, 6, 15), LocalDate.of(2027, 6, 16),
                    Instant.parse("2027-06-15T07:00:00Z"), 600000, 180000, 180000
            );
            jdbc.update("""
                    UPDATE reservations
                       SET status = 'CHECKED_OUT', actual_check_out_time = TIMESTAMPTZ '2027-06-16 12:00:00+07'
                     WHERE reservation_id = ?
                    """, res);
            UUID invId = jdbc.queryForObject("""
                    INSERT INTO invoices (
                        reservation_id, issued_by_user_id, status, room_charge, service_fee_base,
                        service_fee, taxable_amount, vat_amount, total_amount, deposit_paid, amount_due
                    ) VALUES (?, ?, 'ISSUED', 600000, 600000, 30000, 630000, 63000, 693000, 180000, 513000)
                    RETURNING invoice_id
                    """, UUID.class, res, clerk);
            jdbc.update("INSERT INTO cleaning_tasks (room_id, reservation_id, status) VALUES (?, ?, 'PENDING')", room, res);
            // Ghi giao dịch thu lệch 1000 VNĐ (512000 thay vì 513000)
            String k = newKey();
            jdbc.update("""
                    INSERT INTO payment_transactions (
                        transaction_id, reservation_id, invoice_id, created_by_user_id,
                        type, amount, status, idempotency_key
                    ) VALUES (?, ?, ?, ?, 'CHECKOUT_CHARGE', 512000, 'SUCCEEDED', ?)
                    """, "TX-" + k, res, invId, clerk, k);

            List<DbInvariants.Violation> violations = DbInvariants.findViolations(jdbc);
            assertThat(violations).anyMatch(v -> "I7".equals(v.invariantId()) && res.toString().equals(v.entityId()));
        });
    }

    @Test
    @DisplayName("SelfTest I8: giao dịch CHECKOUT_CHARGE SUCCEEDED mồ côi chưa có hóa đơn (BR-91)")
    void i8DetectsOrphanSucceededCheckoutTransaction() {
        runInRollbackTx(() -> {
            UUID clerk = userId("letan01");
            UUID rt = createRoomTypeSql("SELFI8", 600000, 2);
            UUID room = createRoomSql(rt, "OCCUPIED");
            UUID res = createCheckedInReservationSql(
                    rt, room, clerk, LocalDate.of(2027, 6, 18), LocalDate.of(2027, 6, 19),
                    Instant.parse("2027-06-18T07:00:00Z"), 600000, 180000, 180000
            );
            String k = newKey();
            String txId = "TX-" + k;
            jdbc.update("""
                    INSERT INTO payment_transactions (
                        transaction_id, reservation_id, created_by_user_id, type, amount, status, idempotency_key
                    ) VALUES (?, ?, ?, 'CHECKOUT_CHARGE', 513000, 'SUCCEEDED', ?)
                    """, txId, res, clerk, k);

            List<DbInvariants.Violation> violations = DbInvariants.findViolations(jdbc);
            assertThat(violations).anyMatch(v -> "I8".equals(v.invariantId()) && txId.equals(v.entityId()));
        });
    }
}
