import { useId, useState, type ReactNode } from 'react';
import { formatIsoToDisplayVN } from '../../../components/common/CalendarPicker';
import { formatCurrencyVND } from '../../../utils/formatters';
import type { DailyRevenueReport, RoomStatusReport } from '../../../types/report.types';

export function OverviewRevenueChart({ dates, daily }: { dates: string[]; daily: DailyRevenueReport[] }) {
  const gradientId = useId();
  const [hovered, setHovered] = useState<string | null>(null);
  const byDate = new Map(daily.map(({ date, revenue }) => [date, revenue]));
  const values = dates.map((date) => byDate.get(date) ?? 0);
  const extent = Math.max(1000, ...values.map(Math.abs));
  const unit = 10 ** Math.floor(Math.log10(extent / 4));
  const step = Math.ceil(extent / 4 / unit) * unit;
  const lower = Math.floor(Math.min(0, ...values) / step) * step;
  const upper = Math.max(lower + 4 * step, Math.ceil(Math.max(0, ...values) / step) * step);
  const toY = (value: number) => 157 - (value - lower) / (upper - lower) * 129;
  const ticks = Array.from({ length: Math.round((upper - lower) / step) + 1 }, (_, index) => lower + index * step);
  const formatMillions = (value: number) => (value / 1_000_000).toLocaleString('vi-VN', { maximumFractionDigits: 6 });
  const points = dates.map((date, index) => ({
    date,
    revenue: values[index],
    x: 49 + index * 59,
    y: toY(values[index]),
  }));
  const first = points[0];
  const last = points[points.length - 1];
  if (!first || !last) return null;

  const line = points.slice(1).reduce((path, point, index) => {
    const previous = points[index];
    const middle = (point.x + previous.x) / 2;
    return `${path} C ${middle} ${previous.y}, ${middle} ${point.y}, ${point.x} ${point.y}`;
  }, `M ${first.x} ${first.y}`);
  const baseline = toY(0);

  return (
    <svg viewBox="0 0 430 182" className="hms-overview-line-chart" role="img" aria-label="Biểu đồ doanh thu 7 ngày">
      <desc>{points.map(({ date, revenue }) => `${formatIsoToDisplayVN(date)} ${formatCurrencyVND(revenue)}`).join(', ')}</desc>
      <defs>
        <linearGradient id={gradientId} x2="0" y2="1">
          <stop offset="0%" stopColor="#95785c" stopOpacity="0.24" />
          <stop offset="100%" stopColor="#95785c" stopOpacity="0.03" />
        </linearGradient>
      </defs>
      {ticks.map((tick) => (
        <g key={tick}>
          <text x="0" y={toY(tick) + 3} fill="#8c7a6b" fontSize="10">{formatMillions(tick)}tr</text>
          <line x1="42" x2="420" y1={toY(tick)} y2={toY(tick)} stroke="#ede8de" />
        </g>
      ))}
      <path d={`${line} L ${last.x} ${baseline} L ${first.x} ${baseline} Z`} fill={`url(#${gradientId})`} className="hms-fade-in" style={{ animationDelay: '350ms' }} />
      <path d={line} pathLength="620" className="hms-line-draw" fill="none" stroke="#95785c" strokeWidth="2.5" strokeLinecap="round" />
      {points.map(({ date, revenue, x, y }, index) => (
        <g key={date}>
          <circle cx={x} cy={y} r={hovered === date ? 6.5 : 4.5} fill="#fff" stroke="#95785c" strokeWidth="2.5"
            className="hms-dot-pop" style={{ animationDelay: `${220 + index * 95}ms` }}
            tabIndex={0} aria-label={`${formatIsoToDisplayVN(date)} · ${formatCurrencyVND(revenue)}`}
            onMouseEnter={() => setHovered(date)} onMouseLeave={() => setHovered(null)}
            onFocus={() => setHovered(date)} onBlur={() => setHovered(null)}>
            <title>{`${formatIsoToDisplayVN(date)} · ${formatCurrencyVND(revenue)}`}</title>
          </circle>
          <text x={x} y="174" textAnchor="middle" fill="#73675e" fontSize="11">{formatIsoToDisplayVN(date).slice(0, 5)}</text>
          {hovered === date && (
            <g pointerEvents="none" aria-hidden="true">
              <rect x={x - 29} y={y - 28} width="58" height="20" rx="4" fill="#482e24" />
              <text x={x} y={y - 14} textAnchor="middle" fill="#fff" fontSize="10">{formatMillions(revenue)} tr</text>
            </g>
          )}
        </g>
      ))}
    </svg>
  );
}

