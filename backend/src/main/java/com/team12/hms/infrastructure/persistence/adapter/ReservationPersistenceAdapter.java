package com.team12.hms.infrastructure.persistence.adapter;

import com.team12.hms.application.port.out.ReservationPort;
import com.team12.hms.domain.reservation.Reservation;
import com.team12.hms.infrastructure.persistence.entity.ReservationEntity;
import com.team12.hms.infrastructure.persistence.repository.ReservationRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Map đơn đặt phòng giữa domain cũ và bảng reservations v2 (SRS Table 6).
 *
 * <p>Khác biệt đã biết, chờ BE-01 chuyển sang hms-domain:
 * <ul>
 *   <li>v2 không có reservation_code: mã được suy ra từ id bằng {@code ReservationCodes}; total_price, giá theo giờ: domain nhận null / 0.</li>
 *   <li>Domain cũ thiếu created_by_user_id, số trẻ em, VIP, snapshot tỷ lệ và voucher:
 *       các cột này giữ nguyên giá trị trong CSDL, đơn mới sẽ bị CSDL từ chối (NOT NULL).</li>
 *   <li>HOURLY: checkInTime ↔ hourly_start_time, checkOutTime ↔ start + hourly_duration_hours.</li>
 *   <li>OPEN-32: deposit_forfeited là cờ; số cọc mất = depositPaid khi cờ bật.</li>
 * </ul>
 */
@Component
public class ReservationPersistenceAdapter implements ReservationPort {

    private static final String HOURLY = "HOURLY";

    private final ReservationRepository reservationRepository;
    private final RoomTypeRepository roomTypeRepository;
    private final RoomRepository roomRepository;

    public ReservationPersistenceAdapter(ReservationRepository reservationRepository,
                                         RoomTypeRepository roomTypeRepository,
                                         RoomRepository roomRepository) {
        this.reservationRepository = reservationRepository;
        this.roomTypeRepository = roomTypeRepository;
        this.roomRepository = roomRepository;
    }

