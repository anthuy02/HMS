import type { QueryFunctionContext } from '@tanstack/react-query';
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

export const roomService = {
  getRooms: async (context?: QueryFunctionContext): Promise<Room[]> => {
    if (isMock) return mockHandlers.getRooms();
    const { data: rooms } = await axiosClient.get<RoomResponse[]>('/rooms');
    if (rooms.length === 0) return [];
    const types = context
      ? await context.client.fetchQuery(roomTypesQuery)
      : await roomTypesQuery.queryFn();
    const byId = new Map(types.map((type) => [type.id, type]));
    return rooms.map(({ roomTypeId, ...room }) => {
      const details = byId.get(roomTypeId);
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
    return roomService.updateRoom(id, { status: 'OUT_OF_SERVICE', maintenanceReason: reason.trim() }, userRole);
  },

  returnToService: async (id: string, userRole: Role) => {
    if (isMock) return mockHandlers.returnToService(id, userRole);
    return roomService.updateRoom(id, { status: 'AVAILABLE' }, userRole);
  },
};
