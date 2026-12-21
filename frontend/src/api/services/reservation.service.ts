import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { getIdempotencyHeaders } from '../idempotencyHelper';
import { mockHandlers } from '../../mocks/mockHandlers';
import {
  Reservation,
  AvailabilityQuery,
  RoomTypeAvailability,
  CancelReservationResponse,
  RescheduleReservationInput,
  RescheduleRequestBody,
  UpdateGuestInput,
  BookingType,
  ReservationStatus,
} from '../../types/reservation.types';

interface ReservationResponse {
  id: string;
  reservationCode?: string | null;
  bookingType: BookingType;
  guestName: string;
  guestPhone: string;
  guestEmail?: string | null;
  roomTypeId?: string | null;
  roomTypeName: string;
  roomId?: string | null;
  assignedRoomId?: string | null;
  roomNumber?: string | null;
  checkInDate: string;
  checkOutDate: string;
  hourlyStartTime?: string | null;
  hourlyDurationHours?: number | null;
  adultCount?: number | null;
  child6To11Count?: number | null;
  child6to11Count?: number | null;
  childUnder6Count?: number | null;
  guestCount?: number | null;
  vipGuest?: boolean | null;
  status: ReservationStatus;
  totalPrice?: number | string | null;
  depositRequired?: number | string | null;
  depositPaid?: number | string | null;
  depositRefunded?: number | string | null;
  depositForfeited?: boolean | null;
  snapNightlyRate?: number | string | null;
  snapVoucherCode?: string | null;
  snapVoucherType?: 'PERCENT' | 'FIXED' | null;
  snapVoucherValue?: number | string | null;
  snapVoucherMaxDiscount?: number | string | null;
  snapDepositRatePercent?: number | string | null;
  snapServiceFeeRatePercent?: number | string | null;
  snapVatRatePercent?: number | string | null;
  snapVATRatePercent?: number | string | null;
  actualCheckInTime?: string | null;
  actualCheckOutTime?: string | null;
  notes?: string | null;
  createdAt?: string | null;
  cancelledAt?: string | null;
  noShowAt?: string | null;
}

interface CancelReservationApiResponse {
  reservationId: string;
  status: 'CANCELLED';
  refundAmount: number | string;
  depositPaid: number | string;
  depositForfeited: boolean;
  cancelledAt: string;
}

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

function toNumber(value: number | string | null | undefined, fallback = 0): number {
  if (typeof value === 'number') return Number.isFinite(value) ? value : fallback;
  if (typeof value === 'string' && value.trim() !== '') {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : fallback;
  }
  return fallback;
}

function toOptionalNumber(value: number | string | null | undefined): number | undefined {
  if (value === null || value === undefined || value === '') return undefined;
  const parsed = typeof value === 'number' ? value : Number(value);
  return Number.isFinite(parsed) ? parsed : undefined;
}

function mapReservationResponse(dto: ReservationResponse): Reservation {
  const assignedRoomId = dto.assignedRoomId ?? dto.roomId ?? undefined;
  const roomId = dto.roomId ?? dto.assignedRoomId ?? undefined;
  const adultCount = dto.adultCount ?? 1;
  const child6to11Count = dto.child6to11Count ?? dto.child6To11Count ?? 0;
  const childUnder6Count = dto.childUnder6Count ?? 0;

  return {
    id: dto.id,
    reservationCode: dto.reservationCode || dto.id,
    bookingType: dto.bookingType,
    roomType: dto.roomTypeName,
    roomTypeId: dto.roomTypeId ?? undefined,
    roomId,
    assignedRoomId,
    roomNumber: dto.roomNumber ?? undefined,
    guestInfo: {
      fullName: dto.guestName,
      phone: dto.guestPhone,
      email: dto.guestEmail ?? undefined,
    },
    checkInDate: dto.checkInDate,
    checkOutDate: dto.checkOutDate,
    hourlyStartTime: dto.hourlyStartTime ?? undefined,
    hourlyDurationHours: dto.hourlyDurationHours ?? undefined,
    adultCount,
    child6to11Count,
    childUnder6Count,
    guestCount: dto.guestCount ?? (adultCount + child6to11Count),
    vipGuest: dto.vipGuest ?? undefined,
    status: dto.status,
    snapNightlyRate: toNumber(dto.snapNightlyRate),
    snapVoucherCode: dto.snapVoucherCode ?? undefined,
    snapVoucherType: dto.snapVoucherType ?? undefined,
    snapVoucherValue: toOptionalNumber(dto.snapVoucherValue),
    snapVoucherMaxDiscount: toOptionalNumber(dto.snapVoucherMaxDiscount),
    snapDepositRatePercent: toNumber(dto.snapDepositRatePercent),
    snapServiceFeeRatePercent: toNumber(dto.snapServiceFeeRatePercent),
    snapVATRatePercent: toNumber(dto.snapVatRatePercent ?? dto.snapVATRatePercent),
    depositRequired: toNumber(dto.depositRequired),
    depositPaid: toNumber(dto.depositPaid),
    depositRefunded: toOptionalNumber(dto.depositRefunded),
    depositForfeited: dto.depositForfeited ?? undefined,
    actualCheckInTime: dto.actualCheckInTime ?? undefined,
    actualCheckOutTime: dto.actualCheckOutTime ?? undefined,
    totalPrice: toOptionalNumber(dto.totalPrice),
    notes: dto.notes ?? undefined,
    createdAt: dto.createdAt ?? '',
    cancelledAt: dto.cancelledAt ?? undefined,
    noShowAt: dto.noShowAt ?? undefined,
  };
}

