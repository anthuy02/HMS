package com.team12.hms.infrastructure.domainport;

import com.hms.domain.common.BusinessZone;
import com.hms.domain.common.TimeInterval;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.GuestInfo;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.ReservationStatus;
import com.hms.domain.model.VoucherType;
import com.hms.domain.port.ReservationRepository;
import com.team12.hms.infrastructure.persistence.entity.ReservationEntity;
import com.team12.hms.infrastructure.persistence.entity.ReservationHolidayNightEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Adapter lưu trữ đơn đặt phòng v2 cho {@code ReservationService} (BR-55, BR-61, BR-63, BR-92).
 * Snapshot giá lưu ở các cột {@code snap_*} và bảng {@code reservation_holiday_nights}.
 */
@Component
public class JpaReservationRepositoryAdapter implements ReservationRepository {
    private final com.team12.hms.infrastructure.persistence.repository.ReservationRepository jpa;
    private final com.team12.hms.infrastructure.persistence.repository.ReservationHolidayNightRepository nightsJpa;
    private final com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository roomTypeJpa;
    private final com.team12.hms.infrastructure.persistence.repository.RoomRepository roomJpa;
    private final jakarta.persistence.EntityManager entityManager;
    private final com.team12.hms.infrastructure.persistence.LockTimeoutSupport lockTimeout;

    public JpaReservationRepositoryAdapter(
            com.team12.hms.infrastructure.persistence.repository.ReservationRepository jpa,
            com.team12.hms.infrastructure.persistence.repository.ReservationHolidayNightRepository nightsJpa,
            com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository roomTypeJpa,
            com.team12.hms.infrastructure.persistence.repository.RoomRepository roomJpa,
            jakarta.persistence.EntityManager entityManager,
            com.team12.hms.infrastructure.persistence.LockTimeoutSupport lockTimeout) {
        this.jpa = jpa;
        this.nightsJpa = nightsJpa;
        this.roomTypeJpa = roomTypeJpa;
        this.roomJpa = roomJpa;
        this.entityManager = entityManager;
        this.lockTimeout = lockTimeout;
    }

    @Override
    public Optional<Reservation> findById(UUID id) {
        return jpa.findById(id).map(this::toDomain);
    }

    @Override
    public Optional<Reservation> findByIdForUpdate(UUID id) {
        lockTimeout.apply(entityManager);
        Optional<ReservationEntity> locked = jpa.findByIdForUpdate(id);
        // Nếu entity đã nằm trong persistence context (vd: reschedule gọi findById lấy roomTypeId trước khi khóa),
        // bắt buộc refresh sau khi giữ khóa để không đọc lại bản cũ đã cache (BR-91, BR-92).
        locked.ifPresent(entityManager::refresh);
        return locked.map(this::toDomain);
    }

    /** BR-61, BR-63: chỉ CONFIRMED / CHECKED_IN có khoảng chiếm phòng giao với {@code period}. */
    @Override
    public List<Reservation> findActiveByRoomTypeInPeriod(UUID roomTypeId, TimeInterval period) {
        LocalDate from = LocalDate.ofInstant(period.start(), BusinessZone.ZONE);
        LocalDate to = LocalDate.ofInstant(period.end(), BusinessZone.ZONE);
        List<Reservation> result = new ArrayList<>();
        for (ReservationEntity e : jpa.findActiveByRoomTypeAndDateWindow(roomTypeId, from, to)) {
            Reservation r = toDomain(e);
            if (r.getOccupancyInterval(BusinessZone.ZONE).overlaps(period)) {
                result.add(r);
            }
        }
        return result;
    }

    /** BR-24: danh sách mã đơn CONFIRMED có check_in_date <= today (UTC+7) làm ứng viên quét no-show. */
    public List<UUID> findNoShowCandidateIds(LocalDate today) {
        return jpa.findConfirmedIdsWithCheckInDateOnOrBefore(today);
    }

