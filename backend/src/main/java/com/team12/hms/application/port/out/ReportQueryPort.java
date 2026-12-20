package com.team12.hms.application.port.out;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Read-only report projections; event timestamps use a half-open interval. */
public interface ReportQueryPort {
    record Daily(LocalDate date, long bookings, long cancellations, long noShows,
                 BigDecimal revenue, BigDecimal refunds, BigDecimal forfeitedDeposits) {}
    record Today(long expectedCheckIn, long expectedCheckOut, long cancelled) {}
    Map<String, Long> roomCounts();
    Today today(LocalDate date, Instant start, Instant end);
    List<Daily> daily(Instant start, Instant end);
}
