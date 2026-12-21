import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { FileSpreadsheet } from 'lucide-react';
import { reportQueryKeys, reportService } from '../../../api/services/report.service';
import { Button } from '../../../components/common/Button';
import { LuxuryDateRangePicker, formatIsoToDisplayVN } from '../../../components/common/CalendarPicker';
import { DataTable, type Column } from '../../../components/common/DataTable';
import { CurrencyDisplay } from '../../../components/common/CurrencyDisplay';
import { PageHeader } from '../../../components/common/PageHeader';
import { renderQueryState } from '../../../components/common/queryState';
import { SegmentedControl } from '../../../components/common/SegmentedControl';
import type { DailyBookingReport, DailyRevenueReport, ReportPeriod } from '../../../types/report.types';
import { businessDateISO } from '../../../utils/businessDate';
import { exportToExcel } from '../../../utils/exportExcel';
import { formatCurrencyVND } from '../../../utils/formatters';
import { RevenueChart } from '../components/RevenueChart';
import { RoomStatusSummary } from '../components/RoomStatusSummary';
import { CountUpNumber } from '../components/CountUpNumber';
import { getPresetPeriods, isValidReportPeriod, type PeriodPreset } from '../reportPeriod';
import '../report.css';

const PERIOD_OPTIONS: { value: PeriodPreset; label: string }[] = [
  { value: 'TODAY', label: 'Hôm nay' },
  { value: 'WEEK', label: 'Tuần này' },
  { value: 'MONTH', label: 'Tháng này' },
];

type DailyRow = DailyRevenueReport & DailyBookingReport & { id: string };

const DAILY_COLUMNS: Column<DailyRow>[] = [
  { key: 'date', header: 'Ngày', render: (row) => formatIsoToDisplayVN(row.date) },
  { key: 'bookings', header: 'Lượt đặt', align: 'right', render: (row) => row.bookings },
  { key: 'cancellations', header: 'Đơn hủy', align: 'right', render: (row) => row.cancellations },
  { key: 'noShows', header: 'No-show', align: 'right', render: (row) => row.noShows },
  { key: 'revenue', header: 'Doanh thu', align: 'right', render: (row) => <CurrencyDisplay amount={row.revenue} color="inherit" isBold={false} fontSize="inherit" /> },
  { key: 'refunds', header: 'Tiền hoàn', align: 'right', render: (row) => <CurrencyDisplay amount={row.refunds} color="inherit" isBold={false} fontSize="inherit" /> },
  { key: 'forfeited', header: 'Cọc mất', align: 'right', render: (row) => <CurrencyDisplay amount={row.forfeitedDeposits} color="inherit" isBold={false} fontSize="inherit" /> },
];

