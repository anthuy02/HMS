import { useQuery } from '@tanstack/react-query';
import { RefreshCw } from 'lucide-react';
import { reportQueryKeys, reportService } from '../../../api/services/report.service';
import { reservationService } from '../../../api/services/reservation.service';
import { useAuth } from '../../../app/providers/AuthProvider';
import { Button } from '../../../components/common/Button';
import { formatIsoToDisplayVN } from '../../../components/common/CalendarPicker';
import { PageHeader } from '../../../components/common/PageHeader';
import { renderQueryState } from '../../../components/common/queryState';
import { RoomStatusSummary } from '../components/RoomStatusSummary';
import { OverviewContent } from '../components/OverviewContent';
import { getRecentDates } from '../reportPeriod';
import '../report.css';

export function ShiftAllocationBoard({ overview = false }: { overview?: boolean }) {
  const { role, user } = useAuth();
  const canViewRevenue = overview && (role === 'ADMIN' || role === 'MANAGER');
  const roomsQuery = useQuery({
    queryKey: reportQueryKeys.roomStatus,
    queryFn: reportService.getRoomStatus,
    staleTime: 0,
    refetchOnWindowFocus: true,
  });
  const operationsQuery = useQuery({
    queryKey: reportQueryKeys.today,
    queryFn: reportService.getTodayOperations,
    staleTime: 0,
    refetchOnWindowFocus: true,
  });
  const today = operationsQuery.data;
  const date = today?.date;
  const dates = date ? getRecentDates(date) : [];
  const period = { from: dates[0] ?? '', to: date ?? '' };
  const revenueQuery = useQuery({
    queryKey: reportQueryKeys.revenue(period),
    queryFn: () => reportService.getRevenueReport(period),
    enabled: canViewRevenue && operationsQuery.isSuccess,
    staleTime: 0,
    refetchOnWindowFocus: false,
  });
  const bookingsQuery = useQuery({
    queryKey: reportQueryKeys.bookings(period),
    queryFn: () => reportService.getBookingReport(period),
    enabled: canViewRevenue && operationsQuery.isSuccess,
    staleTime: 0,
  });
  const canViewReservations = canViewRevenue && role === 'MANAGER';
  const reservationsQuery = useQuery({
    queryKey: ['reservations'],
    queryFn: reservationService.getReservations,
    enabled: canViewReservations,
    staleTime: 0,
  });

  const roomState = renderQueryState(roomsQuery);
  const operationsState = renderQueryState(operationsQuery);
  const displayName = user?.fullName || user?.username;
  const dateLabel = date ? `${formatIsoToDisplayVN(date)} theo giờ Việt Nam (UTC+7)` : 'Thống kê trong ngày theo giờ Việt Nam (UTC+7).';

  const refresh = async () => {
    const [, operations] = await Promise.all([roomsQuery.refetch(), operationsQuery.refetch()]);
    // A changed business date loads revenue through the new query key.
    const relatedQueries = [];
    if (canViewReservations) relatedQueries.push(reservationsQuery.refetch());
    if (canViewRevenue && operations.isSuccess && operations.data.date === date) {
      relatedQueries.push(revenueQuery.refetch(), bookingsQuery.refetch());
    }
    await Promise.all(relatedQueries);
  };

  if (canViewRevenue) {
    return (
      <div className="hms-report-page">
        <OverviewContent
          displayName={displayName}
          dates={dates}
          rooms={roomsQuery}
          operations={operationsQuery}
          revenue={revenueQuery}
          bookings={bookingsQuery}
          reservations={canViewReservations ? reservationsQuery : undefined}
          onRefresh={() => void refresh()}
          refreshing={roomsQuery.isFetching || operationsQuery.isFetching || revenueQuery.isFetching ||
            bookingsQuery.isFetching || (canViewReservations && reservationsQuery.isFetching)}
        />
      </div>
    );
  }

  return (
    <div className="hms-report-page">
      <PageHeader
        title="Vận hành hôm nay"
        subtitle={dateLabel}
        actions={(
          <Button
            variant="outline"
            icon={<RefreshCw size={15} />}
            onClick={() => void refresh()}
            disabled={roomsQuery.isFetching || operationsQuery.isFetching}
          >
            Làm mới
          </Button>
        )}
      />
      <div className="hms-report-grid">
        {operationsState ?? (today && (
          <section className="hms-report-panel hms-fade-up" aria-labelledby="today-operations-heading">
            <h2 id="today-operations-heading">Dự kiến trong ngày</h2>
            <dl className="hms-report-list">
              <div><dt>Dự kiến check-in</dt><dd>{today.expectedCheckIn.toLocaleString('vi-VN')}</dd></div>
              <div><dt>Dự kiến check-out</dt><dd>{today.expectedCheckOut.toLocaleString('vi-VN')}</dd></div>
              <div><dt>Đơn hủy hôm nay</dt><dd>{today.cancelledToday.toLocaleString('vi-VN')}</dd></div>
            </dl>
          </section>
        ))}
        {roomState ?? (roomsQuery.data && <RoomStatusSummary rooms={roomsQuery.data} />)}
      </div>
    </div>
  );
}
