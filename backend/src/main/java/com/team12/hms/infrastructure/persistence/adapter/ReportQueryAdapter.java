package com.team12.hms.infrastructure.persistence.adapter;

import com.team12.hms.application.port.out.ReportQueryPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
public class ReportQueryAdapter implements ReportQueryPort {
    private final JdbcTemplate jdbc;
    public ReportQueryAdapter(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public Map<String, Long> roomCounts() {
        Map<String, Long> result = new HashMap<>();
        jdbc.query("select status, count(*) as n from rooms where not deleted group by status", rs -> {
            result.put(rs.getString("status"), rs.getLong("n"));
        });
        return result;
    }

    @Override
    public Today today(LocalDate date, Instant start, Instant end) {
        return jdbc.queryForObject("""
                select count(*) filter (where check_in_date = ? and status not in ('CANCELLED','NO_SHOW')) as arrivals,
                       count(*) filter (where check_out_date = ? and status not in ('CANCELLED','NO_SHOW')) as departures,
                       count(*) filter (where status = 'CANCELLED' and cancelled_at >= ? and cancelled_at < ?) as cancellations
                from reservations
                """, (rs, row) -> new Today(rs.getLong("arrivals"), rs.getLong("departures"), rs.getLong("cancellations")),
                date, date, Timestamp.from(start), Timestamp.from(end));
    }

    @Override
    public List<Daily> daily(Instant start, Instant end) {
        // Each event has its own business timestamp. Refunds and lost deposits are not revenue.
        String sql = """
                with events as (
                  select created_at as event_at, 1 as bookings, 0 as cancellations, 0 as no_shows,
                         0::numeric as revenue, 0::numeric as refunds, 0::numeric as forfeited from reservations
                   where created_at >= ? and created_at < ?
                  union all
                  select cancelled_at, 0, 1, 0, 0, 0, case when deposit_forfeited then deposit_paid else 0 end
                    from reservations where status = 'CANCELLED' and cancelled_at >= ? and cancelled_at < ?
                  union all
                  select no_show_at, 0, 0, 1, 0, 0, case when deposit_forfeited then deposit_paid else 0 end
                    from reservations where status = 'NO_SHOW' and no_show_at >= ? and no_show_at < ?
                  union all
                  select r.actual_check_out_time, 0, 0, 0, i.total_amount, 0, 0
                    from invoices i join reservations r on r.reservation_id = i.reservation_id
                   where i.status = 'ISSUED' and r.actual_check_out_time >= ? and r.actual_check_out_time < ?
                  union all
                  select created_at, 0, 0, 0, 0, amount, 0 from payment_transactions
                   where status = 'SUCCEEDED' and type in ('DEPOSIT_REFUND','CHECKOUT_REFUND')
                     and created_at >= ? and created_at < ?
                )
                select (event_at at time zone 'Asia/Ho_Chi_Minh')::date as day,
                       sum(bookings) as bookings, sum(cancellations) as cancellations, sum(no_shows) as no_shows,
                       sum(revenue) as revenue, sum(refunds) as refunds, sum(forfeited) as forfeited
                  from events group by day order by day
                """;
        Timestamp a = Timestamp.from(start), b = Timestamp.from(end);
        return jdbc.query(sql, (rs, row) -> new Daily(rs.getObject("day", LocalDate.class),
                rs.getLong("bookings"), rs.getLong("cancellations"), rs.getLong("no_shows"),
                rs.getBigDecimal("revenue"), rs.getBigDecimal("refunds"), rs.getBigDecimal("forfeited")),
                a,b,a,b,a,b,a,b,a,b);
    }
}
