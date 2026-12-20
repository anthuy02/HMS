package com.team12.hms.infrastructure.domainport;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.ChargeLineType;
import com.hms.domain.model.Invoice;
import com.hms.domain.model.InvoiceDraft;
import com.hms.domain.model.InvoiceStatus;
import com.hms.domain.model.ServiceChargeLine;
import com.hms.domain.port.InvoiceRepository;
import com.hms.domain.port.ServiceChargeRepository;
import com.team12.hms.infrastructure.persistence.AbstractPersistenceIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Kiểm thử tích hợp cho adapter cổng domain {@link InvoiceRepository} và {@link ServiceChargeRepository} (BE-08).
 */
class InvoiceAndServiceChargeAdapterIntegrationTest extends AbstractPersistenceIntegrationTest {

    @Autowired InvoiceRepository invoiceRepository;
    @Autowired ServiceChargeRepository serviceChargeRepository;
    @Autowired JdbcTemplate jdbc;

    private final List<UUID> createdInvoiceIds = new ArrayList<>();
    private final List<UUID> createdReservationIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        if (!createdInvoiceIds.isEmpty()) {
            jdbc.execute("ALTER TABLE invoices DISABLE TRIGGER trg_invoice_immutable");
            try {
                for (UUID id : createdInvoiceIds) {
                    jdbc.update("DELETE FROM invoices WHERE invoice_id = ?", id);
                }
            } finally {
                jdbc.execute("ALTER TABLE invoices ENABLE TRIGGER trg_invoice_immutable");
            }
            createdInvoiceIds.clear();
        }
        for (UUID resId : createdReservationIds) {
            jdbc.update("DELETE FROM service_charge_lines WHERE reservation_id = ?", resId);
            jdbc.update("DELETE FROM reservation_holiday_nights WHERE reservation_id = ?", resId);
            jdbc.update("DELETE FROM reservations WHERE reservation_id = ?", resId);
        }
        createdReservationIds.clear();
    }

    @Test
    void ts04_br54_03_saveInsertOnlyRejectsDuplicateAndFindByReservationIdMapsAll15MoneyFields() {
        UUID reservationId = insertReservation();
        UUID issuerId = jdbc.queryForObject("SELECT user_id FROM users WHERE username = 'letan01'", UUID.class);
        Instant issuedAt = Instant.parse("2026-06-13T07:00:00Z");

        InvoiceDraft draft = new InvoiceDraft(
                reservationId,
                BigDecimal.valueOf(3000000),
                BigDecimal.valueOf(200000),
                BigDecimal.valueOf(180000),
                BigDecimal.valueOf(300000),
                BigDecimal.valueOf(200000),
                BigDecimal.valueOf(300000),
                BigDecimal.valueOf(200000),
                BigDecimal.valueOf(3980000),
                BigDecimal.valueOf(199000),
                BigDecimal.valueOf(200000),
                BigDecimal.valueOf(4379000),
                BigDecimal.valueOf(437900),
                BigDecimal.valueOf(4816900),
                BigDecimal.valueOf(900000),
                BigDecimal.valueOf(3916900)
        );
        UUID invoiceId = UUID.randomUUID();
        Invoice first = Invoice.issueFrom(invoiceId, draft, issuerId, issuedAt);
        createdInvoiceIds.add(invoiceId);

        Invoice saved = invoiceRepository.save(first);
        assertThat(saved.getId()).isEqualTo(invoiceId);
        assertThat(saved.getStatus()).isEqualTo(InvoiceStatus.ISSUED);

        // Chèn hóa đơn thứ hai cho cùng đơn đặt phòng -> ConflictException(DUPLICATE_ENTITY), chỉ còn 1 dòng
        Invoice secondSameReservation = Invoice.issueFrom(UUID.randomUUID(), draft, issuerId, issuedAt.plusSeconds(60));
        assertThatThrownBy(() -> invoiceRepository.save(secondSameReservation))
                .isInstanceOf(ConflictException.class)
                .satisfies(ex -> assertThat(((ConflictException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.DUPLICATE_ENTITY));

        // Chèn trùng invoice_id cho đơn khác -> ConflictException(DUPLICATE_ENTITY)
        UUID otherReservationId = insertReservation();
        InvoiceDraft otherDraft = new InvoiceDraft(
                otherReservationId,
                BigDecimal.valueOf(600000),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.valueOf(600000),
                BigDecimal.valueOf(30000),
                BigDecimal.ZERO,
                BigDecimal.valueOf(630000),
                BigDecimal.valueOf(63000),
                BigDecimal.valueOf(693000),
                BigDecimal.valueOf(180000),
                BigDecimal.valueOf(513000)
        );
        Invoice duplicateIdInvoice = Invoice.issueFrom(invoiceId, otherDraft, issuerId, issuedAt);
        assertThatThrownBy(() -> invoiceRepository.save(duplicateIdInvoice))
                .isInstanceOf(ConflictException.class)
                .satisfies(ex -> assertThat(((ConflictException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.DUPLICATE_ENTITY));

        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM invoices WHERE reservation_id = ?", Integer.class, reservationId);
        assertThat(count).isEqualTo(1);

        // findByReservationId trả đủ 15 trường tiền khớp dòng đã chèn
        Optional<Invoice> loadedOpt = invoiceRepository.findByReservationId(reservationId);
        assertThat(loadedOpt).isPresent();
        Invoice loaded = loadedOpt.get();
        assertThat(loaded.getId()).isEqualTo(invoiceId);
        assertThat(loaded.getReservationId()).isEqualTo(reservationId);
        assertThat(loaded.getIssuedByUserId()).isEqualTo(issuerId);
        assertThat(loaded.getStatus()).isEqualTo(InvoiceStatus.ISSUED);
        assertThat(loaded.getIssuedAt()).isEqualTo(issuedAt);
        assertThat(loaded.getRoomCharge()).isEqualByComparingTo("3000000");
        assertThat(loaded.getHolidaySurcharge()).isEqualByComparingTo("200000");
        assertThat(loaded.getEarlyCheckInSurcharge()).isEqualByComparingTo("180000");
        assertThat(loaded.getLateCheckOutSurcharge()).isEqualByComparingTo("300000");
        assertThat(loaded.getExtraAdultSurcharge()).isEqualByComparingTo("200000");
        assertThat(loaded.getExtraChildSurcharge()).isEqualByComparingTo("300000");
        assertThat(loaded.getDiscount()).isEqualByComparingTo("200000");
        assertThat(loaded.getServiceFeeBase()).isEqualByComparingTo("3980000");
        assertThat(loaded.getServiceFee()).isEqualByComparingTo("199000");
        assertThat(loaded.getExtraServicesTotal()).isEqualByComparingTo("200000");
        assertThat(loaded.getTaxableAmount()).isEqualByComparingTo("4379000");
        assertThat(loaded.getVatAmount()).isEqualByComparingTo("437900");
        assertThat(loaded.getTotalAmount()).isEqualByComparingTo("4816900");
        assertThat(loaded.getDepositPaid()).isEqualByComparingTo("900000");
        assertThat(loaded.getAmountDue()).isEqualByComparingTo("3916900");

        assertThat(invoiceRepository.findByReservationId(UUID.randomUUID())).isEmpty();
    }

    @Test
    void serviceChargeAdapterReadsSnapshotPricesAndAllChargeTypes() {
        UUID reservationId = insertReservation();
        UUID clerkId = jdbc.queryForObject("SELECT user_id FROM users WHERE username = 'letan01'", UUID.class);

        UUID mbId = UUID.randomUUID();
        UUID ldId = UUID.randomUUID();
        UUID dmId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO service_charge_lines
                (charge_line_id, reservation_id, created_by_user_id, service_type, item_code, quantity, unit_price_snapshot, damage_note)
                VALUES (?, ?, ?, 'MINIBAR', 'MB05', 2, 50000, NULL),
                       (?, ?, ?, 'LAUNDRY', 'LD01', 4, 25000, NULL),
                       (?, ?, ?, 'DAMAGE', NULL, 1, 150000, 'Vỡ ly thủy tinh')
                """,
                mbId, reservationId, clerkId,
                ldId, reservationId, clerkId,
                dmId, reservationId, clerkId);

        List<ServiceChargeLine> lines = serviceChargeRepository.findByReservationId(reservationId);
        assertThat(lines).hasSize(3);
        assertThat(lines).anySatisfy(l -> {
            assertThat(l.getId()).isEqualTo(mbId);
            assertThat(l.getServiceType()).isEqualTo(ChargeLineType.MINIBAR);
            assertThat(l.getItemCode()).isEqualTo("MB05");
            assertThat(l.getQuantity()).isEqualTo(2);
            assertThat(l.getUnitPriceSnapshot()).isEqualByComparingTo("50000");
            assertThat(l.getLineTotal()).isEqualByComparingTo("100000");
        });
        assertThat(lines).anySatisfy(l -> {
            assertThat(l.getId()).isEqualTo(ldId);
            assertThat(l.getServiceType()).isEqualTo(ChargeLineType.LAUNDRY);
            assertThat(l.getItemCode()).isEqualTo("LD01");
            assertThat(l.getQuantity()).isEqualTo(4);
            assertThat(l.getUnitPriceSnapshot()).isEqualByComparingTo("25000");
        });
        assertThat(lines).anySatisfy(l -> {
            assertThat(l.getId()).isEqualTo(dmId);
            assertThat(l.getServiceType()).isEqualTo(ChargeLineType.DAMAGE);
            assertThat(l.getItemCode()).isNull();
            assertThat(l.getQuantity()).isEqualTo(1);
            assertThat(l.getUnitPriceSnapshot()).isEqualByComparingTo("150000");
            assertThat(l.getDamageNote()).isEqualTo("Vỡ ly thủy tinh");
        });
    }

    private UUID insertReservation() {
        UUID resId = UUID.randomUUID();
        UUID standardTypeId = jdbc.queryForObject(
                "SELECT room_type_id FROM room_types WHERE room_type_name = 'STANDARD'", UUID.class);
        UUID clerkId = jdbc.queryForObject(
                "SELECT user_id FROM users WHERE username = 'letan01'", UUID.class);
        jdbc.update("""
                INSERT INTO reservations (
                    reservation_id, room_type_id, created_by_user_id, booking_type, status,
                    guest_name, guest_phone, guest_email, vip_guest,
                    adult_count, child_6to11_count, child_under6_count,
                    check_in_date, check_out_date,
                    deposit_required, deposit_paid,
                    snap_nightly_rate, snap_deposit_rate_percent, snap_service_fee_rate_percent, snap_vat_rate_percent
                ) VALUES (
                    ?, ?, ?, 'NIGHTLY', 'CONFIRMED',
                    'Nguyễn Văn Test', '0901234567', 'test@hms.vn', false,
                    2, 0, 0,
                    ?, ?,
                    180000, 180000,
                    600000, 30.00, 5.00, 10.00
                )
                """,
                resId, standardTypeId, clerkId,
                Date.valueOf(LocalDate.of(2026, 6, 10)),
                Date.valueOf(LocalDate.of(2026, 6, 11)));
        createdReservationIds.add(resId);
        return resId;
    }
}
