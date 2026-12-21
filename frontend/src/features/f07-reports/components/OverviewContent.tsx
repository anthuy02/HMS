import { Link } from 'react-router-dom';
import { ArrowRight, Banknote, BedDouble, CalendarDays, UserRound } from 'lucide-react';
import type { UseQueryResult } from '@tanstack/react-query';
import { formatIsoToDisplayVN } from '../../../components/common/CalendarPicker';
import { renderQueryState } from '../../../components/common/queryState';
import { StatusBadge } from '../../../components/common/StatusBadge';
import type { Reservation } from '../../../types/reservation.types';
import type { BookingReport, RevenueReport, RoomStatusReport, TodayOperationsReport } from '../../../types/report.types';
import { OverviewRevenueChart, OverviewRoomChart } from './OverviewCharts';
import { CountUpNumber } from './CountUpNumber';
import './OverviewContent.css';

interface OverviewContentProps {
  displayName?: string;
  dates: string[];
  rooms: UseQueryResult<RoomStatusReport>;
  operations: UseQueryResult<TodayOperationsReport>;
  revenue: UseQueryResult<RevenueReport>;
  bookings: UseQueryResult<BookingReport>;
  reservations?: UseQueryResult<Reservation[]>;
  onRefresh: () => void;
  refreshing: boolean;
}

const datePillFormat = new Intl.DateTimeFormat('vi-VN', {
  timeZone: 'Asia/Ho_Chi_Minh', weekday: 'long', day: 'numeric', month: 'long', year: 'numeric',
});

function scheduledTime(row: Reservation, isDeparture: boolean): string | undefined {
  if (row.bookingType === 'NIGHTLY') return isDeparture ? '12:00' : '14:00';
  const start = row.hourlyStartTime;
  if (!start || !isDeparture) return start?.slice(0, 5);
  if (!row.hourlyDurationHours) return undefined;
  const [hours, minutes] = start.split(':');
  return `${String(Number(hours) + row.hourlyDurationHours).padStart(2, '0')}:${minutes}`;
}

