package com.team12.hms.application.service;

import com.hms.application.ReservationService;
import com.hms.domain.common.ClockProvider;
import com.hms.domain.common.TimeInterval;
import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.Holiday;
import com.hms.domain.model.IdempotencyRecord;
import com.hms.domain.model.PaymentTransaction;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.ReservationStatus;
import com.hms.domain.model.Room;
import com.hms.domain.model.RoomStatus;
import com.hms.domain.model.RoomType;
import com.hms.domain.model.SystemConfig;
import com.hms.domain.model.TransactionStatus;
import com.hms.domain.model.Voucher;
import com.hms.domain.model.VoucherType;
import com.hms.domain.port.GatewayResult;
import com.hms.domain.port.HolidayRepository;
import com.hms.domain.port.IdempotencyCheckResult;
import com.hms.domain.port.IdempotencyOutcome;
import com.hms.domain.port.IdempotencyStore;
import com.hms.domain.port.PaymentGateway;
import com.hms.domain.port.PaymentTransactionRepository;
import com.hms.domain.port.ReservationRepository;
import com.hms.domain.port.RoomRepository;
import com.hms.domain.port.RoomTypeRepository;
import com.hms.domain.port.SystemConfigRepository;
import com.hms.domain.port.TransactionRunner;
import com.hms.domain.port.VoucherRepository;
import com.team12.hms.application.port.out.IdempotentResponseMetaPort;
import com.team12.hms.application.port.out.ReservationPort;
import com.team12.hms.application.port.out.RoomPort;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Môi trường bộ nhớ an toàn đa luồng cho {@code ReservationAppService}: mô phỏng đúng hợp đồng các port
 * (khóa bi quan theo loại phòng tới hết giao dịch ngoài, idempotency 5 trạng thái, giao dịch lồng).
 * Không phải CSDL thật: ca đa luồng trên PostgreSQL nằm ở {@code ReservationCreateApiIntegrationTest}.
 */
final class BookingFixture {
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    /** 2026-12-14 03:00 giờ Việt Nam. */
    static final Instant DEFAULT_NOW = Instant.parse("2026-12-13T20:00:00Z");

    final UUID actor = UUID.randomUUID();
    final UUID standardId = UUID.randomUUID();
    final UUID suiteId = UUID.randomUUID();
    final UUID oddRateId = UUID.randomUUID();

    final AtomicReference<Instant> now = new AtomicReference<>(DEFAULT_NOW);
    final TestClock clock = new TestClock(now);
    final Reservations reservations = new Reservations();
    final RoomTypes roomTypes = new RoomTypes();
    final Rooms rooms = new Rooms();
    final Payments payments = new Payments();
    final Idempotency idempotency = new Idempotency();
    final TxRunner tx = new TxRunner(roomTypes);
    final ToggleGateway gateway = new ToggleGateway();
    final ReservationService domain;
    final ReservationAppService app;

    BookingFixture() {
        this(ReservationCreateGate.unlimited(), key -> Optional.empty());
    }

    BookingFixture(ReservationCreateGate createGate, IdempotentResponseMetaPort responseMeta) {
        roomTypes.add(RoomType.create(standardId, "STANDARD", new BigDecimal("600000"), 2));
        roomTypes.add(RoomType.create(suiteId, "SUITE", new BigDecimal("1800000"), 4));
        roomTypes.add(RoomType.create(oddRateId, "ODD", new BigDecimal("333335"), 2));
        for (int i = 1; i <= 3; i++) rooms.add(Room.create(UUID.randomUUID(), "10" + i, standardId));
        rooms.add(Room.create(UUID.randomUUID(), "301", suiteId));
        rooms.add(Room.create(UUID.randomUUID(), "401", oddRateId));

        Voucher sale10 = Voucher.create("SALE10", VoucherType.PERCENT, new BigDecimal("10.00"),
                new BigDecimal("200000"), 2, LocalDate.of(2026, 1, 1), LocalDate.of(2027, 12, 31));
        Map<String, Voucher> vouchers = Map.of("SALE10", sale10);
        VoucherRepository voucherRepo = code -> Optional.ofNullable(vouchers.get(code));
        SystemConfig config = SystemConfig.create(new BigDecimal("30.00"), new BigDecimal("5.00"),
                new BigDecimal("10.00"), DEFAULT_NOW);
        SystemConfigRepository configRepo = () -> config;
        HolidayRepository holidayRepo = () -> List.of(Holiday.of(1, 1, "Tết Dương lịch"),
                Holiday.of(4, 30, "Giải phóng"), Holiday.of(5, 1, "Lao động"), Holiday.of(9, 2, "Quốc khánh"));

        domain = new ReservationService(reservations, roomTypes, rooms, holidayRepo, configRepo, voucherRepo,
                payments, gateway, idempotency, clock, tx);
        com.team12.hms.domain.common.ClockProvider legacyClock = now::get;
        RoomPort roomPort = mock(RoomPort.class);
        when(roomPort.findRoomTypeById(standardId)).thenReturn(Optional.of(
                new com.team12.hms.domain.room.RoomType(standardId, "STANDARD", 2, new BigDecimal("600000"))));
        when(roomPort.findRoomTypeById(suiteId)).thenReturn(Optional.of(
                new com.team12.hms.domain.room.RoomType(suiteId, "SUITE", 4, new BigDecimal("1800000"))));
        when(roomPort.findRoomTypeById(oddRateId)).thenReturn(Optional.of(
                new com.team12.hms.domain.room.RoomType(oddRateId, "ODD", 2, new BigDecimal("333335"))));
        app = new ReservationAppService(mock(ReservationPort.class), roomPort, legacyClock, domain, roomTypes, rooms, reservations,
                payments, responseMeta, createGate,
                new com.team12.hms.infrastructure.domainport.ReservationTxRunner(tx),
                new ReservationLifecycleService(reservations, rooms, roomPort,
                        new PendingPaymentGuard(payments, idempotency)));
    }

