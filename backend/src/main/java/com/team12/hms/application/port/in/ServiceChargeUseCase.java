package com.team12.hms.application.port.in;

import com.hms.domain.model.ServiceChargeLine;
import com.team12.hms.domain.auth.User;

import java.math.BigDecimal;
import java.util.UUID;

public interface ServiceChargeUseCase {
    record AddCharge(String serviceType, String itemCode, BigDecimal quantity, BigDecimal amount, String note) {}

    ServiceChargeLine addCharge(UUID reservationId, AddCharge command, User actor);
}
