package com.team12.hms.application.service;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.InvoiceDraft;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.ReservationStatus;
import com.hms.domain.model.ServiceChargeLine;
import com.hms.domain.port.ReservationRepository;
import com.hms.domain.port.ServiceChargeRepository;
import com.hms.domain.service.BillingService;
import com.team12.hms.application.port.in.InterimBalanceUseCase;
import com.team12.hms.domain.common.ClockProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Số dư tạm tính cho đơn đang CHECKED_IN (BR-87, BR-50..53, BR-55).
 * Điều kiện trạng thái chép từ {@code com.hms.application.CheckInOutService#previewBalance};
 * khi BE-10 lắp đủ cổng cho {@code CheckInOutService}, có thể chuyển sang gọi thẳng nó.
 */
@Service
public class InterimBalanceAppService implements InterimBalanceUseCase {

    private final ReservationRepository reservationRepo;
    private final ServiceChargeRepository serviceChargeRepo;
    private final ClockProvider clock;
    private final BillingService billingService = new BillingService();

    public InterimBalanceAppService(
            ReservationRepository reservationRepo,
            ServiceChargeRepository serviceChargeRepo,
            ClockProvider clock) {
        this.reservationRepo = reservationRepo;
        this.serviceChargeRepo = serviceChargeRepo;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Result previewBalance(UUID reservationId) {
        Objects.requireNonNull(reservationId, "Mã đơn đặt phòng không được null");

        Reservation res = reservationRepo.findById(reservationId)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
        if (res.getStatus() != ReservationStatus.CHECKED_IN) {
            throw new ConflictException(
                    ErrorCode.INVALID_OPERATION_STATE,
                    "Chỉ được xem số dư tạm tính khi đơn đang ở trạng thái CHECKED_IN"
            );
        }
        List<ServiceChargeLine> services = serviceChargeRepo.findByReservationId(reservationId);
        Instant asOf = clock.now();
        InvoiceDraft draft = billingService.calculateInvoice(res, services, asOf, ClockProvider.ZONE_VN);
        return new Result(draft, asOf);
    }
}
