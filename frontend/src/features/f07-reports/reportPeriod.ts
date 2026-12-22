import type { ReportPeriod } from '../../types/report.types';

const DAY_MS = 86_400_000;
const MAX_DAYS = 366;
export type PeriodPreset = 'TODAY' | 'WEEK' | 'MONTH';

const asUTC = (iso: string) => new Date(`${iso}T00:00:00Z`);
const asISO = (date: Date) => date.toISOString().slice(0, 10);

export function getRecentDates(today: string): string[] {
  const end = asUTC(today).getTime();
  return Array.from({ length: 7 }, (_, index) => asISO(new Date(end - (6 - index) * DAY_MS)));
}

export function getPresetPeriods(today: string): Record<PeriodPreset, ReportPeriod> {
  const monday = asUTC(today);
  monday.setUTCDate(monday.getUTCDate() - (monday.getUTCDay() + 6) % 7);
  const sunday = new Date(monday.getTime() + 6 * DAY_MS);
  const first = asUTC(`${today.slice(0, 7)}-01`);
  const last = new Date(first);
  last.setUTCMonth(last.getUTCMonth() + 1, 0);

  return {
    TODAY: { from: today, to: today },
    WEEK: { from: asISO(monday), to: asISO(sunday) },
    MONTH: { from: asISO(first), to: asISO(last) },
  };
}

export function isValidReportPeriod({ from, to }: ReportPeriod): boolean {
  const validDate = (value: string) => {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
    const date = asUTC(value);
    return Number.isFinite(date.getTime()) && asISO(date) === value;
  };
  return validDate(from) && validDate(to) && from <= to &&
    (asUTC(to).getTime() - asUTC(from).getTime()) / DAY_MS + 1 <= MAX_DAYS;
}
