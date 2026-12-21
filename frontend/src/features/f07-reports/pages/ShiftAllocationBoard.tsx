import { useQuery } from '@tanstack/react-query';
import { RefreshCw } from 'lucide-react';
import { Link } from 'react-router-dom';
import { reportQueryKeys, reportService } from '../../../api/services/report.service';
import { useAuth } from '../../../app/providers/AuthProvider';
import { Button } from '../../../components/common/Button';
import { formatIsoToDisplayVN } from '../../../components/common/CalendarPicker';
import { PageHeader } from '../../../components/common/PageHeader';
import { renderQueryState } from '../../../components/common/queryState';
import { formatCurrencyVND } from '../../../utils/formatters';
import { RoomStatusSummary } from '../components/RoomStatusSummary';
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
  const date = today?.date ?? '';
  const period = { from: date, to: date };
  const revenueQuery = useQuery({
    queryKey: reportQueryKeys.revenue(period),
    queryFn: () => reportService.getRevenueReport(period),
    enabled: canViewRevenue && operationsQuery.isSuccess,
    staleTime: 0,
    refetchOnWindowFocus: false,
  });

  const roomState = renderQueryState(roomsQuery);
  const operationsState = renderQueryState(operationsQuery);
  const displayName = user?.fullName || user?.username;
  const dateLabel = date ? `${formatIsoToDisplayVN(date)} theo giờ Việt Nam (UTC+7)` : 'Thống kê trong ngày theo giờ Việt Nam (UTC+7).';

  const refresh = async () => {
    const [, operations] = await Promise.all([roomsQuery.refetch(), operationsQuery.refetch()]);
    // A changed business date loads revenue through the new query key.
    if (canViewRevenue && operations.isSuccess && operations.data.date === date) {
      await revenueQuery.refetch();
    }
  };

  return (
    <div className="hms-report-page">
      <PageHeader
        title={canViewRevenue ? 'Tổng quan' : 'Vận hành hôm nay'}
        subtitle={canViewRevenue && displayName ? `Xin chào, ${displayName} · ${dateLabel}` : dateLabel}
        actions={(
          <Button
            variant="outline"
            icon={<RefreshCw size={15} />}
            onClick={() => void refresh()}
            disabled={roomsQuery.isFetching || operationsQuery.isFetching || (canViewRevenue && revenueQuery.isFetching)}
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
        {canViewRevenue && (
          <section className="hms-report-panel hms-fade-up" aria-labelledby="today-revenue-heading">
            <h2 id="today-revenue-heading">Doanh thu hôm nay</h2>
            {operationsQuery.isError ? (
              <p className="hms-report-message">Cần tải ngày vận hành trước khi xem doanh thu hôm nay.</p>
            ) : renderQueryState(revenueQuery) ?? (revenueQuery.data && (
              <p className="hms-report-total-value">{formatCurrencyVND(revenueQuery.data.totalRevenue)}</p>
            ))}
            <Link to="/reports">Xem báo cáo theo kỳ</Link>
          </section>
        )}
      </div>
    </div>
  );
}
