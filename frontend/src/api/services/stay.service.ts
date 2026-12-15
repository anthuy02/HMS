import { axiosClient } from '../axiosClient';
import { mockHandlers } from '../../mocks/mockHandlers';
import { Reservation } from '../../types/reservation.types';
import { Room } from '../../types/room.types';
import { Invoice } from '../../types/billing.types';

const isMock = import.meta.env.VITE_USE_MOCK !== 'false';

export interface CheckOutResult {
  invoiceId?: string;
  invoiceNumber: string;
}

export const stayService = {
  checkIn: async (reservationId: string, assignedRoomId?: string): Promise<{ reservation: Reservation; room: Room }> => {
    if (isMock) return mockHandlers.checkIn(reservationId, assignedRoomId);
    const res = await axiosClient.post<{ reservation: Reservation; room: Room }>(`/reservations/${reservationId}/check-in`, { roomId: assignedRoomId });
    return res.data;
  },

  getInterimBalance: async (reservationId: string): Promise<Invoice> => {
    if (isMock) return mockHandlers.getInterimBalance(reservationId);
    const res = await axiosClient.get<Invoice>(`/reservations/${reservationId}/interim-balance`);
    return res.data;
  },

  checkOut: async (
    reservationId: string,
    actualCheckoutTime?: string
  ): Promise<CheckOutResult> => {
    if (isMock) {
      const { invoice } = await mockHandlers.checkOut(reservationId, actualCheckoutTime);
      return { invoiceId: invoice.id, invoiceNumber: invoice.invoiceNumber };
    }
    const res = await axiosClient.post<CheckOutResult>(`/reservations/${reservationId}/check-out`, { actualCheckoutTime });
    return res.data;
  },
};
