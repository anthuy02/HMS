import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { mockHandlers } from '../../mocks/mockHandlers';
import { Room, RoomType } from '../../types/room.types';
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

const roomTypes: readonly RoomType[] = ['STANDARD', 'DELUXE', 'SUITE'];

export const roomService = {
  getRooms: async (): Promise<Room[]> => {
    if (isMock) return mockHandlers.getRooms();
    const { data: rooms } = await axiosClient.get<RoomResponse[]>('/rooms');
    if (rooms.length === 0) return [];
    const { data: types } = await axiosClient.get<RoomTypeResponse[]>('/room-types');
    const byId = new Map(types.map((type) => [type.id, type]));
    return rooms.map(({ roomTypeId, ...room }) => {
      const details = byId.get(roomTypeId);
      const type = roomTypes.find((name) => name === details?.name.trim().toUpperCase());
      if (!details || !type) throw new Error(`Không nhận diện được loại phòng ${room.roomNumber}.`);
      return { ...room, type, pricePerNight: details.baseNightlyRate, maxCapacity: details.maxCapacity };
    });
  },

  createRoom: async (roomData: Omit<Room, 'id'>, userRole: Role): Promise<Room> => {
    if (isMock) return mockHandlers.createRoom(roomData, userRole);
    const res = await axiosClient.post<Room>('/rooms', roomData);
    return res.data;
  },

  updateRoom: async (id: string, updateData: Partial<Room>, userRole: Role): Promise<Room> => {
    if (isMock) return mockHandlers.updateRoom(id, updateData, userRole);
    const res = await axiosClient.put<Room>(`/rooms/${id}`, updateData);
    return res.data;
  },

  setOutOfService: async (id: string, reason: string, userRole: Role): Promise<Room> => {
    if (isMock) return mockHandlers.setOutOfService(id, reason, userRole);
    const res = await axiosClient.post<Room>(`/rooms/${id}/out-of-service`, { reason });
    return res.data;
  },

  returnToService: async (id: string, userRole: Role): Promise<Room> => {
    if (isMock) return mockHandlers.returnToService(id, userRole);
    const res = await axiosClient.post<Room>(`/rooms/${id}/return-to-service`);
    return res.data;
  },
};