    void setNow(String isoInstant) {
        now.set(Instant.parse(isoInstant));
    }

    /** Số đơn CONFIRMED hiện có. */
    long confirmedCount() {
        return reservations.all().stream().filter(r -> r.getStatus() == ReservationStatus.CONFIRMED).count();
    }

    // ------------------------------------------------------------------ cài đặt các port

    static final class TestClock implements ClockProvider {
        private final AtomicReference<Instant> now;
        TestClock(AtomicReference<Instant> now) { this.now = now; }
        @Override public Instant now() { return now.get(); }
        @Override public LocalDate today() { return now.get().atZone(ZONE).toLocalDate(); }
        @Override public ZoneId getBusinessZone() { return ZONE; }
    }

    static final class ToggleGateway implements PaymentGateway {
        volatile boolean failing;
        final AtomicInteger charges = new AtomicInteger();
        final List<BigDecimal> amounts = new CopyOnWriteArrayList<>();
        final List<String> txIds = new CopyOnWriteArrayList<>();

        @Override public GatewayResult charge(String txId, BigDecimal amount) {
            charges.incrementAndGet();
            amounts.add(amount);
            txIds.add(txId);
            return failing ? new GatewayResult(false, null, "DECLINED") : new GatewayResult(true, txId, null);
        }

        @Override public GatewayResult refund(String txId, BigDecimal amount) {
            return failing ? new GatewayResult(false, null, "DECLINED") : new GatewayResult(true, txId, null);
        }
    }

    /** Giao dịch ngoài giữ khóa loại phòng tới khi kết thúc (tương đương SELECT ... FOR UPDATE). */
    static final class TxRunner implements TransactionRunner {
        private final RoomTypes roomTypes;
        private final ThreadLocal<Integer> depth = ThreadLocal.withInitial(() -> 0);

        TxRunner(RoomTypes roomTypes) { this.roomTypes = roomTypes; }

        @Override public <T> T runInNewTx(Supplier<T> action) {
            depth.set(depth.get() + 1);
            try {
                return action.get();
            } finally {
                depth.set(depth.get() - 1);
                if (depth.get() == 0) roomTypes.releaseAll();
            }
        }

        @Override public <T> T runInCurrentTx(Supplier<T> action) { return runInNewTx(action); }
    }

    static final class RoomTypes implements RoomTypeRepository {
        private final Map<UUID, RoomType> types = new ConcurrentHashMap<>();
        private final Map<UUID, ReentrantLock> locks = new ConcurrentHashMap<>();
        private final ThreadLocal<List<ReentrantLock>> held = ThreadLocal.withInitial(ArrayList::new);

        void add(RoomType t) { types.put(t.getId(), t); }

        @Override public Optional<RoomType> findById(UUID id) { return Optional.ofNullable(types.get(id)); }

        @Override public Optional<RoomType> findByIdForUpdate(UUID id) {
            if (!types.containsKey(id)) return Optional.empty();
            ReentrantLock lock = locks.computeIfAbsent(id, k -> new ReentrantLock());
            lock.lock();
            held.get().add(lock);
            return Optional.of(types.get(id));
        }

        void releaseAll() {
            List<ReentrantLock> mine = held.get();
            for (ReentrantLock l : mine) l.unlock();
            mine.clear();
        }
    }

    static final class Rooms implements RoomRepository {
        private final Map<UUID, Room> rooms = new ConcurrentHashMap<>();

        void add(Room r) { rooms.put(r.getId(), r); }

        void replace(Room r) { rooms.put(r.getId(), r); }

        List<Room> ofType(UUID typeId) {
            return rooms.values().stream().filter(r -> r.getRoomTypeId().equals(typeId)).toList();
        }

        @Override public Optional<Room> findById(UUID id) { return Optional.ofNullable(rooms.get(id)); }

        @Override public int countActiveSupplyByType(UUID typeId) {
            return (int) rooms.values().stream()
                    .filter(r -> r.getRoomTypeId().equals(typeId) && !r.isDeleted()
                            && r.getStatus() != RoomStatus.OUT_OF_SERVICE)
                    .count();
        }

        @Override public Room saveWithVersion(Room room) { rooms.put(room.getId(), room); return room; }
    }

    static final class Reservations implements ReservationRepository {
        private final Map<UUID, Reservation> store = new ConcurrentHashMap<>();