    @Override
    public Reservation saveWithVersion(Reservation res) {
        Optional<ReservationEntity> existing = jpa.findById(res.getId());
        boolean isNew = existing.isEmpty();
        ReservationEntity e = existing.orElseGet(ReservationEntity::new);
        if (!isNew && e.getVersion() != res.getVersion()) {
            throw new ObjectOptimisticLockingFailureException(ReservationEntity.class, res.getId());
        }
        apply(e, res, isNew);
        ReservationEntity saved = jpa.saveAndFlush(e);
        syncHolidayNights(res, isNew);
        return withVersion(res, saved.getVersion());
    }

    private void syncHolidayNights(Reservation res, boolean isNew) {
        Set<String> desired = new HashSet<>();
        for (MonthDay md : res.getSnapshot().holidayDatesInStay()) {
            desired.add(String.format("%02d-%02d", md.getMonthValue(), md.getDayOfMonth()));
        }
        if (isNew) {
            for (String mmdd : desired) {
                nightsJpa.save(new ReservationHolidayNightEntity(res.getId(), mmdd));
            }
            if (!desired.isEmpty()) {
                nightsJpa.flush();
            }
            return;
        }
        List<ReservationHolidayNightEntity> current = nightsJpa.findByReservationId(res.getId());
        Set<String> currentCodes = new HashSet<>();
        boolean changed = false;
        for (ReservationHolidayNightEntity row : current) {
            currentCodes.add(row.getMonthDay());
            if (!desired.contains(row.getMonthDay())) {
                nightsJpa.delete(row);
                changed = true;
            }
        }
        for (String mmdd : desired) {
            if (!currentCodes.contains(mmdd)) {
                nightsJpa.save(new ReservationHolidayNightEntity(res.getId(), mmdd));
                changed = true;
            }
        }
        if (changed) {
            nightsJpa.flush();
        }
    }

    private void apply(ReservationEntity e, Reservation r, boolean isNew) {
        PricingSnapshot s = r.getSnapshot();
        if (isNew) {
            e.setReservationId(r.getId());
            e.setBookingType(r.getBookingType().name());
            e.setRoomType(roomTypeJpa.getReferenceById(r.getRoomTypeId()));
            e.setCreatedByUserId(r.getCreatedByUserId());
            e.setCreatedAt(r.getCreatedAt());
            e.setVipGuest(r.isVipGuest());
            e.setAdultCount((short) r.getAdultCount());
            e.setChild6to11Count((short) r.getChild6To11Count());
            e.setChildUnder6Count((short) r.getChildUnder6Count());
            e.setHourlyStartTime(r.getHourlyStartTime());
            e.setHourlyDurationHours(r.getHourlyDurationHours() == null ? null : r.getHourlyDurationHours().shortValue());
        }
        // BR-55: cập nhật snapshot cả khi đổi lịch (reschedule)
        e.setSnapNightlyRate(s.nightlyRate());
        e.setSnapVoucherCode(s.appliedVoucherCode());
        e.setSnapVoucherType(s.voucherType() == null ? null : s.voucherType().name());
        e.setSnapVoucherValue(s.voucherValue());
        e.setSnapVoucherMaxDiscount(s.voucherMaxDiscount());
        e.setSnapDepositRatePercent(s.depositRatePercent());
        e.setSnapServiceFeeRatePercent(s.serviceFeeRatePercent());
        e.setSnapVatRatePercent(s.vatRatePercent());
        e.setAssignedRoom(r.getAssignedRoomId() == null ? null : roomJpa.getReferenceById(r.getAssignedRoomId()));
        e.setStatus(r.getStatus().name());
        e.setGuestName(r.getGuest().guestName());
        e.setGuestPhone(r.getGuest().guestPhone());
        e.setGuestEmail(r.getGuest().guestEmail());
        e.setCheckInDate(r.getCheckInDate());
        e.setCheckOutDate(r.getCheckOutDate());
        e.setDepositRequired(r.getDepositRequired());
        e.setDepositPaid(r.getDepositPaid());
        e.setDepositForfeited(r.isDepositForfeited());
        e.setCancelledAt(r.getCancelledAt());
        e.setNoShowAt(r.getNoShowAt());
        e.setActualCheckInTime(r.getActualCheckInTime());
        e.setActualCheckOutTime(r.getActualCheckOutTime());
    }

