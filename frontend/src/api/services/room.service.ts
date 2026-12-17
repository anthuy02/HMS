import type { QueryFunctionContext } from '@tanstack/react-query';
import { isAxiosError } from 'axios';
import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { mockHandlers } from '../../mocks/mockHandlers';
import { Room, RoomPayload, RoomTypeDto, RoomTypePayload } from '../../types/room.types';
import { Role } from '../../types/rbac.types';

type RoomResponse = Pick<Room, 'id' | 'roomNumber' | 'floor' | 'status' | 'maintenanceReason'> & {
  roomTypeId: string;
};

function isForbiddenError(err: unknown): boolean {
  if (isAxiosError(err)) {
    return err.response?.status === 403;
  }
  if (typeof err === 'object' && err !== null) {
    const record = err as { status?: unknown; response?: { status?: unknown } };
    return record.status === 403 || record.response?.status === 403;
  }
  return false;
}

export const roomTypesQuery = {
  queryKey: ['room-types'],
  queryFn: async (): Promise<RoomTypeDto[]> => {
    if (isMock) return mockHandlers.getRoomTypes();
    const { data } = await axiosClient.get<RoomTypeDto[]>('/room-types');
    return data;
  },
};

/** Vai trò hiện tại đọc từ phiên đã lưu (tránh import vòng với AuthProvider); null nếu chưa có phiên. */
function currentRole(): Role | null {
  try {
    const raw = localStorage.getItem('currentUser');
    return raw ? ((JSON.parse(raw) as { role?: Role }).role ?? null) : null;
  } catch {
    return null;
  }
}

/**
 * Tải loại phòng để ghép giá và sức chứa vào danh sách phòng.
 * BR-79, PL-01: chỉ HOUSEKEEPER (xem trạng thái phòng, không xem giá) được bỏ qua 403 của /room-types;
 * vai trò khác nhận 403 thì ném lỗi để trang hiện lỗi, không thay bằng giá trị mặc định.
 */
async function loadRoomTypes(context?: QueryFunctionContext): Promise<RoomTypeDto[]> {
  try {
    return context ? await context.client.fetchQuery(roomTypesQuery) : await roomTypesQuery.queryFn();
  } catch (err: unknown) {
    if (isForbiddenError(err) && currentRole() === 'HOUSEKEEPER') return [];
    throw err;
  }
}

export const roomService = {
  getRooms: async (context?: QueryFunctionContext): Promise<Room[]> => {
    // Mock và API thật đi chung một đường ghép loại phòng.
    const rooms: RoomResponse[] = isMock
      ? (await mockHandlers.getRooms()).map((room) => ({ ...room, roomTypeId: room.roomTypeId ?? '' }))
      : (await axiosClient.get<RoomResponse[]>('/rooms')).data;
    if (rooms.length === 0) return [];
    const types = await loadRoomTypes(context);
    const byId = new Map(types.map((type) => [type.id, type]));
    return rooms.map((room) => {
      const details = byId.get(room.roomTypeId);
      return {
        ...room,
        type: details?.name.trim() || 'Chưa xác định',
        pricePerNight: details?.baseNightlyRate ?? 0,
        maxCapacity: details?.maxCapacity ?? 0,
      };
    });
  },

  createRoom: async (payload: RoomPayload, userRole: Role): Promise<RoomResponse | Room> => {
    if (isMock) return mockHandlers.createRoom(payload, userRole);
    const { data } = await axiosClient.post<RoomResponse>('/rooms', {
      roomNumber: payload.roomNumber,
      roomTypeId: payload.roomTypeId,
    });
    return data;
  },

  updateRoom: async (id: string, payload: RoomPayload, userRole: Role): Promise<RoomResponse | Room> => {
    if (isMock) return mockHandlers.updateRoom(id, payload, userRole);
    const { data } = await axiosClient.put<RoomResponse>(`/rooms/${id}`, {
      roomNumber: payload.roomNumber,
      roomTypeId: payload.roomTypeId,
    });
    return data;
  },

  deleteRoom: async (id: string, userRole: Role): Promise<void> => {
    if (isMock) return mockHandlers.deleteRoom(id, userRole);
    await axiosClient.delete(`/rooms/${id}`);
  },

  setOutOfService: async (id: string, reason: string, userRole: Role): Promise<RoomResponse | Room> => {
    if (isMock) return mockHandlers.setOutOfService(id, reason, userRole);
    // BR-69, BR-104: backend tự trim lý do và kiểm độ dài, nguồn cung, trạng thái phòng
    const { data } = await axiosClient.post<RoomResponse>(`/rooms/${id}/out-of-service`, { reason });
    return data;
  },

  returnToService: async (id: string, userRole: Role): Promise<RoomResponse | Room> => {
    if (isMock) return mockHandlers.returnToService(id, userRole);
    // BR-65, BR-104: chỉ phòng OUT_OF_SERVICE được đưa về AVAILABLE
    const { data } = await axiosClient.post<RoomResponse>(`/rooms/${id}/return-to-service`);
    return data;
  },

  getRoomTypes: async (): Promise<RoomTypeDto[]> => {
    return roomTypesQuery.queryFn();
  },

  createRoomType: async (payload: RoomTypePayload, userRole: Role): Promise<RoomTypeDto> => {
    if (isMock) return mockHandlers.createRoomType(payload, userRole);
    const { data } = await axiosClient.post<RoomTypeDto>('/room-types', {
      name: payload.name,
      maxCapacity: payload.maxCapacity,
      baseNightlyRate: payload.baseNightlyRate,
    });
    return data;
  },

  updateRoomType: async (id: string, payload: RoomTypePayload, userRole: Role): Promise<RoomTypeDto> => {
    if (isMock) return mockHandlers.updateRoomType(id, payload, userRole);
    const { data } = await axiosClient.put<RoomTypeDto>(`/room-types/${id}`, {
      name: payload.name,
      maxCapacity: payload.maxCapacity,
      baseNightlyRate: payload.baseNightlyRate,
    });
    return data;
  },

  deleteRoomType: async (id: string, userRole: Role): Promise<void> => {
    if (isMock) return mockHandlers.deleteRoomType(id, userRole);
    await axiosClient.delete(`/room-types/${id}`);
  },
};
