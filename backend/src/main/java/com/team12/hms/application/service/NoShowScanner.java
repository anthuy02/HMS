package com.team12.hms.application.service;

import com.hms.application.ReservationService;
import com.hms.domain.common.ClockProvider;
import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.IllegalStateTransitionException;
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
import java.util.List;
import java.util.UUID;

/**
 * Tác vụ quét định kỳ chuyển các đơn CONFIRMED quá mốc sang NO_SHOW (BR-24, BR-06).
 * Mỗi đơn chạy trong giao dịch riêng của {@link ReservationService#markNoShow(UUID, Instant)}.
 */
@Component
public class NoShowScanner {

    private static final Logger log = LoggerFactory.getLogger(NoShowScanner.class);

    private final JpaReservationRepositoryAdapter reservationAdapter;
    private final ReservationService reservationService;
    private final ClockProvider clockProvider;
    private final boolean scanEnabled;

    public NoShowScanner(JpaReservationRepositoryAdapter reservationAdapter,
                         ReservationService reservationService,
                         ClockProvider clockProvider,
                         @Value("${hms.no-show.scan-enabled:true}") boolean scanEnabled) {
        this.reservationAdapter = reservationAdapter;
        this.reservationService = reservationService;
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
     * Quét một lượt các đơn CONFIRMED có check_in_date <= ngày hiện tại (UTC+7) và gọi domain markNoShow.
     *
     * @return số đơn đã chuyển sang NO_SHOW thành công trong lượt quét
     */
    public int scanOnce() {
        Instant now = clockProvider.now();
        LocalDate today = now.atZone(clockProvider.getBusinessZone()).toLocalDate();
        List<UUID> candidateIds = reservationAdapter.findNoShowCandidateIds(today);
        int marked = 0;
        for (UUID id : candidateIds) {
            try {
                reservationService.markNoShow(id, now);
                marked++;
            } catch (IllegalStateTransitionException ex) {
                // Chưa tới mốc no-show hoặc đơn vừa đổi trạng thái: bỏ qua, không log lỗi
                log.debug("Bỏ qua đơn {} khi quét no-show: {}", id, ex.getMessage());
            } catch (ConcurrencyFailureException | OptimisticLockException
                     | PessimisticLockException | LockTimeoutException | ConflictException ex) {
                // Xung đột version (đơn vừa bị hủy hoặc check-in đồng thời): bỏ qua, log mức INFO
                log.info("Bỏ qua đơn {} do xung đột cập nhật đồng thời khi quét no-show: {}", id, ex.getMessage());
            } catch (RuntimeException ex) {
                // Lỗi riêng lẻ của một đơn không dừng cả lượt quét
                log.warn("Không thể đánh dấu no-show cho đơn {}: {}", id, ex.getMessage());
            }
        }
        return marked;
    }
}