const roomSegments = [
  { key: 'available', label: 'Phòng trống', color: '#0f8247' },
  { key: 'occupied', label: 'Phòng đang sử dụng', color: '#ffd8a8' },
  { key: 'outOfService', label: 'Phòng đang bảo trì', color: '#d8d8d8' },
  { key: 'reserved', label: 'Phòng đã giữ', color: '#a8c4d5' },
  { key: 'cleaning', label: 'Phòng đang dọn', color: '#c9afd9' },
] as const;

export function OverviewRoomChart({ rooms, total }: { rooms: RoomStatusReport; total: ReactNode }) {
  const [hovered, setHovered] = useState<typeof roomSegments[number] | null>(null);
  const length = 2 * Math.PI * 56;
  let offset = 0;
  const legend = roomSegments.filter(({ key }, index) => index < 3 || rooms[key] > 0);
  return (
    <div className="hms-overview-room-chart">
      <div className="hms-overview-donut">
        <svg viewBox="0 0 160 160" aria-hidden="true" focusable="false">
          <circle cx="80" cy="80" r="56" fill="none" stroke="#f5efe6" strokeWidth="22" />
          {legend.map((segment, index) => {
            const { key, color } = segment;
            if (!rooms[key] || !rooms.total) return null;
            const arc = rooms[key] / rooms.total * length;
            const start = offset;
            offset += arc;
            const rounded = arc >= 48 && rooms[key] < rooms.total;
            // Reserve space for both round caps, including the wider stroke on hover.
            const gap = rooms[key] === rooms.total ? 0 : rounded ? 28 : Math.min(3, arc / 3);
            return (
              <circle key={key} className={`hms-donut-sweep ${key === 'available' ? 'hms-donut-green' : 'hms-donut-amber'}`}
                cx="80" cy="80" r="56" fill="none" transform="rotate(-90 80 80)"
                stroke={color} strokeWidth={hovered?.key === key ? 25 : 22} strokeLinecap={rounded ? 'round' : 'butt'}
                strokeDasharray={`${arc - gap} ${length - arc + gap}`} strokeDashoffset={-start - gap / 2}
                style={{ animationDelay: `${150 + index * 80}ms`, opacity: hovered && hovered.key !== key ? 0.55 : 1 }}
                onMouseEnter={() => setHovered(segment)} onMouseLeave={() => setHovered(null)}
              />
            );
          })}
        </svg>
        <div className="hms-overview-donut-center">
          <strong>
            <span hidden={hovered !== null}>{total}</span>
            {hovered && <span>{rooms[hovered.key].toLocaleString('vi-VN')}</span>}
          </strong>
          <small>{hovered?.label ?? 'Tổng phòng'}</small>
        </div>
      </div>
      <ul className="hms-overview-room-legend">
        {legend.map((segment) => (
          <li key={segment.key} onMouseEnter={() => setHovered(segment)} onMouseLeave={() => setHovered(null)}>
            <span className="hms-overview-legend-dot" style={{ background: segment.color }} />
            <span>{segment.label}: <b>{rooms[segment.key].toLocaleString('vi-VN')}</b></span>
          </li>
        ))}
      </ul>
    </div>
  );
}
