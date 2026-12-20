package com.team12.hms.application.service;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidConfigException;
import com.hms.domain.service.ReportCalculator;
import com.team12.hms.application.port.in.ReportUseCase;
import com.team12.hms.application.port.out.ReportQueryPort;
import com.team12.hms.application.port.out.ReportQueryPort.Daily;
import com.team12.hms.domain.common.ClockProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Transactional(readOnly = true)
public class ReportAppService implements ReportUseCase {
    private final ReportQueryPort reports;
    private final ClockProvider clock;
    private final ReportCalculator calculator = new ReportCalculator();
    public ReportAppService(ReportQueryPort reports, ClockProvider clock) {
        this.reports = reports;
        this.clock = clock;
    }

    @Override
    public Map<String, Long> getRoomStatusCounts() {
        Map<String, Long> counts = reports.roomCounts();
        long available = counts.getOrDefault("AVAILABLE", 0L), reserved = counts.getOrDefault("RESERVED", 0L);
        long occupied = counts.getOrDefault("OCCUPIED", 0L), cleaning = counts.getOrDefault("CLEANING", 0L);
        long outOfService = counts.getOrDefault("OUT_OF_SERVICE", 0L);
        return Map.of("available", available, "reserved", reserved, "occupied", occupied,
                "cleaning", cleaning, "outOfService", outOfService,
                "total", available + reserved + occupied + cleaning + outOfService);
    }

    @Override
    public Map<String, Object> getTodayOperations() {
        LocalDate today = clock.today();
        var data = reports.today(today, start(today), start(today.plusDays(1)));
        return Map.of("date", today.toString(), "expectedCheckIn", data.expectedCheckIn(),
                "expectedCheckOut", data.expectedCheckOut(), "cancelledToday", data.cancelled());
    }

    @Override
    public Map<String, Object> getBookingReport(String from, String to) {
        List<Daily> days = period(from, to);
        long bookings = days.stream().mapToLong(Daily::bookings).sum();
        long cancellations = days.stream().mapToLong(Daily::cancellations).sum();
        long noShows = days.stream().mapToLong(Daily::noShows).sum();
        return Map.of("from", from, "to", to, "bookings", bookings, "cancellations", cancellations,
                "noShows", noShows, "cancellationRate", calculator.calcCancellationRatePercent(
                        Math.toIntExact(cancellations), Math.toIntExact(bookings)),
                "daily", days.stream().map(d -> Map.of("date", d.date(), "bookings", d.bookings(),
                        "cancellations", d.cancellations(), "noShows", d.noShows())).toList());
    }

    @Override
    public Map<String, Object> getRevenueReport(String from, String to) {
        List<Daily> days = period(from, to);
        Map<String, Long> rooms = getRoomStatusCounts();
        long total = rooms.get("total");
        BigDecimal occupancy = total == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(rooms.get("occupied"))
                .multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP);
        return Map.of("from", from, "to", to,
                "totalRevenue", days.stream().map(Daily::revenue).reduce(BigDecimal.ZERO, BigDecimal::add),
                "totalRefunds", days.stream().map(Daily::refunds).reduce(BigDecimal.ZERO, BigDecimal::add),
                "totalForfeitedDeposits", days.stream().map(Daily::forfeitedDeposits).reduce(BigDecimal.ZERO, BigDecimal::add),
                "occupancyRate", occupancy,
                "daily", days.stream().map(d -> Map.of("date", d.date(), "revenue", d.revenue(),
                        "refunds", d.refunds(), "forfeitedDeposits", d.forfeitedDeposits())).toList());
    }

    private List<Daily> period(String from, String to) {
        LocalDate first = parse(from), last = parse(to);
        calculator.validateReportPeriod(first, last);
        Map<LocalDate, Daily> found = new HashMap<>();
        for (Daily d : reports.daily(start(first), start(last.plusDays(1)))) found.put(d.date(), d);
        List<Daily> days = new ArrayList<>();
        for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
            days.add(found.getOrDefault(d, new Daily(d, 0, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)));
        }
        return days;
    }
    private static LocalDate parse(String value) {
        if (value == null || !value.matches("\\d{4}-\\d{2}-\\d{2}"))
            throw new InvalidConfigException(ErrorCode.INVALID_REPORT_PERIOD, "from and to must be ISO dates yyyy-MM-dd");
        try { return LocalDate.parse(value); }
        catch (DateTimeParseException ex) { throw new InvalidConfigException(ErrorCode.INVALID_REPORT_PERIOD, "Invalid report date"); }
    }
    private static java.time.Instant start(LocalDate date) { return date.atStartOfDay(ClockProvider.ZONE_VN).toInstant(); }
}