export function ExecutiveDashboardPage() {
  const [preset, setPreset] = useState<PeriodPreset>('WEEK');
  const [customPeriod, setCustomPeriod] = useState<ReportPeriod | null>(null);
  const [page, setPage] = useState(1);
  const [today] = useState(businessDateISO);
  const presets = getPresetPeriods(today);
  const period = customPeriod ?? presets[preset];
  const validPeriod = isValidReportPeriod(period);
  const label = `${formatIsoToDisplayVN(period.from)} – ${formatIsoToDisplayVN(period.to)}`;

  const revenueQuery = useQuery({
    queryKey: reportQueryKeys.revenue(period),
    queryFn: () => reportService.getRevenueReport(period),
    enabled: validPeriod,
    staleTime: 0,
  });
  const bookingsQuery = useQuery({
    queryKey: reportQueryKeys.bookings(period),
    queryFn: () => reportService.getBookingReport(period),
    enabled: validPeriod,
    staleTime: 0,
  });
  const roomsQuery = useQuery({
    queryKey: reportQueryKeys.roomStatus,
    queryFn: reportService.getRoomStatus,
    staleTime: 0,
  });

  const revenue = revenueQuery.data;
  const bookings = bookingsQuery.data;
  const queryState = validPeriod ? renderQueryState(revenueQuery, bookingsQuery) : null;
  const roomState = renderQueryState(roomsQuery);
  const ready = validPeriod && !queryState && revenue && bookings;
  const bookingDays = new Map(bookings?.daily.map((day) => [day.date, day]));
  const rows: DailyRow[] = revenue?.daily.map((day) => ({
    id: day.date,
    bookings: 0,
    cancellations: 0,
    noShows: 0,
    ...day,
    ...bookingDays.get(day.date),
  })) ?? [];
  const hasActivity = rows.some(({ revenue, refunds, forfeitedDeposits, bookings, cancellations, noShows }) =>
    revenue || refunds || forfeitedDeposits || bookings || cancellations || noShows,
  );

  const exportReport = () => {
    if (!ready) return;
    exportToExcel(`bao-cao-hms-${period.from}-${period.to}`, `Báo cáo HMS (${label})`, [
      { header: 'Ngày', accessor: (row) => formatIsoToDisplayVN(row.date) },
      { header: 'Lượt đặt', accessor: (row) => row.bookings, isNumeric: true },
      { header: 'Đơn hủy', accessor: (row) => row.cancellations, isNumeric: true },
      { header: 'No-show', accessor: (row) => row.noShows, isNumeric: true },
      { header: 'Doanh thu (VNĐ)', accessor: (row) => row.revenue, isNumeric: true },
      { header: 'Tiền hoàn (VNĐ)', accessor: (row) => row.refunds, isNumeric: true },
      { header: 'Cọc mất (VNĐ)', accessor: (row) => row.forfeitedDeposits, isNumeric: true },
    ], rows);
  };

  return (
    <div className="hms-report-page hms-executive-report">
      <PageHeader title="Báo cáo" subtitle="Doanh thu, tình hình đặt phòng và trạng thái phòng theo giờ Việt Nam (UTC+7)." />
      <div className="hms-report-controls hms-fade-up">
        <SegmentedControl
          label="Chọn kỳ báo cáo"
          options={PERIOD_OPTIONS}
          value={customPeriod ? null : preset}
          onChange={(value) => {
            setPreset(value);
            setCustomPeriod(null);
            setPage(1);
          }}
        />
        <LuxuryDateRangePicker
          todayDate={today}
          startDate={period.from}
          endDate={period.to}
          displayText={label}
          allowClear={false}
          onChange={({ startDate, endDate }) => {
            setCustomPeriod({ from: startDate, to: endDate });
            setPage(1);
          }}
          presets={PERIOD_OPTIONS.map(({ value, label }) => ({ label, startDate: presets[value].from, endDate: presets[value].to }))}
          containerStyle={{ width: '262px', maxWidth: '100%' }}
        />
        <Button icon={<FileSpreadsheet size={15} />} onClick={exportReport} disabled={!ready}>
          Xuất báo cáo
        </Button>
      </div>
      {!validPeriod && <p className="hms-report-message" role="alert">Chọn kỳ báo cáo hợp lệ, tối đa 366 ngày tính cả ngày đầu và ngày cuối.</p>}
      {queryState}

      {ready && revenue && bookings && (
        <>
          <div className="hms-report-totals" aria-label="Chỉ số tài chính của kỳ">
            {[
              { label: 'Tổng doanh thu', value: revenue.totalRevenue },
              { label: 'Tiền hoàn', value: revenue.totalRefunds },
              { label: 'Cọc mất', value: revenue.totalForfeitedDeposits },
            ].map(({ label, value }, index) => (
              <div key={label} className="hms-report-panel hms-card-interactive hms-fade-up" style={{ animationDelay: `${index * 45}ms` }}>
                <p className="hms-report-total-label">{label}</p>
                <strong className="hms-report-total-value">
                  <CountUpNumber target={value} delay={index * 45} format={formatCurrencyVND} />
                </strong>
              </div>
            ))}
          </div>
          {!hasActivity && <p className="hms-report-message" role="status">Kỳ đã chọn không có dữ liệu phát sinh.</p>}
          <div className="hms-report-grid">
            <RevenueChart daily={revenue.daily} />
            <section className="hms-report-panel hms-card-interactive hms-fade-up" aria-labelledby="booking-report-heading" style={{ animationDelay: '165ms' }}>
              <h2 id="booking-report-heading">Tình hình đặt phòng</h2>
              <dl className="hms-report-list">
                {[
                  ['Số lượt đặt phòng', bookings.bookings.toLocaleString('vi-VN')],
                  ['Đơn hủy', bookings.cancellations.toLocaleString('vi-VN')],
                  ['No-show', bookings.noShows.toLocaleString('vi-VN')],
                  ['Tỷ lệ hủy', `${bookings.cancellationRate.toLocaleString('vi-VN', { maximumFractionDigits: 1 })}%`],
                ].map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}
              </dl>
            </section>
          </div>
          {hasActivity && (
            <section className="hms-report-daily" aria-labelledby="daily-report-heading">
              <h2 id="daily-report-heading">Số liệu theo ngày</h2>
              <DataTable columns={DAILY_COLUMNS} data={rows} currentPage={page} onPageChange={setPage} itemLabel="ngày" />
            </section>
          )}
        </>
      )}
      {roomState ?? (roomsQuery.data && <RoomStatusSummary rooms={roomsQuery.data} className="hms-card-interactive hms-report-room-status" />)}
    </div>
  );
}
