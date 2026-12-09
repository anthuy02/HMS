package com.hms.application.fake;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.Holiday;
import com.hms.domain.model.RoomType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemoryTransactionRunnerTest {

    private InMemoryRoomTypeRepository roomTypeRepo;
    private InMemoryHolidayRepository holidayRepo;
    private InMemoryReservationRepository reservationRepo;
    private InMemoryTransactionRunner txRunner;

    @BeforeEach
    void setUp() {
        roomTypeRepo = new InMemoryRoomTypeRepository();
        holidayRepo = new InMemoryHolidayRepository();
        reservationRepo = new InMemoryReservationRepository();
        txRunner = new InMemoryTransactionRunner(roomTypeRepo, holidayRepo, reservationRepo);
        reservationRepo.setTransactionRunner(txRunner);
    }

    @Test
    @DisplayName("Ca 1 (P8P-F03): Giao dịch lồng commit, giao dịch ngoài rollback -> dữ liệu của lồng còn, dữ liệu của ngoài mất")
    void nestedCommitSurvivesOuterRollback() {
        UUID outerId = UUID.randomUUID();
        assertFalse(txRunner.isInTransaction());

        assertThrows(RuntimeException.class, () -> txRunner.runInNewTx(() -> {
            assertTrue(txRunner.isInTransaction());
            roomTypeRepo.seed(RoomType.create(outerId, "OUTER", BigDecimal.valueOf(1_000_000), 2));
            txRunner.runInNewTx(() -> {
                holidayRepo.seed(Holiday.of(4, 30, "30/4"));
                return null;
            });
            throw new IllegalStateException("Outer fails");
        }));

        assertFalse(txRunner.isInTransaction());
        assertTrue(roomTypeRepo.findById(outerId).isEmpty());
        assertEquals(1, holidayRepo.findAll().size());
    }

    @Test
    @DisplayName("Ca 2 (P8P-F03): Giao dịch lồng rollback -> dữ liệu của lồng mất, giao dịch ngoài vẫn chạy tiếp và commit")
    void nestedRollbackDoesNotBreakOuterTx() {
        UUID outerId = UUID.randomUUID();

        txRunner.runInNewTx(() -> {
            roomTypeRepo.seed(RoomType.create(outerId, "OUTER", BigDecimal.valueOf(1_000_000), 2));
            assertThrows(RuntimeException.class, () -> txRunner.runInNewTx(() -> {
                holidayRepo.seed(Holiday.of(5, 1, "1/5"));
                throw new IllegalStateException("Nested fails");
            }));
            assertEquals(0, holidayRepo.findAll().size());
            return null;
        });

        assertTrue(roomTypeRepo.findById(outerId).isPresent());
        assertEquals(0, holidayRepo.findAll().size());
    }

    @Test
    @DisplayName("Ca 3 (P8P-F03): Giao dịch ngoài đã ghi participant A trước khi mở giao dịch lồng rồi lồng ghi tiếp A -> ném IllegalStateException")
    void outerAndNestedMutatingSameParticipantThrowsIllegalStateException() {
        UUID outerId = UUID.randomUUID();
        UUID nestedId = UUID.randomUUID();

        assertThrows(IllegalStateException.class, () -> txRunner.runInNewTx(() -> {
            roomTypeRepo.seed(RoomType.create(outerId, "OUTER", BigDecimal.valueOf(1_000_000), 2));
            txRunner.runInNewTx(() -> {
                roomTypeRepo.seed(RoomType.create(nestedId, "NESTED", BigDecimal.valueOf(2_000_000), 3));
                return null;
            });
            return null;
        }));
    }

    @Test
    @DisplayName("Ca 4 (P8P-F08): Hai giao dịch lồng liên tiếp cùng ghi một participant rồi commit; giao dịch ngoài commit -> không ném lỗi, giữ cả hai")
    void twoSequentialNestedTxsOnSameParticipantThenOuterCommit() {
        txRunner.runInNewTx(() -> {
            txRunner.runInNewTx(() -> {
                holidayRepo.seed(Holiday.of(4, 30, "30/4"));
                return null;
            });
            txRunner.runInNewTx(() -> {
                holidayRepo.seed(Holiday.of(5, 1, "1/5"));
                return null;
            });
            return null;
        });

        assertEquals(2, holidayRepo.findAll().size());
    }

    @Test
    @DisplayName("Ca 5 (P8P-F08): Hai giao dịch lồng liên tiếp cùng ghi một participant rồi commit; giao dịch ngoài rollback -> cả hai thay đổi vẫn còn")
    void twoSequentialNestedTxsOnSameParticipantThenOuterRollback() {
        UUID outerId = UUID.randomUUID();

        assertThrows(IllegalStateException.class, () -> txRunner.runInNewTx(() -> {
            roomTypeRepo.seed(RoomType.create(outerId, "OUTER", BigDecimal.valueOf(1_000_000), 2));
            txRunner.runInNewTx(() -> {
                holidayRepo.seed(Holiday.of(4, 30, "30/4"));
                return null;
            });
            txRunner.runInNewTx(() -> {
                holidayRepo.seed(Holiday.of(5, 1, "1/5"));
                return null;
            });
            throw new IllegalStateException("Outer fails");
        }));

        assertTrue(roomTypeRepo.findById(outerId).isEmpty());
        assertEquals(2, holidayRepo.findAll().size());
    }

    @Test
    @DisplayName("Ca 6 (P9 §2.4): InMemoryReservationRepository.findByIdForUpdate gọi ngoài giao dịch -> ném IllegalStateException")
    void reservationFindByIdForUpdateOutsideTxThrowsIllegalState() {
        UUID resId = UUID.randomUUID();
        assertThrows(IllegalStateException.class, () -> reservationRepo.findByIdForUpdate(resId));
    }

    @Test
    @DisplayName("Ca 7 (P9 §2.4): Giao dịch A giữ khóa đơn; giao dịch B qua runAsConcurrentRequest xin cùng khóa -> ném 409 CONCURRENT_CONFLICT")
    void reservationLockHeldByABlocksBWith409() {
        UUID resId = UUID.randomUUID();
        txRunner.runInNewTx(() -> {
            reservationRepo.findByIdForUpdate(resId);
            txRunner.runAsConcurrentRequest(() -> {
                ConflictException ex = assertThrows(ConflictException.class,
                    () -> txRunner.runInNewTx(() -> reservationRepo.findByIdForUpdate(resId)));
                assertEquals(ErrorCode.CONCURRENT_CONFLICT, ex.getErrorCode());
            });
            return null;
        });
    }

    @Test
    @DisplayName("Ca 8 (P9 §2.4): Giao dịch A commit -> khóa đơn được nhả, giao dịch B xin khóa thành công")
    void reservationLockReleasedAfterCommit() {
        UUID resId = UUID.randomUUID();
        txRunner.runInNewTx(() -> reservationRepo.findByIdForUpdate(resId));
        txRunner.runInNewTx(() -> reservationRepo.findByIdForUpdate(resId));
    }

    @Test
    @DisplayName("Ca 9 (P9 §2.4): Giao dịch A rollback -> khóa đơn được nhả, giao dịch B xin khóa thành công")
    void reservationLockReleasedAfterRollback() {
        UUID resId = UUID.randomUUID();
        assertThrows(IllegalStateException.class, () -> txRunner.runInNewTx(() -> {
            reservationRepo.findByIdForUpdate(resId);
            throw new IllegalStateException("Rollback A");
        }));
        txRunner.runInNewTx(() -> reservationRepo.findByIdForUpdate(resId));
    }

    @Test
    @DisplayName("Ca 10 (P9P-F02): A giữ khóa và ghi thay đổi A; B commit thay đổi độc lập qua runAsConcurrentRequest; A rollback -> dữ liệu B còn, A mất, khóa nhả")
    void concurrentRequestBCommitSurvivesOuterARollbackAndLockReleases() {
        UUID resId = UUID.randomUUID();
        UUID outerTypeId = UUID.randomUUID();

        assertThrows(IllegalStateException.class, () -> txRunner.runInNewTx(() -> {
            reservationRepo.findByIdForUpdate(resId);
            roomTypeRepo.seed(RoomType.create(outerTypeId, "OUTER", BigDecimal.valueOf(1_000_000), 2));
            txRunner.runAsConcurrentRequest(() -> txRunner.runInNewTx(() -> {
                holidayRepo.seed(Holiday.of(9, 2, "2/9"));
                return null;
            }));
            throw new IllegalStateException("Rollback A");
        }));

        // Dữ liệu B vẫn còn, dữ liệu A mất, khóa của A đã được nhả
        assertEquals(1, holidayRepo.findAll().size());
        assertTrue(roomTypeRepo.findById(outerTypeId).isEmpty());
        txRunner.runInNewTx(() -> reservationRepo.findByIdForUpdate(resId));
    }
}
