package com.team12.hms.infrastructure.domainport;

import com.hms.application.ReservationService;
import com.hms.application.CheckInOutService;
import com.hms.domain.port.InvoiceRepository;
import com.hms.domain.port.ServiceChargeRepository;
import com.hms.domain.port.CleaningTaskRepository;
import com.team12.hms.application.service.ReservationCreateGate;
import com.hms.domain.common.ClockProvider;
import com.hms.domain.port.HolidayRepository;
import com.hms.domain.port.IdempotencyStore;
import com.hms.domain.port.PaymentGateway;
import com.hms.domain.port.PaymentTransactionRepository;
import com.hms.domain.port.ReservationRepository;
import com.hms.domain.port.RoomRepository;
import com.hms.domain.port.RoomTypeRepository;
import com.hms.domain.port.SystemConfigRepository;
import com.hms.domain.port.VoucherRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Lắp {@link ReservationService} của hms-domain với các adapter hạ tầng (BE-05). Kho idempotency, TransactionRunner, giao
 * dịch thanh toán và cổng thanh toán dùng adapter của PR #21 (persistence/adapter, transaction, payment), không khai
 * báo lại ở đây.
 */
@Configuration
public class DomainWiringConfig {

    @Bean
    public CheckInOutService domainCheckInOutService(
            ReservationRepository reservations, RoomRepository rooms, InvoiceRepository invoices,
            ServiceChargeRepository charges, PaymentTransactionRepository payments, CleaningTaskRepository cleaning,
            PaymentGateway gateway, IdempotencyStore idempotency, ClockProvider clock, ReservationTxRunner runner) {
        return new CheckInOutService(reservations, rooms, invoices, charges, payments, cleaning, gateway,
                idempotency, clock, runner.forDomain());
    }

    /** Giới hạn request tạo đơn đồng thời theo pool Hikari (xem {@link ReservationCreateGate}). */
    @Bean
    public ReservationCreateGate reservationCreateGate(
            @org.springframework.beans.factory.annotation.Value("${spring.datasource.hikari.maximum-pool-size:10}") int poolSize,
            @org.springframework.beans.factory.annotation.Value("${spring.datasource.hikari.connection-timeout:30000}") long waitMillis,
            @org.springframework.beans.factory.annotation.Value("${hms.reservation.create-max-concurrency:#{null}}") Integer override) {
        return ReservationCreateGate.forPool(poolSize, waitMillis, override);
    }

    @Bean
    public ReservationService domainReservationService(
            ReservationRepository reservations, RoomTypeRepository roomTypes, RoomRepository rooms,
            HolidayRepository holidays, SystemConfigRepository configs, VoucherRepository vouchers,
            PaymentTransactionRepository payments, PaymentGateway gateway, IdempotencyStore idempotency,
            ClockProvider clock, ReservationTxRunner txRunner) {
        // Chốt roomTypeName cùng giao dịch đánh dấu hoàn tất (BR-90) và gộp giao dịch giữ khóa vào giao dịch ngoài.
        return new ReservationService(reservations, roomTypes, rooms, holidays, configs, vouchers,
                payments, gateway, new RoomNameFreezingIdempotencyStore(idempotency, roomTypes), clock,
                txRunner.forDomain());
    }
}
