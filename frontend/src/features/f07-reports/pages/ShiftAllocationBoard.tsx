import { useQuery } from '@tanstack/react-query';
import { RefreshCw } from 'lucide-react';
import { reportQueryKeys, reportService } from '../../../api/services/report.service';
import { Button } from '../../../components/common/Button';
import { formatIsoToDisplayVN } from '../../../components/common/CalendarPicker';
import { PageHeader } from '../../../components/common/PageHeader';
import { renderQueryState } from '../../../components/common/queryState';
import { RoomStatusSummary } from '../components/RoomStatusSummary';
import '../report.css';

export function ShiftAllocationBoard() {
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
  const roomState = renderQueryState(roomsQuery);
  const operationsState = renderQueryState(operationsQuery);
  const today = operationsQuery.data;

  return (
    <div className="hms-report-page">
      <PageHeader
        title="Vận hành hôm nay"
        subtitle={today ? `${formatIsoToDisplayVN(today.date)} theo giờ Việt Nam (UTC+7)` : 'Thống kê trong ngày theo giờ Việt Nam (UTC+7).'}
        actions={(
          <Button
            variant="outline"
            icon={<RefreshCw size={15} />}
            onClick={() => { void roomsQuery.refetch(); void operationsQuery.refetch(); }}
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
