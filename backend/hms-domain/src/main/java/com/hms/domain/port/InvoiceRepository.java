package com.hms.domain.port;

import com.hms.domain.model.Invoice;

import java.util.Optional;
import java.util.UUID;

/**
 * Port lưu trữ hóa đơn phát hành (Hình 2b, BR-54, BR-86).
 */
public interface InvoiceRepository {
    Optional<Invoice> findByReservationId(UUID reservationId);

    Invoice save(Invoice invoice);
}
