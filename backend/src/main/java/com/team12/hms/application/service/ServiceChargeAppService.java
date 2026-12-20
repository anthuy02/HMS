package com.team12.hms.application.service;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ForbiddenException;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.ChargeLineType;
import com.hms.domain.model.ReservationStatus;
import com.hms.domain.model.ServiceCatalogItem;
import com.hms.domain.model.ServiceChargeLine;
import com.hms.domain.port.ReservationRepository;
import com.team12.hms.application.port.in.ServiceChargeUseCase;
import com.team12.hms.application.port.out.ServiceChargePort;
import com.team12.hms.application.port.out.PendingCheckoutPort;
import com.team12.hms.domain.auth.Role;
import com.team12.hms.domain.auth.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

@Service
public class ServiceChargeAppService implements ServiceChargeUseCase {
    private final ReservationRepository reservationRepository;
    private final ServiceChargePort serviceChargePort;
    private final PendingCheckoutPort pendingCheckout;

    public ServiceChargeAppService(ReservationRepository reservationRepository, ServiceChargePort serviceChargePort,
                                   PendingCheckoutPort pendingCheckout) {
        this.reservationRepository = reservationRepository;
        this.serviceChargePort = serviceChargePort;
        this.pendingCheckout = pendingCheckout;
    }

    @Override
    @Transactional
    public ServiceChargeLine addCharge(UUID reservationId, AddCharge command, User actor) {
        if (actor.getRole() != Role.RECEPTIONIST && actor.getRole() != Role.MANAGER) {
            throw new ForbiddenException("Chỉ lễ tân hoặc quản lý mới được ghi dịch vụ phát sinh.");
        }
        var reservation = reservationRepository.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng."));
        if (reservation.getStatus() != ReservationStatus.CHECKED_IN) {
            throw new ConflictException(ErrorCode.INVALID_OPERATION_STATE,
                    "Chỉ được ghi dịch vụ phát sinh khi đơn đang CHECKED_IN.");
        }
        if (pendingCheckout.existsForReservation(reservationId)) {
            throw new ConflictException(ErrorCode.INVALID_OPERATION_STATE,
                    "Đơn đang có giao dịch check-out chưa hoàn tất.");
        }

        UUID lineId = UUID.randomUUID();
        ServiceChargeLine line;
        if (ChargeLineType.DAMAGE.name().equals(command.serviceType())) {
            if (command.itemCode() != null || command.amount() == null) {
                throw invalidCharge("Dòng hư hao cần số tiền và không dùng mã danh mục.");
            }
            int quantity = command.quantity() == null ? 1 : wholeQuantity(command.quantity());
            line = ServiceChargeLine.create(lineId, reservationId, actor.getId(), ChargeLineType.DAMAGE,
                    null, quantity, command.amount(), command.note());
        } else {
            if (command.itemCode() == null || command.itemCode().isBlank()) {
                throw invalidCharge("Cần mã danh mục dịch vụ.");
            }
            if (command.amount() != null || command.note() != null) {
                throw invalidCharge("Số tiền và ghi chú chỉ dùng cho dòng hư hao.");
            }
            ServiceCatalogItem item = serviceChargePort.findCatalogItem(command.itemCode().trim())
                    .filter(ServiceCatalogItem::isActive)
                    .orElseThrow(() -> invalidCharge("Mục dịch vụ không tồn tại hoặc đã ngừng hoạt động."));
            ChargeLineType serviceType = ChargeLineType.valueOf(item.getCategory().name());
            if (command.serviceType() != null && !serviceType.name().equals(command.serviceType())) {
                throw invalidCharge("Loại dịch vụ không khớp với mục trong danh mục.");
            }
            line = ServiceChargeLine.create(lineId, reservationId, actor.getId(), serviceType, item.getCode(),
                    wholeQuantity(command.quantity()), item.getUnitPrice(), null);
        }
        serviceChargePort.save(line);
        return line;
    }

    private static int wholeQuantity(BigDecimal quantity) {
        if (quantity == null) {
            throw invalidCharge("Cần nhập số lượng dịch vụ.");
        }
        try {
            return quantity.intValueExact();
        } catch (ArithmeticException ex) {
            throw invalidCharge("Số lượng dịch vụ phải là số nguyên hợp lệ.");
        }
    }

    private static ValidationException invalidCharge(String message) {
        return new ValidationException(ErrorCode.INVALID_SERVICE_CHARGE, message);
    }
}
