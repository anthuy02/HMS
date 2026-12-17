package com.team12.hms.infrastructure.domainport;

import com.hms.application.ReservationService;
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
import com.hms.domain.port.TransactionRunner;
import com.hms.domain.port.VoucherRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Lắp {@link ReservationService} của hms-domain với các adapter hạ tầng (BE-05). */
@Configuration
public class DomainWiringConfig {

    @Bean
    @ConditionalOnMissingBean(PaymentGateway.class)
    public PaymentGateway paymentGateway() {
        return new SimulatedPaymentGateway();
    }

    /** Giới hạn request tạo đơn đồng thời theo pool Hikari (xem {@link ReservationCreateGate}). */
    @Bean
    public ReservationCreateGate reservationCreateGate(
            @org.springframework.beans.factory.annotation.Value("${spring.datasource.hikari.maximum-pool-size:10}") int poolSize,
            @org.springframework.beans.factory.annotation.Value("${spring.datasource.hikari.connection-timeout:30000}") long waitMillis,
            @org.springframework.beans.factory.annotation.Value("${hms.reservation.create-max-concurrency:0}") int override) {
        int permits = override > 0 ? override : ReservationCreateGate.safeConcurrency(poolSize);
        return new ReservationCreateGate(permits, waitMillis);
    }

    @Bean
    public ReservationService domainReservationService(
            ReservationRepository reservations, RoomTypeRepository roomTypes, RoomRepository rooms,
            HolidayRepository holidays, SystemConfigRepository configs, VoucherRepository vouchers,
            PaymentTransactionRepository payments, PaymentGateway gateway, IdempotencyStore idempotency,
            ClockProvider clock, TransactionRunner tx) {
        return new ReservationService(reservations, roomTypes, rooms, holidays, configs, vouchers,
                payments, gateway, idempotency, clock, tx);
    }
}
