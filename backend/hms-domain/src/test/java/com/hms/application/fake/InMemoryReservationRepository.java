package com.hms.application.fake;

import com.hms.domain.common.BusinessZone;
import com.hms.domain.common.TimeInterval;
import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.ReservationStatus;
import com.hms.domain.port.ReservationRepository;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Fake ReservationRepository sao chép sâu bằng getter + Reservation.reconstitute (P7P-F02).
 */
public final class InMemoryReservationRepository implements ReservationRepository, Snapshotable {

    private final Map<UUID, Reservation> store = new LinkedHashMap<>();
    private final Map<UUID, Integer> locksByReservationId = new HashMap<>();
    private final ZoneId zone;
    private InMemoryTransactionRunner txRunner;
    private boolean failNextSave = false;
    private long mutationCount = 0L;

    public InMemoryReservationRepository() {
        this(BusinessZone.ZONE);
    }

    public InMemoryReservationRepository(ZoneId zone) {
        this.zone = zone;
    }

    public void setTransactionRunner(InMemoryTransactionRunner txRunner) {
        this.txRunner = txRunner;
        txRunner.addRootTxFinishedListener(this::releaseLocksOwnedBy);
    }

    private void releaseLocksOwnedBy(int rootTxId) {
        locksByReservationId.entrySet().removeIf(e -> e.getValue().intValue() == rootTxId);
    }

    public void failOnNextSave() {
        this.failNextSave = true;
    }

    public int count() {
        return store.size();
    }

    public List<Reservation> findAllSnapshot() {
        List<Reservation> result = new ArrayList<>(store.size());
        for (Reservation r : store.values()) {
            result.add(copy(r));
        }
        return result;
    }

    @Override
    public Optional<Reservation> findById(UUID id) {
        Reservation found = store.get(id);
        return found == null ? Optional.empty() : Optional.of(copy(found));
    }

    @Override
    public Optional<Reservation> findByIdForUpdate(UUID id) {
        if (txRunner != null) {
            if (!txRunner.isInTransaction()) {
                throw new IllegalStateException(
                    "findByIdForUpdate yêu cầu giao dịch đang hoạt động (SELECT FOR UPDATE)"
                );
            }
            int rootTxId = txRunner.getCurrentRootTxId().intValue();
            Integer owner = locksByReservationId.get(id);
            if (owner != null && owner.intValue() != rootTxId) {
                throw new ConflictException(
                    ErrorCode.CONCURRENT_CONFLICT,
                    "Đơn đặt phòng đang bị giao dịch khác khóa"
                );
            }
            locksByReservationId.put(id, Integer.valueOf(rootTxId));
        }
        return findById(id);
    }

    @Override
    public List<Reservation> findActiveByRoomTypeInPeriod(UUID roomTypeId, TimeInterval period) {
        List<Reservation> result = new ArrayList<>();
        for (Reservation r : store.values()) {
            if (r.getRoomTypeId().equals(roomTypeId)
                && (r.getStatus() == ReservationStatus.CONFIRMED || r.getStatus() == ReservationStatus.CHECKED_IN)
                && r.getOccupancyInterval(zone).overlaps(period)) {
                result.add(copy(r));
            }
        }
        return result;
    }

    @Override
    public Reservation saveWithVersion(Reservation res) {
        if (failNextSave) {
            failNextSave = false;
            throw new IllegalStateException("Mô phỏng lỗi lưu Reservation");
        }
        Reservation saved = copyWithVersion(res, res.getVersion() + 1L);
        store.put(saved.getId(), saved);
        mutationCount++;
        return copy(saved);
    }

    public void seed(Reservation res) {
        store.put(res.getId(), copy(res));
        mutationCount++;
    }

    @Override
    public long getMutationCount() {
        return mutationCount;
    }

    @Override
    public Object takeSnapshot() {
        Map<UUID, Reservation> snap = new LinkedHashMap<>();
        for (Map.Entry<UUID, Reservation> e : store.entrySet()) {
            snap.put(e.getKey(), copy(e.getValue()));
        }
        return snap;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void restoreSnapshot(Object snapshot) {
        store.clear();
        Map<UUID, Reservation> snap = (Map<UUID, Reservation>) snapshot;
        for (Map.Entry<UUID, Reservation> e : snap.entrySet()) {
            store.put(e.getKey(), copy(e.getValue()));
        }
    }

    private static Reservation copy(Reservation r) {
        return copyWithVersion(r, r.getVersion());
    }

    private static Reservation copyWithVersion(Reservation r, long version) {
        return Reservation.reconstitute(
            r.getId(),
            r.getBookingType(),
            r.getRoomTypeId(),
            r.getAssignedRoomId(),
            r.getCreatedByUserId(),
            r.getStatus(),
            r.getGuest(),
            r.isVipGuest(),
            r.getAdultCount(),
            r.getChild6To11Count(),
            r.getChildUnder6Count(),
            r.getCheckInDate(),
            r.getCheckOutDate(),
            r.getHourlyStartTime(),
            r.getHourlyDurationHours(),
            r.getDepositRequired(),
            r.getDepositPaid(),
            r.isDepositForfeited(),
            r.getSnapshot(),
            r.getCreatedAt(),
            r.getCancelledAt(),
            r.getNoShowAt(),
            r.getActualCheckInTime(),
            r.getActualCheckOutTime(),
            version
        );
    }
}
