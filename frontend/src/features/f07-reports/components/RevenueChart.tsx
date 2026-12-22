import { formatIsoToDisplayVN } from '../../../components/common/CalendarPicker';
import { formatCurrencyVND } from '../../../utils/formatters';
import type { DailyRevenueReport } from '../../../types/report.types';

export function RevenueChart({ daily }: { daily: DailyRevenueReport[] }) {
  const maxRevenue = Math.max(0, ...daily.map((day) => day.revenue));

  return (
    <section className="hms-report-panel hms-card-interactive hms-fade-up" aria-labelledby="daily-revenue-heading" style={{ animationDelay: '120ms' }}>
      <h2 id="daily-revenue-heading">Doanh thu theo ngày</h2>
      {!maxRevenue ? <p className="hms-report-message">Kỳ này chưa ghi nhận doanh thu.</p> : (
        <div className="hms-report-chart-scroll" tabIndex={0} role="region" aria-label="Biểu đồ doanh thu theo ngày">
          <div className="hms-report-chart">
            {daily.map(({ date, revenue }, index) => (
              <div key={date} className="hms-report-chart-day" title={`${formatIsoToDisplayVN(date)}: ${formatCurrencyVND(revenue)}`}>
                <div className="hms-report-chart-track">
                  <div className="hms-report-chart-bar hms-bar-grow" style={{
                    height: `${revenue / maxRevenue * 100}%`,
                    animationDelay: `${140 + Math.min(index, 8) * 30}ms`,
                  }} />
                </div>
                <span>{formatIsoToDisplayVN(date).slice(0, 5)}</span>
              </div>
            ))}
          </div>
        </div>
      )}
    </section>
  );
}
