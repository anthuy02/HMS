import type {
  BookingReport,
  DailyBookingReport,
  DailyRevenueReport,
  ReportPeriod,
  RevenueReport,
  RoomStatusReport,
  TodayOperationsReport,
} from '../types/report.types';
import { businessDateISO } from '../utils/businessDate';
import { mockDb } from './mockDb';

function eventDate(timestamp?: string): string {
  if (!timestamp) return '';
  if (/^\d{4}-\d{2}-\d{2}$/.test(timestamp)) return timestamp;
  const date = new Date(timestamp);
  return Number.isFinite(date.getTime()) ? businessDateISO(date) : '';
}

function reportDays<T>(period: ReportPeriod, initial: (date: string) => T): Map<string, T> {
  const days = new Map<string, T>();
  const date = new Date(`${period.from}T00:00:00Z`);
  const end = new Date(`${period.to}T00:00:00Z`);
  for (; date <= end; date.setUTCDate(date.getUTCDate() + 1)) {
    const iso = date.toISOString().slice(0, 10);
    days.set(iso, initial(iso));
  }
  return days;
}

function mockRoomStatus(): RoomStatusReport {
  const rooms = mockDb.getRooms();
  const counts = { available: 0, reserved: 0, occupied: 0, cleaning: 0, outOfService: 0, total: rooms.length };
  const keys = { AVAILABLE: 'available', RESERVED: 'reserved', OCCUPIED: 'occupied', CLEANING: 'cleaning', OUT_OF_SERVICE: 'outOfService' } as const;
  for (const room of rooms) counts[keys[room.status]]++;
  return counts;
}

export const mockReports = {
  roomStatus: mockRoomStatus,

  today(): TodayOperationsReport {
    const date = businessDateISO();
    const reservations = mockDb.getReservations();
    const scheduled = reservations.filter(({ status }) => status !== 'CANCELLED' && status !== 'NO_SHOW');
    return {
      date,
      expectedCheckIn: scheduled.filter((r) => r.checkInDate === date).length,
      expectedCheckOut: scheduled.filter((r) => r.checkOutDate === date).length,
      cancelledToday: reservations.filter((r) => r.status === 'CANCELLED' && eventDate(r.cancelledAt) === date).length,
    };
  },

  bookings(period: ReportPeriod): BookingReport {
    const days = reportDays<DailyBookingReport>(period, (date) => ({ date, bookings: 0, cancellations: 0, noShows: 0 }));
    for (const reservation of mockDb.getReservations()) {
      const created = days.get(eventDate(reservation.createdAt));
      const cancelled = days.get(eventDate(reservation.cancelledAt));
      const noShow = days.get(eventDate(reservation.noShowAt));
      if (created) created.bookings++;
      if (cancelled && reservation.status === 'CANCELLED') cancelled.cancellations++;
      if (noShow && reservation.status === 'NO_SHOW') noShow.noShows++;
    }
    const daily = [...days.values()];
    const bookings = daily.reduce((sum, day) => sum + day.bookings, 0);
    const cancellations = daily.reduce((sum, day) => sum + day.cancellations, 0);
    const noShows = daily.reduce((sum, day) => sum + day.noShows, 0);
    return { ...period, bookings, cancellations, noShows, cancellationRate: bookings ? Math.round(cancellations * 1000 / bookings) / 10 : 0, daily };
  },

  revenue(period: ReportPeriod): RevenueReport {
    const days = reportDays<DailyRevenueReport>(period, (date) => ({ date, revenue: 0, refunds: 0, forfeitedDeposits: 0 }));
    const reservations = mockDb.getReservations();
    const reservationsById = new Map(reservations.map((r) => [r.id, r]));
    const recordedDepositRefunds = new Set<string>();

    for (const invoice of mockDb.getInvoices()) {
      if (invoice.status === 'ISSUED') {
        const day = days.get(eventDate(reservationsById.get(invoice.reservationId)?.actualCheckOutTime ?? invoice.checkOutDate));
        if (day) day.revenue += invoice.totalAmount;
      }
      for (const payment of invoice.payments ?? []) {
        if (payment.status !== 'SUCCEEDED') continue;
        if (payment.type === 'DEPOSIT_REFUND') recordedDepositRefunds.add(invoice.reservationId);
        if (payment.type !== 'DEPOSIT_REFUND' && payment.type !== 'CHECKOUT_REFUND') continue;
        const day = days.get(eventDate(payment.transactionDate));
        if (day) day.refunds += payment.amount;
      }
    }

    for (const reservation of reservations) {
      if (reservation.status === 'CANCELLED') {
        const day = days.get(eventDate(reservation.cancelledAt));
        if (!day) continue;
        const refund = reservation.depositRefunded ?? 0;
        // Legacy mock cancellations hold gross paid deposit and a separate refund amount.
        if (!recordedDepositRefunds.has(reservation.id)) day.refunds += refund;
        if (reservation.depositForfeited ?? true) day.forfeitedDeposits += Math.max(0, reservation.depositPaid - refund);
      } else if (reservation.status === 'NO_SHOW' && (reservation.depositForfeited ?? true)) {
        const day = days.get(eventDate(reservation.noShowAt));
        if (day) day.forfeitedDeposits += reservation.depositPaid;
      }
    }

    const daily = [...days.values()];
    const { occupied, total } = mockRoomStatus();
    return {
      ...period,
      totalRevenue: daily.reduce((sum, day) => sum + day.revenue, 0),
      totalRefunds: daily.reduce((sum, day) => sum + day.refunds, 0),
      totalForfeitedDeposits: daily.reduce((sum, day) => sum + day.forfeitedDeposits, 0),
      occupancyRate: total ? Math.round(occupied * 1000 / total) / 10 : 0,
      daily,
    };
  },
};
