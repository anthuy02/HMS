import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { getIdempotencyHeaders } from '../idempotencyHelper';
import { mockHandlers } from '../../mocks/mockHandlers';
import { Invoice } from '../../types/billing.types';

export interface CheckInResult {
  roomId: string;
  roomNumber: string;
}

export type InterimBalance = Pick<Invoice, 'totalAmount' | 'depositPaid' | 'amountDue'>;

export interface CheckOutResult {
  invoiceId?: string;
  invoiceNumber: string;
}

export const stayService = {
  checkIn: async (reservationId: string, roomId: string, idempotencyKey: string): Promise<CheckInResult> => {
    if (isMock) {
      const { room } = await mockHandlers.checkIn(reservationId, roomId);
      return { roomId: room.id, roomNumber: room.roomNumber };
    }
    const res = await axiosClient.post<CheckInResult>(
      `/reservations/${reservationId}/check-in`,
      { roomId },
      { headers: getIdempotencyHeaders(idempotencyKey) }
    );
    return res.data;
  },

  getInterimBalance: async (reservationId: string): Promise<InterimBalance | null> => {
    if (isMock) return mockHandlers.getInterimBalance(reservationId);
    const { data } = await axiosClient.get<InterimBalance | null>(`/reservations/${reservationId}/interim-balance`);
    // Bản xem trước theo BR-87 cần đủ tổng tiền, cọc và số dư từ máy chủ.
    if (!data || !Number.isFinite(data.totalAmount) || !Number.isFinite(data.depositPaid) || !Number.isFinite(data.amountDue)) {
      return null;
    }
    return data;
  },

  checkOut: async (
    reservationId: string,
    actualCheckoutTime?: string,
    idempotencyKey?: string
  ): Promise<CheckOutResult> => {
    if (isMock) {
      const { invoice } = await mockHandlers.checkOut(reservationId, actualCheckoutTime);
      return { invoiceId: invoice.id, invoiceNumber: invoice.invoiceNumber };
    }
    const res = await axiosClient.post<CheckOutResult>(
      `/reservations/${reservationId}/check-out`,
      { actualCheckoutTime },
      { headers: getIdempotencyHeaders(idempotencyKey) }
    );
    return res.data;
  },
};