export function OverviewContent({ displayName, dates, rooms, operations, revenue, bookings, reservations, onRefresh, refreshing }: OverviewContentProps) {
  const today = operations.data;
  const dailyRevenue = revenue.data?.daily.find(({ date }) => date === today?.date)?.revenue;
  const dailyBookings = bookings.data?.daily.find(({ date }) => date === today?.date)?.bookings;
  const revenueState = renderQueryState(operations, revenue);
  const bookingsState = renderQueryState(operations, bookings);
  const roomState = renderQueryState(rooms);
  const metrics = [
    { label: 'Tổng số phòng', value: rooms.data?.total, icon: BedDouble, to: '/rooms' },
    { label: 'Phòng đang sử dụng', value: rooms.data?.occupied, icon: UserRound, to: '/rooms' },
    { label: 'Đặt phòng hôm nay', value: bookings.data ? dailyBookings ?? 0 : undefined, icon: CalendarDays, to: reservations ? '/reservations' : '/reports' },
    { label: 'Doanh thu hôm nay', value: revenue.data ? dailyRevenue ?? 0 : undefined, icon: Banknote, to: '/reports', unit: 'VND' },
  ];
  const rows = reservations?.data ?? [];
  const hasCreationDates = rows.length > 0 && rows.every((row) => row.createdAt);
  const visibleBookings = today ? rows.filter((row) => row.checkInDate).sort((a, b) => {
    if (hasCreationDates) return b.createdAt.localeCompare(a.createdAt);
    const reference = Date.parse(today.date);
    return Math.abs(Date.parse(a.checkInDate) - reference) - Math.abs(Date.parse(b.checkInDate) - reference);
  }).slice(0, 5) : [];
  const schedule = today ? rows.flatMap((row) => {
    if (row.status === 'CANCELLED' || row.status === 'NO_SHOW') return [];
    const entries = [];
    if (row.checkInDate === today.date) {
      entries.push({ row, isDeparture: false, completed: row.status !== 'CONFIRMED', time: scheduledTime(row, false) });
    }
    if (row.checkOutDate === today.date && row.status !== 'CONFIRMED') {
      entries.push({ row, isDeparture: true, completed: row.status === 'CHECKED_OUT', time: scheduledTime(row, true) });
    }
    return entries;
  }).sort((a, b) => Number(a.completed) - Number(b.completed) ||
    (a.time ?? '99:99').localeCompare(b.time ?? '99:99')).slice(0, 4) : [];
  const frontDeskLink = today ? `/front-desk?date=${today.date}` : '/front-desk';

  return (
    <div className="hms-overview-content">
      <header className="hms-overview-heading">
        <div>
          <h1>{displayName ? `Xin chào, ${displayName}!` : 'Xin chào!'}</h1>
          <p>Chào mừng bạn đến với hệ thống quản lý khách sạn.</p>
        </div>
        <button type="button" className="hms-overview-date" aria-label="Làm mới dữ liệu Tổng quan"
          title="Làm mới dữ liệu Tổng quan" onClick={onRefresh} disabled={refreshing}>
          <CalendarDays size={16} aria-hidden="true" />
          {today ? <time dateTime={today.date}>{datePillFormat.format(new Date(`${today.date}T00:00:00+07:00`))}</time> : <span>Ngày vận hành</span>}
          <span className="hms-overview-date-dot" aria-hidden="true" />
        </button>
      </header>

      <div className="hms-overview-kpis">
        {metrics.map(({ label, value, icon: Icon, to, unit }, index) => (
          <section key={label} className="hms-overview-kpi-card hms-fade-up" aria-label={label} style={{ animationDelay: `${index * 80}ms` }}>
            <Link to={to} className="hms-overview-kpi-link">
              <div className="hms-overview-kpi-top">
                <span>{label}</span>
                <span className="hms-kpi-icon"><Icon size={20} aria-hidden="true" /></span>
              </div>
              <div className="hms-overview-kpi-value">
                {value === undefined ? <span aria-label="Đang chờ dữ liệu">—</span> : <CountUpNumber target={value} delay={index * 35} />}
                {unit && <small>{unit}</small>}
              </div>
            </Link>
          </section>
        ))}
      </div>

      <div className="hms-overview-panels">
        <section className="hms-overview-panel hms-overview-section-card hms-fade-up" aria-labelledby="overview-revenue-heading" style={{ animationDelay: '220ms' }}>
          <div className="hms-overview-panel-heading">
            <h2 id="overview-revenue-heading">Doanh thu 7 ngày gần nhất</h2>
            <Link className="hms-overview-unit" to="/reports" aria-label="Xem báo cáo theo kỳ">VND (TRIỆU)</Link>
          </div>
          <div className="hms-overview-revenue-plot">
            {revenueState ?? (revenue.data && <OverviewRevenueChart dates={dates} daily={revenue.data.daily} />)}
          </div>
        </section>

        <section className="hms-overview-panel hms-overview-section-card hms-fade-up" aria-labelledby="overview-bookings-heading" style={{ animationDelay: '280ms' }}>
          <div className="hms-overview-panel-heading">
            <h2 id="overview-bookings-heading">Đặt phòng gần đây</h2>
            <Link className="hms-overview-link" to={reservations ? '/reservations' : '/reports'}>Chi tiết</Link>
          </div>
          {reservations ? renderQueryState(operations, reservations) ?? (visibleBookings.length ? (
            <div className="hms-table-scroll" role="region" aria-label="Danh sách đặt phòng gần đây" tabIndex={0}>
              <table className="hms-overview-bookings" title={hasCreationDates ? undefined : 'Sắp theo ngày nhận phòng gần ngày vận hành'}>
                <thead><tr><th scope="col">Mã đặt phòng</th><th scope="col">Khách hàng</th><th scope="col">Ngày nhận</th><th scope="col">Trạng thái</th></tr></thead>
                <tbody>
                  {visibleBookings.map((row, index) => (
                    <tr key={row.id} className="hms-row-animate" style={{ animationDelay: `${300 + index * 55}ms` }}>
                      <td>{row.reservationCode}</td><td>{row.guestInfo.fullName}</td><td>{formatIsoToDisplayVN(row.checkInDate)}</td><td><StatusBadge status={row.status} /></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : <p className="hms-report-message">Chưa có đơn đặt phòng.</p>) : bookingsState ?? (bookings.data && (
            <table className="hms-overview-bookings hms-overview-summary-table" aria-label="Số đơn đặt phòng theo ngày">
              <thead><tr><th scope="col">Ngày</th><th scope="col">Số đơn</th><th scope="col">Đã hủy</th><th scope="col">Vắng mặt</th></tr></thead>
              <tbody>
                {bookings.data.daily.slice(-5).reverse().map((entry, index) => (
                  <tr key={entry.date} className="hms-row-animate" style={{ animationDelay: `${300 + index * 55}ms` }}>
                    <td>{formatIsoToDisplayVN(entry.date)}</td><td>{entry.bookings}</td><td>{entry.cancellations}</td><td>{entry.noShows}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          ))}
        </section>
      </div>

      <div className="hms-overview-panels">
        <section className="hms-overview-panel hms-overview-section-card hms-fade-up" aria-labelledby="overview-rooms-heading" style={{ animationDelay: '340ms' }}>
          <div className="hms-overview-panel-heading"><h2 id="overview-rooms-heading">Tình trạng phòng</h2></div>
          {roomState ?? (rooms.data && <OverviewRoomChart rooms={rooms.data} total={<CountUpNumber target={rooms.data.total} delay={150} />} />)}
        </section>

        <section className="hms-overview-panel hms-overview-section-card hms-fade-up" aria-labelledby="overview-schedule-heading" style={{ animationDelay: '400ms' }}>
          <div className="hms-overview-panel-heading">
            <h2 id="overview-schedule-heading">Lịch đặt phòng hôm nay</h2>
            <Link className="hms-overview-link" to={reservations ? frontDeskLink : '/reports/shift'}>Xem tất cả <ArrowRight size={14} aria-hidden="true" /></Link>
          </div>
          {reservations ? renderQueryState(operations, reservations) ?? (schedule.length ? (
            <ul className="hms-overview-schedule" aria-label="Các lượt nhận và trả phòng hôm nay">
              {schedule.map(({ row, isDeparture, completed, time }, index) => (
                <li key={`${row.id}-${isDeparture}`} className="hms-row-animate" style={{ animationDelay: `${420 + index * 60}ms` }}>
                  <span className="hms-overview-schedule-time">{time ?? '—'}</span>
                  <span className="hms-overview-schedule-name">{row.guestInfo.fullName} - {row.roomNumber ? `Phòng ${row.roomNumber}` : 'Chưa gán phòng'}</span>
                  {completed ? (
                    <span className="hms-overview-schedule-action is-departure">{isDeparture ? 'Đã trả phòng' : 'Đã nhận phòng'}</span>
                  ) : (
                    <Link className={`hms-overview-schedule-action${isDeparture ? ' is-departure' : ''}`} to={`${frontDeskLink}&tab=${isDeparture ? 'CHECK_OUT' : 'CHECK_IN'}&q=${encodeURIComponent(row.reservationCode)}`}>
                      {isDeparture ? 'Check-out' : 'Check-in'}
                    </Link>
                  )}
                </li>
              ))}
            </ul>
          ) : <p className="hms-report-message">Hôm nay chưa có lịch nhận hoặc trả phòng.</p>) : renderQueryState(operations) ?? (today && (
            <dl className="hms-overview-schedule hms-overview-schedule-summary">
              <div><dt>Dự kiến check-in</dt><dd>{today.expectedCheckIn.toLocaleString('vi-VN')}</dd></div>
              <div><dt>Dự kiến check-out</dt><dd>{today.expectedCheckOut.toLocaleString('vi-VN')}</dd></div>
              <div><dt>Đơn hủy hôm nay</dt><dd>{today.cancelledToday.toLocaleString('vi-VN')}</dd></div>
            </dl>
          ))}
        </section>
      </div>
    </div>
  );
}