/**
 * Dựng body cho PUT /reservations/{id}/reschedule theo quy ước PL-01 G05:
 * - KEEP: không gửi trường voucherCode
 * - REMOVE: voucherCode = ""
 * - CUSTOM: voucherCode = mã đã trim
 * Không bao giờ gửi voucherCode: null.
 */
export function buildRescheduleBody(input: RescheduleReservationInput): RescheduleRequestBody {
  const body: RescheduleRequestBody = {
    checkInDate: input.checkInDate,
    checkOutDate: input.checkOutDate,
  };
  if (input.voucherMode === 'REMOVE') {
    body.voucherCode = '';
  } else if (input.voucherMode === 'CUSTOM') {
    body.voucherCode = (input.voucherCode ?? '').trim();
  }
  return body;
}

export const reservationService = {
  getReservations: async (): Promise<Reservation[]> => {
    if (isMock) return mockHandlers.getReservations();
    const { data } = await axiosClient.get<ReservationResponse[]>('/reservations');
    return data.map(mapReservationResponse);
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

  rescheduleReservation: async (
    id: string,
    input: RescheduleReservationInput,
    idempotencyKey?: string,
  ): Promise<Reservation> => {
    const body = buildRescheduleBody(input);
    if (isMock) return mockHandlers.rescheduleReservation(id, body, idempotencyKey);
    const { data } = await axiosClient.put<ReservationResponse>(
      `/reservations/${id}/reschedule`,
      body,
      { headers: getIdempotencyHeaders(idempotencyKey) },
    );
    return mapReservationResponse(data);
  },

  cancelReservation: async (
    id: string,
    idempotencyKey?: string,
  ): Promise<CancelReservationResponse> => {
    if (isMock) return mockHandlers.cancelReservation(id, idempotencyKey);
    const { data } = await axiosClient.post<CancelReservationApiResponse>(
      `/reservations/${id}/cancel`,
      undefined,
      { headers: getIdempotencyHeaders(idempotencyKey) },
    );
    return {
      reservationId: data.reservationId,
      status: data.status,
      refundAmount: toNumber(data.refundAmount),
      depositPaid: toNumber(data.depositPaid),
      depositForfeited: Boolean(data.depositForfeited),
      cancelledAt: data.cancelledAt,
    };
  },

  updateGuest: async (id: string, input: UpdateGuestInput): Promise<Reservation> => {
    const payload: UpdateGuestInput = {
      guestName: input.guestName,
      guestPhone: input.guestPhone,
      guestEmail: input.guestEmail ?? '',
    };
    if (isMock) return mockHandlers.updateGuest(id, payload);
    const { data } = await axiosClient.put<ReservationResponse>(`/reservations/${id}/guest`, payload);
    return mapReservationResponse(data);
  },

  /**
   * Wrapper tương thích cho BookingForm.tsx (thuộc phạm vi FE-03, không chỉnh sửa trong FE-05).
   * Ủy quyền trực tiếp về updateGuest với đúng hợp đồng PUT /reservations/{id}/guest.
   */
  updateReservation: async (
    id: string,
    data: { guestInfo: { fullName: string; phone: string; email?: string } },
  ): Promise<Reservation> => {
    return reservationService.updateGuest(id, {
      guestName: data.guestInfo.fullName,
      guestPhone: data.guestInfo.phone,
      guestEmail: data.guestInfo.email,
    });
  },

  preAssignRoom: async (id: string, roomId: string): Promise<Reservation> => {
    if (isMock) return mockHandlers.preAssignRoom(id, roomId);
    const { data } = await axiosClient.post<ReservationResponse>(`/reservations/${id}/pre-assign`, { roomId });
    return mapReservationResponse(data);
  },

  unassignRoom: async (id: string): Promise<Reservation> => {
    if (isMock) return mockHandlers.unassignRoom(id);
    const { data } = await axiosClient.delete<ReservationResponse>(`/reservations/${id}/pre-assign`);
    return mapReservationResponse(data);
  },
};