    private Reservation toDomain(ReservationEntity e) {
        Set<MonthDay> holidays = new HashSet<>();
        for (ReservationHolidayNightEntity n : nightsJpa.findByReservationId(e.getReservationId())) {
            holidays.add(MonthDay.of(Integer.parseInt(n.getMonthDay().substring(0, 2)),
                    Integer.parseInt(n.getMonthDay().substring(3, 5))));
        }
        VoucherType voucherType = e.getSnapVoucherType() == null ? null : VoucherType.valueOf(e.getSnapVoucherType());
        // Bảng reservations không có cột min_nights/valid_from/valid_to của voucher (DB v2).
        // Voucher đã được kiểm điều kiện lúc đặt và không được đọc lại bảng vouchers hiện hành (BR-55),
        // nhưng VoucherValidator trong hms-domain yêu cầu đủ 3 trường này khác null khi có mã voucher;
        // vì vậy dùng (1, checkInDate, checkInDate) để giữ nguyên hiệu lực snapshot đã chốt.
        boolean hasVoucher = e.getSnapVoucherCode() != null;
        PricingSnapshot snapshot = new PricingSnapshot(
                e.getSnapNightlyRate(), holidays, e.getSnapVoucherCode(), voucherType,
                e.getSnapVoucherValue(), e.getSnapVoucherMaxDiscount(),
                hasVoucher ? 1 : null,
                hasVoucher ? e.getCheckInDate() : null,
                hasVoucher ? e.getCheckInDate() : null,
                e.getSnapDepositRatePercent(), e.getSnapServiceFeeRatePercent(), e.getSnapVatRatePercent());
        return Reservation.reconstitute(
                e.getReservationId(), BookingType.valueOf(e.getBookingType()), e.getRoomType().getRoomTypeId(),
                e.getAssignedRoom() == null ? null : e.getAssignedRoom().getRoomId(), e.getCreatedByUserId(),
                ReservationStatus.valueOf(e.getStatus()),
                new GuestInfo(e.getGuestName(), e.getGuestPhone(), e.getGuestEmail()), e.isVipGuest(),
                e.getAdultCount(), e.getChild6to11Count(), e.getChildUnder6Count(),
                e.getCheckInDate(), e.getCheckOutDate(), e.getHourlyStartTime(),
                e.getHourlyDurationHours() == null ? null : e.getHourlyDurationHours().intValue(),
                e.getDepositRequired(), e.getDepositPaid(), e.isDepositForfeited(), snapshot,
                e.getCreatedAt(), e.getCancelledAt(), e.getNoShowAt(),
                e.getActualCheckInTime(), e.getActualCheckOutTime(), e.getVersion());
    }

    private static Reservation withVersion(Reservation r, long version) {
        return Reservation.reconstitute(
                r.getId(), r.getBookingType(), r.getRoomTypeId(), r.getAssignedRoomId(), r.getCreatedByUserId(),
                r.getStatus(), r.getGuest(), r.isVipGuest(), r.getAdultCount(), r.getChild6To11Count(),
                r.getChildUnder6Count(), r.getCheckInDate(), r.getCheckOutDate(), r.getHourlyStartTime(),
                r.getHourlyDurationHours(), r.getDepositRequired(), r.getDepositPaid(), r.isDepositForfeited(),
                r.getSnapshot(), r.getCreatedAt(), r.getCancelledAt(), r.getNoShowAt(),
                r.getActualCheckInTime(), r.getActualCheckOutTime(), version);
    }
}
