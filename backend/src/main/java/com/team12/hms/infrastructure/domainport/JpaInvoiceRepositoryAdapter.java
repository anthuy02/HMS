package com.team12.hms.infrastructure.domainport;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.Invoice;
import com.hms.domain.model.InvoiceDraft;
import com.hms.domain.port.InvoiceRepository;
import com.team12.hms.infrastructure.persistence.entity.InvoiceEntity;
import com.team12.hms.infrastructure.persistence.entity.ReservationEntity;
import jakarta.persistence.EntityExistsException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Adapter cổng {@link InvoiceRepository} của hms-domain (BR-54, BR-86).
 * Chỉ chèn mới ({@code EntityManager#persist}); không có đường cập nhật để bảo đảm hóa đơn ISSUED bất biến.
 */
@Component
public class JpaInvoiceRepositoryAdapter implements InvoiceRepository {

    private final com.team12.hms.infrastructure.persistence.repository.InvoiceRepository jpa;
    private final EntityManager em;

    public JpaInvoiceRepositoryAdapter(
            com.team12.hms.infrastructure.persistence.repository.InvoiceRepository jpa,
            EntityManager em) {
        this.jpa = jpa;
        this.em = em;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Invoice> findByReservationId(UUID reservationId) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");
        return jpa.findByReservation_ReservationId(reservationId).map(JpaInvoiceRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Invoice save(Invoice invoice) {
        Objects.requireNonNull(invoice, "Hóa đơn không được null");
        Objects.requireNonNull(invoice.getId(), "Mã hóa đơn không được null");
        Objects.requireNonNull(invoice.getReservationId(), "Mã đơn đặt phòng không được null");

        if (jpa.existsById(invoice.getId())
                || jpa.findByReservation_ReservationId(invoice.getReservationId()).isPresent()) {
            throw new ConflictException(
                    ErrorCode.DUPLICATE_ENTITY,
                    "Đơn đặt phòng đã có hóa đơn hoặc mã hóa đơn đã tồn tại."
            );
        }

        InvoiceEntity entity = toNewEntity(invoice);
        try {
            em.persist(entity);
            em.flush();
        } catch (DataIntegrityViolationException | PersistenceException ex) {
            if (isUniqueViolation(ex)) {
                throw new ConflictException(
                        ErrorCode.DUPLICATE_ENTITY,
                        "Đơn đặt phòng đã có hóa đơn hoặc mã hóa đơn đã tồn tại."
                );
            }
            throw ex;
        }
        return toDomain(entity, invoice.getReservationId());
    }

    private InvoiceEntity toNewEntity(Invoice invoice) {
        InvoiceEntity e = new InvoiceEntity();
        e.setInvoiceId(invoice.getId());
        e.setReservation(em.getReference(ReservationEntity.class, invoice.getReservationId()));
        e.setIssuedByUserId(invoice.getIssuedByUserId());
        e.setStatus(invoice.getStatus().name());
        e.setRoomCharge(invoice.getRoomCharge());
        e.setHolidaySurcharge(invoice.getHolidaySurcharge());
        e.setEarlyCheckInSurcharge(invoice.getEarlyCheckInSurcharge());
        e.setLateCheckOutSurcharge(invoice.getLateCheckOutSurcharge());
        e.setExtraAdultSurcharge(invoice.getExtraAdultSurcharge());
        e.setExtraChildSurcharge(invoice.getExtraChildSurcharge());
        e.setDiscount(invoice.getDiscount());
        e.setServiceFeeBase(invoice.getServiceFeeBase());
        e.setServiceFee(invoice.getServiceFee());
        e.setExtraServicesTotal(invoice.getExtraServicesTotal());
        e.setTaxableAmount(invoice.getTaxableAmount());
        e.setVatAmount(invoice.getVatAmount());
        e.setTotalAmount(invoice.getTotalAmount());
        e.setDepositPaid(invoice.getDepositPaid());
        e.setAmountDue(invoice.getAmountDue());
        e.setIssuedAt(invoice.getIssuedAt());
        return e;
    }

    private static Invoice toDomain(InvoiceEntity e) {
        return toDomain(e, e.getReservation().getReservationId());
    }

    private static Invoice toDomain(InvoiceEntity e, UUID reservationId) {
        InvoiceDraft draft = new InvoiceDraft(
                reservationId,
                e.getRoomCharge(),
                e.getHolidaySurcharge(),
                e.getEarlyCheckInSurcharge(),
                e.getLateCheckOutSurcharge(),
                e.getExtraAdultSurcharge(),
                e.getExtraChildSurcharge(),
                e.getDiscount(),
                e.getServiceFeeBase(),
                e.getServiceFee(),
                e.getExtraServicesTotal(),
                e.getTaxableAmount(),
                e.getVatAmount(),
                e.getTotalAmount(),
                e.getDepositPaid(),
                e.getAmountDue()
        );
        return Invoice.issueFrom(e.getInvoiceId(), draft, e.getIssuedByUserId(), e.getIssuedAt());
    }

    private static boolean isUniqueViolation(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof EntityExistsException) {
                return true;
            }
            if (current instanceof ConstraintViolationException cve && "23505".equals(cve.getSQLState())) {
                return true;
            }
            if (current instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
