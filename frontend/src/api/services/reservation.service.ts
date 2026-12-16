import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { getIdempotencyHeaders } from '../idempotencyHelper';
import { mockHandlers } from '../../mocks/mockHandlers';
import { Reservation, AvailabilityQuery } from '../../types/reservation.types';
import { Room } from '../../types/room.types';

type ReservationResponse = Omit<Reservation, 'guestInfo' | 'roomType'> & {
  guestName: string;
  guestPhone: string;
  guestEmail?: string;
  roomTypeName: string;
};

export const reservationService = {
  getReservations: async (): Promise<Reservation[]> => {
    if (isMock) return mockHandlers.getReservations();
    const { data } = await axiosClient.get<ReservationResponse[]>('/reservations');
    return data.map(({ guestName, guestPhone, guestEmail, roomTypeName, ...reservation }) => ({
      ...reservation,
      reservationCode: reservation.reservationCode || reservation.id,
      guestInfo: { fullName: guestName, phone: guestPhone, email: guestEmail },
      roomType: roomTypeName,
    }));
  },

  checkAvailability: async (query: AvailabilityQuery): Promise<Room[]> => {
    if (isMock) return mockHandlers.checkAvailability(query);
    const res = await axiosClient.get<Room[]>('/reservations/check-availability', { params: query });
    return res.data;
  },

  createReservation: async (
    data: Parameters<typeof mockHandlers.createReservation>[0] & { roomTypeId?: string },
    idempotencyKey?: string,
  ) => {
    if (isMock) return mockHandlers.createReservation(data);
    if (data.bookingType === 'HOURLY' || data.vipGuest || data.snapVoucherCode ||
        (data.adultCount ?? 1) !== 1 || (data.child6to11Count ?? 0) > 0 || (data.childUnder6Count ?? 0) > 0) {
      throw new Error('Hệ thống chưa hỗ trợ lưu đầy đủ thông tin thuê giờ, VIP, voucher hoặc số khách.');
    }
    const { roomTypeId, guestInfo, bookingType, checkInDate, checkOutDate } = data;
    if (!roomTypeId) throw new Error('Vui lòng chọn hạng phòng có trong danh mục.');
    const res = await axiosClient.post<ReservationResponse>('/reservations', {
      roomTypeId, bookingType, checkInDate, checkOutDate,
      guestName: guestInfo.fullName,
      guestPhone: guestInfo.phone,
      guestEmail: guestInfo.email,
    }, { headers: getIdempotencyHeaders(idempotencyKey) });
    return res.data;
  },

  rescheduleReservation: async (id: string, newCheckIn: string, newCheckOut: string, idempotencyKey?: string) => {
    if (isMock) return mockHandlers.rescheduleReservation(id, newCheckIn, newCheckOut);
    throw new Error('Chức năng đổi lịch chưa được hỗ trợ trên hệ thống.');
  },

  cancelReservation: async (id: string, idempotencyKey?: string) => {
    if (isMock) return mockHandlers.cancelReservation(id);
    const { data } = await axiosClient.post<{ refundPercent: number; refundAmount: number }>(
      `/reservations/${id}/cancel`, null, { headers: getIdempotencyHeaders(idempotencyKey) });
    return { ...data, refundPercentLabel: `${data.refundPercent}%` };
  },

  updateGuestProfile: async (id: string, guestInfo: { fullName: string; phone: string; email?: string }): Promise<Reservation> => {
    if (isMock) return mockHandlers.updateGuestProfile(id, guestInfo);
    const res = await axiosClient.put<Reservation>(`/reservations/${id}/guest`, guestInfo);
    return res.data;
  },

  updateReservation: async (id: string, data: any): Promise<Reservation> => {
    if (isMock) return mockHandlers.updateReservation(id, data);
    const res = await axiosClient.put<Reservation>(`/reservations/${id}/guest`, data.guestInfo);
    return res.data;
  },

  preAssignRoom: async (id: string, roomId: string): Promise<Reservation> => {
    if (isMock) return mockHandlers.preAssignRoom(id, roomId);
    const res = await axiosClient.post<Reservation>(`/reservations/${id}/pre-assign`, { roomId });
    return res.data;
  },
};
