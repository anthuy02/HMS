import { useEffect, useRef, useState } from 'react';
import type { CSSProperties } from 'react';
import './RoomRevenueDonut.css';

const ROOM_REVENUE = [
  { label: 'Standard', share: 45, color: '#b48450' },
  { label: 'Deluxe', share: 35, color: '#8c673d' },
  { label: 'Suite', share: 20, color: '#2d6a4f' },
];

const segments = ROOM_REVENUE.map((room, index) => ({
  ...room,
  offset: ROOM_REVENUE.slice(0, index).reduce((sum, previous) => sum + previous.share, 0),
}));

export function RoomRevenueDonut() {
  const chartRef = useRef<SVGSVGElement>(null);
  const [inView, setInView] = useState(false);
  const [hoveredRoom, setHoveredRoom] = useState<string | null>(null);

  useEffect(() => {
    const chart = chartRef.current;
    if (!chart || typeof IntersectionObserver === 'undefined') {
      setInView(true);
      return;
    }

    const observer = new IntersectionObserver(([entry]) => {
      if (!entry.isIntersecting) return;
      setInView(true);
      observer.disconnect();
    }, { threshold: 0.35 });
    observer.observe(chart);
    return () => observer.disconnect();
  }, []);

  return (
    <div className="hms-room-revenue">
      <svg
        ref={chartRef}
        width="130"
        height="130"
        viewBox="0 0 100 100"
        aria-hidden="true"
        className="hms-room-revenue-chart"
        data-in-view={inView}
      >
        <g fill="none" strokeWidth="20">
          <circle cx="50" cy="50" r="35" stroke="#f2ece3" />
          <g transform="rotate(-90 50 50)">
            {segments.map(({ label, share, color, offset }, index) => (
              <circle
                key={label}
                cx="50"
                cy="50"
                r="35"
                pathLength="100"
                stroke={color}
                strokeWidth={hoveredRoom === label ? 24 : 20}
                strokeDasharray={`${share} 100`}
                strokeDashoffset={-offset}
                className={inView ? 'hms-room-revenue-segment hms-donut-sweep' : 'hms-room-revenue-segment'}
                style={{
                  '--hms-donut-delay': `${150 + index * 200}ms`,
                  '--hms-donut-duration': index === 0 ? '850ms' : '750ms',
                  opacity: hoveredRoom && hoveredRoom !== label ? 0.55 : 1,
                } as CSSProperties}
                onPointerEnter={() => setHoveredRoom(label)}
                onPointerLeave={() => setHoveredRoom(null)}
              />
            ))}
          </g>
        </g>
      </svg>

      <ul className="hms-room-revenue-legend">
        {ROOM_REVENUE.map(({ label, share, color }) => (
          <li
            key={label}
            data-highlighted={hoveredRoom === label}
            onPointerEnter={() => setHoveredRoom(label)}
            onPointerLeave={() => setHoveredRoom(null)}
          >
            <span className="hms-room-revenue-dot" style={{ backgroundColor: color }} aria-hidden="true" />
            <span>{label}</span>
            <strong>{share}%</strong>
          </li>
        ))}
      </ul>
    </div>
  );
}
