package com.team12.hms.web.dto;

import com.hms.domain.model.ChargeLineType;
import com.hms.domain.model.ServiceChargeLine;

import java.math.BigDecimal;
import java.util.UUID;

public class ServiceChargeDtos {
    public record AddChargeRequest(String serviceType, String itemCode, BigDecimal quantity,
                                   BigDecimal amount, String note) {}

    public record ChargeResponse(UUID id, UUID reservationId, ChargeLineType serviceType, String itemCode,
                                 int quantity, BigDecimal unitPriceSnapshot, BigDecimal lineTotal,
                                 String damageNote, String message) {
        public static ChargeResponse from(ServiceChargeLine line) {
            return new ChargeResponse(line.getId(), line.getReservationId(), line.getServiceType(), line.getItemCode(),
                    line.getQuantity(), line.getUnitPriceSnapshot(), line.getLineTotal(), line.getDamageNote(),
                    "Đã ghi nhận dịch vụ vào đơn đặt phòng thành công.");
        }
    }
}
