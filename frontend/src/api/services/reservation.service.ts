import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { getIdempotencyHeaders } from '../idempotencyHelper';
import { mockHandlers } from '../../mocks/mockHandlers';
import { Reservation, AvailabilityQuery, RoomTypeAvailability } from '../../types/reservation.types';

type ReservationResponse = Omit<Reservation, 'guestInfo' | 'roomType'> & {
  guestName: string;
  guestPhone: string;
  guestEmail?: string;
  roomTypeName: string;
};

// Hợp đồng backend (docs/api-contract/openapi.yaml)
interface AvailabilityResponse {
  roomTypeId: string;
  checkIn: string;
  checkOut: string;
  totalRooms: number;
  bookedRooms: number;
  availableCount: number;
  status: 'AVAILABLE' | 'FULL';
}
interface BackendRoomType { id: string; name: string; maxCapacity: number; baseNightlyRate: number }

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

  /**
   * Backend trả tồn theo HẠNG phòng (số suất còn lại, tính theo đỉnh đồng thời), không biết phòng cụ thể nào trống
   * trong kỳ đã chọn. Vì vậy hàm này trả số suất theo hạng, không liệt kê từng phòng: danh sách phòng của hạng
   * có thể gồm cả phòng đang OCCUPIED/RESERVED nên không được hiển thị như phòng trống. Việc gán phòng cụ thể
   * làm ở bước pre-assign.
   */
  checkAvailability: async (query: AvailabilityQuery): Promise<RoomTypeAvailability[]> => {
    if (isMock) {
      const rooms = await mockHandlers.checkAvailability(query);
      const byType = new Map<string, RoomTypeAvailability>();
      for (const r of rooms) {
        const cur = byType.get(r.type);
        if (cur) cur.availableCount += 1;
        else byType.set(r.type, { roomTypeId: r.type, name: r.type, maxCapacity: r.maxCapacity, baseNightlyRate: r.pricePerNight, availableCount: 1 });
      }
      return [...byType.values()];
    }
    const guestCount = query.guestCount ?? 1;
    const typesRes = await axiosClient.get<BackendRoomType[]>('/room-types');
    const types = typesRes.data.filter((t) => t.maxCapacity >= guestCount && (!query.roomType || t.name === query.roomType));
    const availability = await Promise.all(
      types.map((t) =>
        axiosClient
          .get<AvailabilityResponse>('/reservations/check-availability', {
            params: { roomTypeId: t.id, checkIn: query.checkInDate, checkOut: query.checkOutDate },
          })
          .then((r) => r.data),
      ),
    );
    return types
      .map((t, i) => ({
        roomTypeId: t.id,
        name: t.name,
        maxCapacity: t.maxCapacity,
        baseNightlyRate: t.baseNightlyRate,
        availableCount: availability[i].availableCount,
      }))
      .filter((t) => t.availableCount > 0);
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
    throw new Error('Hủy đơn chưa khả dụng trên hệ thống. Vui lòng liên hệ quản lý.');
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
