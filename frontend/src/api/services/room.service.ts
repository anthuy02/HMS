import type { QueryFunctionContext } from '@tanstack/react-query';
import { isAxiosError } from 'axios';
import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { mockHandlers } from '../../mocks/mockHandlers';
import { Room } from '../../types/room.types';
import { Role } from '../../types/rbac.types';

type RoomResponse = Pick<Room, 'id' | 'roomNumber' | 'floor' | 'status' | 'maintenanceReason'> & {
  roomTypeId: string;
};

interface RoomTypeResponse {
  id: string;
  name: string;
  maxCapacity: number;
  baseNightlyRate: number;
}

export const roomTypesQuery = {
  queryKey: ['room-types'],
  queryFn: async (): Promise<RoomTypeResponse[]> => {
    const { data } = await axiosClient.get<RoomTypeResponse[]>('/room-types');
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

export const roomService = {
  getRooms: async (context?: QueryFunctionContext): Promise<Room[]> => {
    if (isMock) return mockHandlers.getRooms();
    const { data: rooms } = await axiosClient.get<RoomResponse[]>('/rooms');
    if (rooms.length === 0) return [];
    let types: RoomTypeResponse[] = [];
    try {
      types = context
        ? await context.client.fetchQuery(roomTypesQuery)
        : await roomTypesQuery.queryFn();
    } catch (error) {
      // Chỉ HOUSEKEEPER (xem trạng thái phòng) được bỏ qua 403 của /room-types; vai trò khác phải thấy lỗi phân quyền.
      if (!(isAxiosError(error) && error.response?.status === 403 && currentRole() === 'HOUSEKEEPER')) throw error;
    }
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

  createRoom: async (roomData: Omit<Room, 'id'>, userRole: Role, roomTypeId?: string): Promise<Room> => {
    if (isMock) return mockHandlers.createRoom(roomData, userRole);
    if (!roomTypeId) throw new Error('Vui lòng chọn hạng phòng.');
    const { data } = await axiosClient.post<RoomResponse>('/rooms', {
      roomNumber: roomData.roomNumber,
      roomTypeId,
    });
    return { ...roomData, ...data };
  },

  updateRoom: async (id: string, updateData: Partial<Room>, userRole: Role) => {
    if (isMock) return mockHandlers.updateRoom(id, updateData, userRole);
    const { status, maintenanceReason } = updateData;
    if (!status) throw new Error('Vui lòng chọn trạng thái phòng.');
    const res = await axiosClient.put<RoomResponse>(`/rooms/${id}`, { status, maintenanceReason });
    return res.data;
  },

  setOutOfService: async (id: string, reason: string, userRole: Role) => {
    if (isMock) return mockHandlers.setOutOfService(id, reason, userRole);
    // BR-69, BR-104: backend tự trim lý do và kiểm độ dài, nguồn cung, trạng thái phòng
    const res = await axiosClient.post<RoomResponse>(`/rooms/${id}/out-of-service`, { reason });
    return res.data;
  },

  returnToService: async (id: string, userRole: Role) => {
    if (isMock) return mockHandlers.returnToService(id, userRole);
    // BR-65, BR-104: chỉ phòng OUT_OF_SERVICE được đưa về AVAILABLE
    const res = await axiosClient.post<RoomResponse>(`/rooms/${id}/return-to-service`);
    return res.data;
  },
};
