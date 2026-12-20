export interface ReportPeriod {
  from: string;
  to: string;
}

export interface RoomStatusReport {
  available: number;
  reserved: number;
  occupied: number;
  cleaning: number;
  outOfService: number;
  total: number;
}

export interface TodayOperationsReport {
  date: string;
  expectedCheckIn: number;
  expectedCheckOut: number;
  cancelledToday: number;
}

export interface DailyBookingReport {
  date: string;
  bookings: number;
  cancellations: number;
  noShows: number;
}

export interface BookingReport extends ReportPeriod, Omit<DailyBookingReport, 'date'> {
  cancellationRate: number;
  daily: DailyBookingReport[];
}

export interface DailyRevenueReport {
  date: string;
  revenue: number;
  refunds: number;
  forfeitedDeposits: number;
}

export interface RevenueReport extends ReportPeriod {
  totalRevenue: number;
  totalRefunds: number;
  totalForfeitedDeposits: number;
  occupancyRate: number;
  daily: DailyRevenueReport[];
}
