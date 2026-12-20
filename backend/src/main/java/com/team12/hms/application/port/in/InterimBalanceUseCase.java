package com.team12.hms.application.port.in;

import com.hms.domain.model.InvoiceDraft;

import java.time.Instant;
import java.util.UUID;

/**
 * Use case xem số dư tạm tính cho đơn đang lưu trú (BR-87).
 */
public interface InterimBalanceUseCase {

    Result previewBalance(UUID reservationId);

    record Result(InvoiceDraft draft, Instant asOf) {}
}
