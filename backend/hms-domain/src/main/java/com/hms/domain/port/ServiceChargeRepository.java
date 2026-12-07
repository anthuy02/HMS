package com.hms.domain.port;

import com.hms.domain.model.ServiceChargeLine;

import java.util.List;
import java.util.UUID;

/**
 * Port truy vấn các dòng dịch vụ phát sinh và hư hao của đơn đặt phòng (Hình 2b, BR-50, BR-87).
 */
public interface ServiceChargeRepository {
    List<ServiceChargeLine> findByReservationId(UUID reservationId);
}