    @Override
    public List<Reservation> findAll() {
        return reservationRepository.findAll().stream().map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public Optional<Reservation> findById(UUID id) {
        return reservationRepository.findById(id).map(this::toDomain);
    }

    /** Lược đồ v2 không có mã đơn riêng (SRS Table 6), nên không có kết quả. */
    @Override
    public Optional<Reservation> findByReservationCode(String code) {
        return Optional.empty();
    }

    @Override
    public Reservation save(Reservation reservation) {
        ReservationEntity saved = reservationRepository.save(toEntity(reservation));
        return toDomain(saved);
    }

    @Override
    public long countOverlappingReservations(UUID roomTypeId, LocalDate checkIn, LocalDate checkOut) {
        return reservationRepository.countOverlappingReservations(roomTypeId, checkIn, checkOut);
    }

    @Override
    public List<Reservation> findByCheckInDate(LocalDate date) {
        return reservationRepository.findByCheckInDate(date).stream().map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<Reservation> findByCheckOutDate(LocalDate date) {
        return reservationRepository.findByCheckOutDate(date).stream().map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public long countByStatus(String status) {
        return reservationRepository.countByStatus(status);
    }

    private Reservation toDomain(ReservationEntity e) {
        if (e == null) return null;
        Reservation d = new Reservation();
        d.setId(e.getReservationId());
        d.setReservationCode(com.team12.hms.application.service.ReservationCodes.of(e.getReservationId()));
        d.setBookingType(e.getBookingType());
        d.setGuestName(e.getGuestName());
        d.setGuestPhone(e.getGuestPhone());
        d.setGuestEmail(e.getGuestEmail());
        if (e.getRoomType() != null) {
            d.setRoomTypeId(e.getRoomType().getRoomTypeId());
            d.setRoomTypeName(e.getRoomType().getRoomTypeName());
        }
        if (e.getAssignedRoom() != null) {
            d.setRoomId(e.getAssignedRoom().getRoomId());
            d.setRoomNumber(e.getAssignedRoom().getRoomNumber());
        }
        d.setCheckInDate(e.getCheckInDate());
        d.setCheckOutDate(e.getCheckOutDate());
        if (HOURLY.equals(e.getBookingType()) && e.getHourlyStartTime() != null && e.getHourlyDurationHours() != null) {
            d.setCheckInTime(e.getHourlyStartTime());
            // Kết thúc đúng 24:00 (ck_res_hourly_end) quay về 00:00.
            d.setCheckOutTime(e.getHourlyStartTime().plusHours(e.getHourlyDurationHours()));
        }
        d.setStatus(e.getStatus());
        d.setSnapNightlyRate(e.getSnapNightlyRate());
        d.setSnapHourlyRateFirstHour(BigDecimal.ZERO);
        d.setSnapHourlyRateAdditional(BigDecimal.ZERO);
        d.setSnapVoucherCode(e.getSnapVoucherCode());
        d.setSnapVoucherType(e.getSnapVoucherType());
        d.setSnapVoucherValue(e.getSnapVoucherValue());
        d.setSnapVoucherMaxDiscount(e.getSnapVoucherMaxDiscount());
        d.setSnapDepositRatePercent(e.getSnapDepositRatePercent());
        d.setSnapServiceFeeRatePercent(e.getSnapServiceFeeRatePercent());
        d.setSnapVatRatePercent(e.getSnapVatRatePercent());
        d.setDepositRequired(e.getDepositRequired());
        d.setDepositPaid(e.getDepositPaid());
        d.setDepositForfeited(e.isDepositForfeited() ? e.getDepositPaid() : BigDecimal.ZERO);
        d.setActualCheckInTime(e.getActualCheckInTime());
        d.setActualCheckOutTime(e.getActualCheckOutTime());
        d.setCreatedAt(e.getCreatedAt());
        return d;
    }

    private ReservationEntity toEntity(Reservation d) {
        if (d == null) return null;
        ReservationEntity e = (d.getId() != null)
                ? reservationRepository.findById(d.getId()).orElseGet(ReservationEntity::new)
                : new ReservationEntity();
        if (d.getId() != null) e.setReservationId(d.getId());
        e.setBookingType(d.getBookingType());
        e.setGuestName(d.getGuestName());
        e.setGuestPhone(d.getGuestPhone());
        e.setGuestEmail(d.getGuestEmail());
        if (d.getRoomTypeId() != null) {
            e.setRoomType(roomTypeRepository.findById(d.getRoomTypeId()).orElse(null));
        }
        e.setAssignedRoom(d.getRoomId() != null ? roomRepository.findById(d.getRoomId()).orElse(null) : null);
        e.setCheckInDate(d.getCheckInDate());
        e.setCheckOutDate(d.getCheckOutDate());
        if (HOURLY.equals(d.getBookingType())) {
            e.setHourlyStartTime(d.getCheckInTime());
            e.setHourlyDurationHours(hours(d.getCheckInTime(), d.getCheckOutTime()));
        } else {
            e.setHourlyStartTime(null);
            e.setHourlyDurationHours(null);
        }
        e.setStatus(d.getStatus());
        e.setSnapNightlyRate(d.getSnapNightlyRate());
        e.setDepositRequired(d.getDepositRequired());
        if (d.getDepositPaid() != null) e.setDepositPaid(d.getDepositPaid());
        e.setDepositForfeited(d.getDepositForfeited() != null && d.getDepositForfeited().signum() > 0);
        e.setActualCheckInTime(d.getActualCheckInTime());
        e.setActualCheckOutTime(d.getActualCheckOutTime());
        if (d.getCreatedAt() != null) e.setCreatedAt(d.getCreatedAt());
        return e;
    }

    /** Số giờ HOURLY từ giờ bắt đầu đến giờ kết thúc; 00:00 nghĩa là 24:00 (BR-04). */
    private static Short hours(LocalTime start, LocalTime end) {
        if (start == null || end == null) return null;
        long minutes = Duration.between(start, end).toMinutes();
        if (minutes <= 0) minutes += 24 * 60;
        return (short) (minutes / 60);
    }
}