        List<Reservation> all() { return new ArrayList<>(store.values()); }

        @Override public Optional<Reservation> findById(UUID id) { return Optional.ofNullable(store.get(id)); }

        @Override public Optional<Reservation> findByIdForUpdate(UUID id) { return findById(id); }

        @Override public List<Reservation> findActiveByRoomTypeInPeriod(UUID typeId, TimeInterval period) {
            return store.values().stream()
                    .filter(r -> r.getRoomTypeId().equals(typeId)
                            && (r.getStatus() == ReservationStatus.CONFIRMED
                            || r.getStatus() == ReservationStatus.CHECKED_IN)
                            && r.getOccupancyInterval(ZONE).overlaps(period))
                    .toList();
        }

        @Override public Reservation saveWithVersion(Reservation res) { store.put(res.getId(), res); return res; }
    }

    static final class Payments implements PaymentTransactionRepository {
        private final Map<String, PaymentTransaction> byTxId = new ConcurrentHashMap<>();

        List<PaymentTransaction> all() { return new ArrayList<>(byTxId.values()); }

        @Override public PaymentTransaction save(PaymentTransaction tx) { byTxId.put(tx.getTransactionId(), tx); return tx; }

        @Override public Optional<PaymentTransaction> findSucceededByKey(String key) {
            return findByKey(key).filter(t -> t.getStatus() == TransactionStatus.SUCCEEDED);
        }

        @Override public Optional<PaymentTransaction> findByKey(String key) {
            return byTxId.values().stream().filter(t -> t.getIdempotencyKey().equals(key)).findFirst();
        }

        @Override public List<PaymentTransaction> findSucceededByReservationId(UUID reservationId) {
            return byTxId.values().stream()
                    .filter(t -> reservationId.equals(t.getReservationId()) && t.getStatus() == TransactionStatus.SUCCEEDED)
                    .toList();
        }
    }

    /** Idempotency 5 trạng thái, đồng bộ hóa như một dòng bị khóa trong CSDL. */
    static final class Idempotency implements IdempotencyStore {
        private enum State { IN_PROGRESS, INCOMPLETE, COMPLETED }

        private record Entry(IdempotencyRecord record, State state) {}

        private final Map<String, Entry> entries = new HashMap<>();
        private final Set<String> seen = new HashSet<>();

        synchronized int recordCount() { return entries.size(); }

        @Override public synchronized IdempotencyCheckResult checkAndLock(String key, String hash, Instant locked, Instant now) {
            Entry e = entries.get(key);
            if (e == null || e.record().isExpired(now)) {
                IdempotencyRecord fresh = IdempotencyRecord.create(key, hash, 0, null, locked, now);
                entries.put(key, new Entry(fresh, State.IN_PROGRESS));
                return new IdempotencyCheckResult(IdempotencyOutcome.NEW_REQUEST, fresh);
            }
            if (!e.record().getRequestHash().equals(hash)) {
                return new IdempotencyCheckResult(IdempotencyOutcome.PAYLOAD_CONFLICT_422, e.record());
            }
            return switch (e.state()) {
                case IN_PROGRESS -> new IdempotencyCheckResult(IdempotencyOutcome.IN_PROGRESS_409, e.record());
                case INCOMPLETE -> {
                    entries.put(key, new Entry(e.record(), State.IN_PROGRESS));
                    yield new IdempotencyCheckResult(IdempotencyOutcome.RESUME_INCOMPLETE, e.record());
                }
                case COMPLETED -> new IdempotencyCheckResult(IdempotencyOutcome.DUPLICATE_REPLAY, e.record());
            };
        }

        @Override public synchronized void saveInProgressData(String key, String json) {
            Entry e = entries.get(key);
            if (e == null || e.state() != State.IN_PROGRESS) throw new IllegalStateException(key);
            IdempotencyRecord p = e.record();
            entries.put(key, new Entry(IdempotencyRecord.create(key, p.getRequestHash(), 0, json,
                    p.getLockedTimestamp(), p.getCreatedAt()), State.IN_PROGRESS));
        }

        @Override public synchronized void saveCompletedResponse(String key, int status, String json) {
            Entry e = entries.get(key);
            if (e == null || e.state() != State.IN_PROGRESS) throw new IllegalStateException(key);
            IdempotencyRecord p = e.record();
            entries.put(key, new Entry(IdempotencyRecord.create(key, p.getRequestHash(), status, json,
                    p.getLockedTimestamp(), p.getCreatedAt()), State.COMPLETED));
        }

        @Override public synchronized void markIncomplete(String key) {
            Entry e = entries.get(key);
            if (e == null || e.state() != State.IN_PROGRESS) throw new IllegalStateException(key);
            entries.put(key, new Entry(e.record(), State.INCOMPLETE));
        }

        @Override public synchronized boolean isPending(String key) {
            Entry e = entries.get(key);
            return e != null && e.state() != State.COMPLETED;
        }

        @Override public synchronized boolean hasLiveRecord(String key, Instant now) {
            Entry e = entries.get(key);
            return e != null && !e.record().isExpired(now);
        }
    }
}
