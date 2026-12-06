import React, { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { FileSpreadsheet } from 'lucide-react';
import { reportService } from '../../../api/services/report.service';
import { SearchInput } from '../../../components/common/FormControls';
import { LuxuryDateRangePicker, formatIsoToDisplayVN } from '../../../components/common/CalendarPicker';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { exportToExcel } from '../../../utils/exportExcel';

type PeriodPreset = 'TODAY' | 'WEEK' | 'MONTH';

interface DailyRevenue {
  date: string;
  amount: number; // in million VND
}

const PERIOD_DATA: Record<
  PeriodPreset,
  {
    range: string;
    totalRevenue: number;
    occupancy: number;
    bookings: number;
    growth: string;
    bars: DailyRevenue[];
  }
> = {
  TODAY: {
    range: 'Hôm nay • 28/10/2026',
    totalRevenue: 48500000,
    occupancy: 78,
    bookings: 24,
    growth: '↑ 14%',
    bars: [
      { date: '08:00', amount: 8 },
      { date: '10:00', amount: 15 },
      { date: '12:00', amount: 28 },
      { date: '14:00', amount: 36 },
      { date: '16:00', amount: 44 },
      { date: '18:00', amount: 49 },
    ],
  },
  WEEK: {
    range: 'Tuần này • 22/10 - 28/10/2026',
    totalRevenue: 305000000,
    occupancy: 72,
    bookings: 124,
    growth: '↑ 12%',
    bars: [
      { date: '22/10', amount: 20 },
      { date: '23/10', amount: 35 },
      { date: '24/10', amount: 45 },
      { date: '25/10', amount: 55 },
      { date: '26/10', amount: 40 },
      { date: '27/10', amount: 48 },
      { date: '28/10', amount: 62 },
    ],
  },
  MONTH: {
    range: 'Tháng này • 01/10 - 31/10/2026',
    totalRevenue: 1185000000,
    occupancy: 81,
    bookings: 468,
    growth: '↑ 18%',
    bars: [
      { date: 'Tuần 1', amount: 52 },
      { date: 'Tuần 2', amount: 61 },
      { date: 'Tuần 3', amount: 68 },
      { date: 'Tuần 4', amount: 74 },
    ],
  },
};

const TOP_CUSTOMERS = [
  { rank: 1, name: 'Nguyễn Văn A', spent: 3500000 },
  { rank: 2, name: 'Trần Thị B', spent: 2800000 },
  { rank: 3, name: 'Lê Minh C', spent: 2500000 },
];

const PRESET_RANGES: Record<PeriodPreset, { startDate: string; endDate: string }> = {
  TODAY: { startDate: '2026-10-28', endDate: '2026-10-28' },
  WEEK: { startDate: '2026-10-22', endDate: '2026-10-28' },
  MONTH: { startDate: '2026-10-01', endDate: '2026-10-31' },
};

export const ExecutiveDashboardPage: React.FC = () => {
  const { notify } = useNotification();
  const [selectedFilter, setSelectedFilter] = useState('ALL');
  const [periodPreset, setPeriodPreset] = useState<PeriodPreset>('WEEK');
  const [customRange, setCustomRange] = useState<{ startDate: string; endDate: string } | null>(null);

  const { data: reportData } = useQuery({
    queryKey: ['executive-report'],
    queryFn: reportService.getRevenueReport,
  });

  const activeDataset = PERIOD_DATA[periodPreset];
  const activeRange = customRange || PRESET_RANGES[periodPreset];
  const dateRange = customRange
    ? `${formatIsoToDisplayVN(customRange.startDate)} - ${formatIsoToDisplayVN(customRange.endDate)}`
    : activeDataset.range;
  const totalRevenue = periodPreset === 'TODAY' && reportData?.totalRevenue ? reportData.totalRevenue : activeDataset.totalRevenue;
  const occupancyRate = periodPreset === 'WEEK' && reportData?.occupancyRate ? reportData.occupancyRate : activeDataset.occupancy;
  const totalBookings = activeDataset.bookings;

  const handleExport = () => {
    exportToExcel(
      `bao-cao-doanh-thu-${periodPreset.toLowerCase()}`,
      `Báo cáo Doanh thu HMS (${dateRange})`,
      [
        { header: 'Mốc Thời Gian', accessor: (row) => row.date },
        { header: 'Doanh Thu (Triệu VNĐ)', accessor: (row) => row.amount, isNumeric: true },
      ],
      activeDataset.bars
    );
    notify({
      title: 'Xuất báo cáo thành công',
      message: `Đã xuất báo cáo "${dateRange}" sang tệp Excel (.xls).`,
      type: 'success',
    });
  };

  return (
    <div style={{ maxWidth: '1400px', margin: '0 auto' }}>
      {/* Title */}
      <div style={{ marginBottom: '22px' }}>
        <h1
          style={{
            fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
            fontSize: '32px',
            fontWeight: 700,
            color: '#482e24',
            lineHeight: 1.15,
            margin: '0 0 6px 0',
            letterSpacing: '-0.3px',
          }}
        >
          Báo cáo
        </h1>
        <p
          style={{
            fontFamily: '"Inter", "Nimbus Sans", -apple-system, BlinkMacSystemFont, sans-serif',
            fontSize: '13.5px',
            color: '#73675e',
            margin: 0,
          }}
        >
          Báo cáo phân tích doanh thu, tỷ lệ lấp đầy phòng và hiệu suất kinh doanh khách sạn.
        </p>
      </div>

      {/* Control Bar */}
      <div
        className="hms-fade-up"
        style={{
          display: 'flex',
          gap: '12px',
          alignItems: 'center',
          marginBottom: '24px',
          flexWrap: 'wrap',
        }}
      >
        <SearchInput
          value={selectedFilter === 'ALL' ? '' : selectedFilter}
          onChange={(val) => setSelectedFilter(val || 'ALL')}
          placeholder="Chọn loại phòng, hình thức phòng..."
          style={{ flex: '1 1 260px', minWidth: '240px' }}
        />

        {/* Quick Period Selectors: Hôm nay / Tuần này / Tháng này */}
        <div
          style={{
            display: 'inline-flex',
            gap: '4px',
            backgroundColor: '#ede5d8',
            padding: '4px',
            borderRadius: '10px',
          }}
        >
          {(
            [
              { key: 'TODAY', label: 'Hôm nay' },
              { key: 'WEEK', label: 'Tuần này' },
              { key: 'MONTH', label: 'Tháng này' },
            ] as { key: PeriodPreset; label: string }[]
          ).map((preset) => {
            const active = !customRange && periodPreset === preset.key;
            return (
              <button
                key={preset.key}
                type="button"
                onClick={() => {
                  setPeriodPreset(preset.key);
                  setCustomRange(null);
                }}
                style={{
                  padding: '7px 14px',
                  borderRadius: '7px',
                  border: 'none',
                  backgroundColor: active ? '#482e24' : 'transparent',
                  color: active ? '#f8f5ec' : '#482e24',
                  fontSize: '12.5px',
                  fontWeight: 600,
                  cursor: 'pointer',
                  transition: 'all 0.15s ease',
                }}
              >
                {preset.label}
              </button>
            );
          })}
        </div>

        {/* Date Range Pill */}
        <LuxuryDateRangePicker
          variant="filter"
          startDate={activeRange.startDate}
          endDate={activeRange.endDate}
          displayText={dateRange}
          allowClear={false}
          onChange={(range) => {
            if (range.startDate && range.endDate) {
              setCustomRange(range);
            }
          }}
          presets={[
            { label: 'Hôm nay', ...PRESET_RANGES.TODAY },
            { label: 'Tuần này', ...PRESET_RANGES.WEEK },
            { label: 'Tháng này', ...PRESET_RANGES.MONTH },
          ]}
          containerStyle={{ minWidth: '240px' }}
          style={{ backgroundColor: '#ede5d8', border: '1px solid #e2d7c6' }}
        />

        {/* Export Report Button */}
        <Button variant="primary" icon={<FileSpreadsheet size={15} />} onClick={handleExport}>
          Xuất báo cáo
        </Button>
      </div>

      {/* TOP ROW: Revenue Bar Chart (Left) + KPI Summary (Right) */}
      <div style={{ display: 'grid', gridTemplateColumns: '1.6fr 1fr', gap: '20px', marginBottom: '20px' }}>
        {/* Doanh thu theo ngày - Bar Chart */}
        <div
          className="hms-card-interactive hms-fade-up"
          style={{
            animationDelay: '80ms',
            backgroundColor: '#ffffff',
            borderRadius: '16px',
            padding: '24px 26px',
            border: '1px solid #ebd9c8',
            boxShadow: '0 4px 20px rgba(72, 46, 36, 0.04)',
          }}
        >
          <h3
            style={{
              fontSize: '15px',
              fontWeight: 700,
              color: '#362118',
              margin: '0 0 20px',
            }}
          >
            Doanh thu theo ngày
          </h3>

          {/* Bar Chart Container */}
          <div style={{ display: 'flex', height: '200px', alignItems: 'flex-end', position: 'relative' }}>
            {/* Y-axis Labels & Grid Lines */}
            <div
              style={{
                display: 'flex',
                flexDirection: 'column',
                justifyContent: 'space-between',
                height: '100%',
                paddingRight: '12px',
                fontSize: '11px',
                color: '#95785c',
                fontWeight: 500,
                width: '40px',
                textAlign: 'right',
              }}
            >
              <span>80tr</span>
              <span>60tr</span>
              <span>40tr</span>
              <span>20tr</span>
              <span>0tr</span>
            </div>

            {/* Bars Area with Grid Lines */}
            <div
              style={{
                flex: 1,
                height: '100%',
                position: 'relative',
                display: 'flex',
                alignItems: 'flex-end',
                justifyContent: 'space-around',
                paddingBottom: '24px',
                borderBottom: '1px solid #f2ece3',
              }}
            >
              {/* Background Grid Lines */}
              <div style={{ position: 'absolute', top: 0, left: 0, right: 0, height: '1px', backgroundColor: '#f5efe6' }} />
              <div style={{ position: 'absolute', top: '25%', left: 0, right: 0, height: '1px', backgroundColor: '#f5efe6' }} />
              <div style={{ position: 'absolute', top: '50%', left: 0, right: 0, height: '1px', backgroundColor: '#f5efe6' }} />
              <div style={{ position: 'absolute', top: '75%', left: 0, right: 0, height: '1px', backgroundColor: '#f5efe6' }} />

              {/* Bars */}
              {activeDataset.bars.map((item, idx) => {
                const maxVal = 80;
                const barHeightPercent = (item.amount / maxVal) * 100;

                return (
                  <div
                    key={`${periodPreset}-${idx}`}
                    style={{
                      display: 'flex',
                      flexDirection: 'column',
                      alignItems: 'center',
                      height: '100%',
                      justifyContent: 'flex-end',
                      zIndex: 2,
                    }}
                  >
                    <div
                      className="hms-bar-grow"
                      title={`${item.date}: ${item.amount} triệu`}
                      style={{
                        animationDelay: `${idx * 65}ms`,
                        width: '26px',
                        height: `${barHeightPercent}%`,
                        backgroundColor: '#b88d57',
                        borderRadius: '3px 3px 0 0',
                        transition: 'height 0.3s ease, background-color 0.15s ease',
                        cursor: 'pointer',
                      }}
                      onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = '#9e733e')}
                      onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = '#b88d57')}
                    />
                    <span
                      style={{
                        position: 'absolute',
                        bottom: '2px',
                        fontSize: '11px',
                        color: '#8c7e74',
                        fontWeight: 500,
                      }}
                    >
                      {item.date}
                    </span>
                  </div>
                );
              })}
            </div>
          </div>
        </div>

        {/* KPI Summary Card */}
        <div
          className="hms-card-interactive hms-fade-up"
          style={{
            animationDelay: '140ms',
            backgroundColor: '#ffffff',
            borderRadius: '16px',
            padding: '24px 26px',
            border: '1px solid #ebd9c8',
            boxShadow: '0 4px 20px rgba(72, 46, 36, 0.04)',
            display: 'flex',
            flexDirection: 'column',
            justifyContent: 'space-between',
          }}
        >
          {/* Metric 1: Tổng doanh thu */}
          <div>
            <div style={{ fontSize: '13px', color: '#8c7e74', fontWeight: 500 }}>Tổng doanh thu</div>
            <div
              style={{
                fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
                fontSize: '26px',
                fontWeight: 700,
                color: '#362118',
                marginTop: '4px',
              }}
            >
              {totalRevenue.toLocaleString('vi-VN')} VND
            </div>
          </div>

          <div style={{ height: '1px', backgroundColor: '#f2ece3', margin: '14px 0' }} />

          {/* Metric 2: Công suất phòng */}
          <div>
            <div style={{ fontSize: '13px', color: '#8c7e74', fontWeight: 500 }}>Công suất phòng</div>
            <div
              style={{
                fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
                fontSize: '24px',
                fontWeight: 700,
                color: '#362118',
                marginTop: '4px',
              }}
            >
              {occupancyRate}%
            </div>
          </div>

          <div style={{ height: '1px', backgroundColor: '#f2ece3', margin: '14px 0' }} />

          {/* Metric 3: Số lượt đặt phòng */}
          <div>
            <div style={{ fontSize: '13px', color: '#8c7e74', fontWeight: 500 }}>Số lượt đặt phòng</div>
            <div style={{ display: 'flex', alignItems: 'center', marginTop: '4px' }}>
              <span
                style={{
                  fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
                  fontSize: '24px',
                  fontWeight: 700,
                  color: '#362118',
                }}
              >
                {totalBookings}
              </span>
              <span
                style={{
                  display: 'inline-flex',
                  alignItems: 'center',
                  marginLeft: '12px',
                  padding: '3px 8px',
                  backgroundColor: '#dcfce7',
                  color: '#15803d',
                  borderRadius: '4px',
                  fontSize: '11px',
                  fontWeight: 700,
                }}
              >
                {activeDataset.growth}
              </span>
            </div>
          </div>
        </div>
      </div>

      {/* BOTTOM ROW: Revenue by Room Type (Left) + Top Customers (Right) */}
      <div style={{ display: 'grid', gridTemplateColumns: '1.6fr 1fr', gap: '20px' }}>
        {/* Doanh thu theo loại phòng - Donut Chart */}
        <div
          className="hms-card-interactive hms-fade-up"
          style={{
            animationDelay: '200ms',
            backgroundColor: '#ffffff',
            borderRadius: '16px',
            padding: '24px 26px',
            border: '1px solid #ebd9c8',
            boxShadow: '0 4px 20px rgba(72, 46, 36, 0.04)',
          }}
        >
          <h3
            style={{
              fontSize: '15px',
              fontWeight: 700,
              color: '#362118',
              margin: '0 0 20px',
            }}
          >
            Doanh thu theo loại phòng
          </h3>

          <div style={{ display: 'flex', alignItems: 'center', gap: '36px' }}>
            {/* Donut Chart SVG */}
            <div style={{ position: 'relative', width: '130px', height: '130px' }}>
              <svg width="130" height="130" viewBox="0 0 100 100">
                {/* Standard: 45% (0 to 162 deg) */}
                <circle
                  cx="50"
                  cy="50"
                  r="35"
                  fill="transparent"
                  stroke="#b48450"
                  strokeWidth="20"
                  strokeDasharray="99 121"
                  strokeDashoffset="0"
                  transform="rotate(-90 50 50)"
                />
                {/* Deluxe: 35% (162 to 288 deg) */}
                <circle
                  cx="50"
                  cy="50"
                  r="35"
                  fill="transparent"
                  stroke="#8c673d"
                  strokeWidth="20"
                  strokeDasharray="77 143"
                  strokeDashoffset="-99"
                  transform="rotate(-90 50 50)"
                />
                {/* Suite: 20% (288 to 360 deg) */}
                <circle
                  cx="50"
                  cy="50"
                  r="35"
                  fill="transparent"
                  stroke="#2d6a4f"
                  strokeWidth="20"
                  strokeDasharray="44 176"
                  strokeDashoffset="-176"
                  transform="rotate(-90 50 50)"
                />
              </svg>
            </div>

            {/* Legend */}
            <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: '10px' }}>
                <span style={{ width: '10px', height: '10px', borderRadius: '50%', backgroundColor: '#b48450' }} />
                <span style={{ fontSize: '13.5px', color: '#482e24', width: '80px' }}>Standard</span>
                <span style={{ fontSize: '13.5px', fontWeight: 700, color: '#362118' }}>45%</span>
              </div>

              <div style={{ display: 'flex', alignItems: 'center', gap: '10px' }}>
                <span style={{ width: '10px', height: '10px', borderRadius: '50%', backgroundColor: '#8c673d' }} />
                <span style={{ fontSize: '13.5px', color: '#482e24', width: '80px' }}>Deluxe</span>
                <span style={{ fontSize: '13.5px', fontWeight: 700, color: '#362118' }}>35%</span>
              </div>

              <div style={{ display: 'flex', alignItems: 'center', gap: '10px' }}>
                <span style={{ width: '10px', height: '10px', borderRadius: '50%', backgroundColor: '#2d6a4f' }} />
                <span style={{ fontSize: '13.5px', color: '#482e24', width: '80px' }}>Suite</span>
                <span style={{ fontSize: '13.5px', fontWeight: 700, color: '#362118' }}>20%</span>
              </div>
            </div>
          </div>
        </div>

        {/* Top Khách hàng */}
        <div
          className="hms-card-interactive hms-fade-up"
          style={{
            animationDelay: '260ms',
            backgroundColor: '#ffffff',
            borderRadius: '16px',
            padding: '24px 26px',
            border: '1px solid #ebd9c8',
            boxShadow: '0 4px 20px rgba(72, 46, 36, 0.04)',
          }}
        >
          <h3
            style={{
              fontSize: '15px',
              fontWeight: 700,
              color: '#362118',
              margin: '0 0 20px',
            }}
          >
            Top khách hàng
          </h3>

          <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
            {TOP_CUSTOMERS.map((cust, cIdx) => (
              <div
                key={cust.rank}
                className="hms-row-animate"
                style={{
                  animationDelay: `${280 + cIdx * 60}ms`,
                  display: 'flex',
                  justifyContent: 'space-between',
                  alignItems: 'center',
                }}
              >
                <div style={{ fontSize: '14px', color: '#362118', fontWeight: 500 }}>
                  <span style={{ color: '#8c7e74', marginRight: '6px' }}>{cust.rank}.</span>
                  {cust.name}
                </div>
                <div style={{ fontSize: '14px', fontWeight: 700, color: '#362118' }}>
                  {cust.spent.toLocaleString('vi-VN')}
                </div>
              </div>
            ))}
          </div>
        </div>
      </div>
    </div>
  );
};
