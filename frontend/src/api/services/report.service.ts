import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { mockReports } from '../../mocks/mockReports';
import type { BookingReport, ReportPeriod, RevenueReport, RoomStatusReport, TodayOperationsReport } from '../../types/report.types';

export const reportQueryKeys = {
  roomStatus: ['reports', 'room-status'] as const,
  today: ['reports', 'today-operations'] as const,
  bookings: (period: ReportPeriod) => ['reports', 'bookings', period] as const,
  revenue: (period: ReportPeriod) => ['reports', 'revenue', period] as const,
};

export const reportService = {
  getRoomStatus: async (): Promise<RoomStatusReport> => isMock
    ? mockReports.roomStatus()
    : (await axiosClient.get<RoomStatusReport>('/reports/room-status')).data,
  getTodayOperations: async (): Promise<TodayOperationsReport> => isMock
    ? mockReports.today()
    : (await axiosClient.get<TodayOperationsReport>('/reports/today-operations')).data,
  getBookingReport: async (period: ReportPeriod): Promise<BookingReport> => isMock
    ? mockReports.bookings(period)
    : (await axiosClient.get<BookingReport>('/reports/bookings', { params: period })).data,
  getRevenueReport: async (period: ReportPeriod): Promise<RevenueReport> => isMock
    ? mockReports.revenue(period)
    : (await axiosClient.get<RevenueReport>('/reports/revenue', { params: period })).data,
};
