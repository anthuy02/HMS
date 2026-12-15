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
interface BackendRoom { id: string; roomNumber: string; floor: number; roomTypeId: string; status: string }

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
   * Backend trả tồn phòng theo LOẠI phòng (AvailabilityResponse), không trả danh sách phòng. Ở chế độ API thật,
   * ghép: /room-types (sức chứa, giá) + /rooms (phòng cụ thể) + /reservations/check-availability cho từng loại,
   * rồi chỉ giữ các phòng thuộc loại còn chỗ, đủ sức chứa. Giữ nguyên chữ ký Promise<Room[]> cho component.
   */
  checkAvailability: async (query: AvailabilityQuery): Promise<Room[]> => {
    if (isMock) return mockHandlers.checkAvailability(query);
    const guestCount = query.guestCount ?? 1;
    const [typesRes, roomsRes] = await Promise.all([
      axiosClient.get<BackendRoomType[]>('/room-types'),
      axiosClient.get<BackendRoom[]>('/rooms'),
    ]);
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
    const openTypes = new Map(
      types.filter((_, i) => availability[i].availableCount > 0).map((t) => [t.id, t] as const),
    );
    return roomsRes.data
      .filter((r) => openTypes.has(r.roomTypeId) && r.status !== 'OUT_OF_SERVICE')
      .map((r) => {
        const t = openTypes.get(r.roomTypeId)!;
        return {
          id: r.id,
          roomNumber: r.roomNumber,
          floor: r.floor,
          type: t.name as Room['type'],
          pricePerNight: t.baseNightlyRate,
          maxCapacity: t.maxCapacity,
          status: r.status as Room['status'],
        };
      });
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
