package com.team12.hms.application.service;

import com.hms.domain.common.ClockProvider;
import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.IllegalStateTransitionException;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.Room;
import com.hms.domain.model.RoomStatus;
import com.hms.domain.port.RoomRepository;
import com.hms.domain.port.TransactionRunner;
import com.hms.domain.service.CancellationPolicy;
import com.team12.hms.infrastructure.domainport.JpaReservationRepositoryAdapter;
import jakarta.persistence.LockTimeoutException;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PessimisticLockException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Tác vụ quét định kỳ chuyển các đơn CONFIRMED quá mốc sang NO_SHOW (BR-24, BR-06, BR-91, OPEN-49).
 * Mỗi đơn chạy trong một giao dịch độc lập ({@code REQUIRES_NEW}), khóa đơn trước khi kiểm tra giao dịch tiền dở dang
 * và gọi trực tiếp quy tắc của domain ({@link Reservation#markNoShow}, {@link Room#transitionTo}).
 */
@Component
public class NoShowScanner {

    private static final Logger log = LoggerFactory.getLogger(NoShowScanner.class);

    private final JpaReservationRepositoryAdapter reservationAdapter;
    private final RoomRepository roomRepo;
    private final PendingPaymentGuard pendingPaymentGuard;
    private final TransactionRunner txRunner;
    private final ClockProvider clockProvider;
    private final boolean scanEnabled;
    private final CancellationPolicy cancellationPolicy = new CancellationPolicy();

    public NoShowScanner(JpaReservationRepositoryAdapter reservationAdapter,
                         RoomRepository roomRepo,
                         PendingPaymentGuard pendingPaymentGuard,
                         TransactionRunner txRunner,
                         ClockProvider clockProvider,
                         @Value("${hms.no-show.scan-enabled:true}") boolean scanEnabled) {
        this.reservationAdapter = reservationAdapter;
        this.roomRepo = roomRepo;
        this.pendingPaymentGuard = pendingPaymentGuard;
        this.txRunner = txRunner;
        this.clockProvider = clockProvider;
        this.scanEnabled = scanEnabled;
    }

    @Scheduled(fixedDelayString = "${hms.no-show.scan-interval:PT5M}")
    public void scheduledScan() {
        if (!scanEnabled) {
            return;
        }
        scanOnce();
    }

    /**
     * Quét một lượt các đơn CONFIRMED có check_in_date <= ngày hiện tại (UTC+7).
     *
     * @return số đơn đã chuyển sang NO_SHOW thành công trong lượt quét
     */
    public int scanOnce() {
        Instant now = clockProvider.now();
        ZoneId zone = clockProvider.getBusinessZone();
        LocalDate today = now.atZone(zone).toLocalDate();
        List<UUID> candidateIds = reservationAdapter.findNoShowCandidateIds(today);
        int marked = 0;
        for (UUID id : candidateIds) {
            try {
                markSingleNoShow(id, now, zone);
                marked++;
            } catch (IllegalStateTransitionException ex) {
                // Chưa tới mốc no-show hoặc đơn vừa đổi trạng thái: bỏ qua, không log lỗi
                log.debug("Bỏ qua đơn {} khi quét no-show: {}", id, ex.getMessage());
            } catch (ConflictException ex) {
                // TODO(OPEN-49): Đơn đang có thao tác tiền dở dang hoặc xung đột nghiệp vụ -> bỏ qua ở lượt này, log INFO
                log.info("Bỏ qua đơn {} khi quét no-show (giao dịch tiền dở dang / xung đột): {}", id, ex.getMessage());
            } catch (ConcurrencyFailureException | OptimisticLockException
                     | PessimisticLockException | LockTimeoutException ex) {
                // Xung đột version/khóa (đơn vừa bị hủy hoặc check-in đồng thời): bỏ qua, log mức INFO
                log.info("Bỏ qua đơn {} do xung đột cập nhật đồng thời khi quét no-show: {}", id, ex.getMessage());
            } catch (RuntimeException ex) {
                // Lỗi riêng lẻ của một đơn không dừng cả lượt quét
                log.warn("Không thể đánh dấu no-show cho đơn {}: {}", id, ex.getMessage());
            }
        }
        return marked;
    }

    /**
     * // TODO(OPEN-49): Phần điều phối phản chiếu {@code ReservationService#markNoShow}, bổ sung khóa đơn trước
     * ({@code findByIdForUpdate}) và {@link PendingPaymentGuard#ensureNone(UUID)} trong cùng một giao dịch
     * {@code REQUIRES_NEW}. Không gọi {@code ReservationService#markNoShow} từ bên trong giao dịch đang giữ khóa vì
     * hàm đó tự mở {@code REQUIRES_NEW} trên kết nối khác và sẽ chờ chính khóa của giao dịch ngoài (tự treo).
     */
    private void markSingleNoShow(UUID reservationId, Instant now, ZoneId zone) {
        txRunner.runInNewTx(() -> {
            Reservation res = reservationAdapter.findByIdForUpdate(reservationId)
                    .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy đơn đặt phòng"));
            pendingPaymentGuard.ensureNone(reservationId);
            UUID oldAssignedRoomId = res.getAssignedRoomId();
            res.markNoShow(now, zone, cancellationPolicy);
            if (oldAssignedRoomId != null) {
                Room room = roomRepo.findById(oldAssignedRoomId)
                        .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy phòng đã gán"));
                room.transitionTo(RoomStatus.AVAILABLE, null);
                roomRepo.saveWithVersion(room);
            }
            reservationAdapter.saveWithVersion(res);
            return null;
        });
    }
}
