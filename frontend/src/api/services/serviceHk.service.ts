import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { mockHandlers } from '../../mocks/mockHandlers';
import { Room, CleaningTask } from '../../types/room.types';
import { Reservation } from '../../types/reservation.types';
import { ServiceCatalogItem } from '../../types/systemConfig.types';
import { Role } from '../../types/rbac.types';

type ServiceTarget = Pick<Reservation, 'id' | 'roomNumber'>;

type CatalogResponseItem = Omit<ServiceCatalogItem, 'category' | 'active'> & {
  category?: ServiceCatalogItem['category'];
  type?: ServiceCatalogItem['category'];
  active?: boolean;
};

type CleaningTaskResponse = CleaningTask & {
  housekeeperId?: string | null;
  housekeeperName?: string | null;
};

const normalizeCleaningTask = ({ housekeeperId, housekeeperName, ...task }: CleaningTaskResponse): CleaningTask => ({
  ...task,
  assignedHousekeeperId: task.assignedHousekeeperId ?? housekeeperId ?? undefined,
  assignedHousekeeperName: task.assignedHousekeeperName ?? housekeeperName ?? undefined,
});

export const serviceCatalogQueryKey = ['services-catalog'] as const;

export const serviceHkService = {
  canEditCatalog: isMock,

  getCatalogItems: async (): Promise<ServiceCatalogItem[]> => {
    if (isMock) return mockHandlers.getCatalogItems();
    const res = await axiosClient.get<CatalogResponseItem[]>('/service-catalog');
    return res.data.map(({ code, name, category, type, unitPrice, active }) => {
      const resolvedCategory = category ?? type;
      if (resolvedCategory !== 'MINIBAR' && resolvedCategory !== 'LAUNDRY') {
        throw new Error('Danh mục chứa loại dịch vụ không hợp lệ.');
      }
      return { code, name, category: resolvedCategory, unitPrice, active: active ?? true };
    });
  },

  saveCatalogItem: async (
    item: ServiceCatalogItem,
    role: Role,
    existingCode?: string,
  ): Promise<ServiceCatalogItem> => {
    if (!isMock) throw new Error('Máy chủ hiện chỉ hỗ trợ xem danh mục dịch vụ.');
    return mockHandlers.saveCatalogItem(item, role, existingCode);
  },

  orderService: async (target: ServiceTarget, itemCode: string, quantity: number) => {
    if (isMock) return mockHandlers.orderService(target.roomNumber ?? '', itemCode, quantity);
    const res = await axiosClient.post(`/reservations/${target.id}/services`, { itemCode, quantity });
    return res.data;
  },

  recordDamage: async (target: ServiceTarget, amount: number, note: string) => {
    if (isMock) return mockHandlers.recordDamage(target.roomNumber ?? '', amount, note);
    const res = await axiosClient.post(`/reservations/${target.id}/services`, { serviceType: 'DAMAGE', amount, note });
    return res.data;
  },

  getHousekeepers: async (): Promise<{ id: string; username: string; displayName: string }[]> => {
    if (isMock) {
      const users = await mockHandlers.getUsers();
      return users.filter((user) => user.role === 'HOUSEKEEPER' && user.isActive)
        .map((user) => ({ id: user.id, username: user.username, displayName: user.fullName || user.username }));
    }
    const res = await axiosClient.get<{ id: string; username: string; displayName: string }[]>('/cleaning-tasks/housekeepers');
    return res.data;
  },

  assignCleaningTask: async (taskId: string, housekeeperId: string): Promise<CleaningTask> => {
    if (isMock) return mockHandlers.assignCleaningTask(taskId, housekeeperId);
    const res = await axiosClient.patch<CleaningTaskResponse>(`/cleaning-tasks/${taskId}/assignee`, { housekeeperId });
    return normalizeCleaningTask(res.data);
  },

  getCleaningTasks: async (): Promise<CleaningTask[]> => {
    if (isMock) return mockHandlers.getCleaningTasks();
    const res = await axiosClient.get<CleaningTaskResponse[]>('/cleaning-tasks');
    return res.data.map(normalizeCleaningTask);
  },

  startCleaningTask: async (taskId: string, housekeeperId: string, housekeeperName: string): Promise<CleaningTask> => {
    if (isMock) return mockHandlers.startCleaningTask(taskId, housekeeperId, housekeeperName);
    const res = await axiosClient.patch<CleaningTaskResponse>(`/cleaning-tasks/${taskId}/status`, { status: 'IN_PROGRESS' });
    return normalizeCleaningTask(res.data);
  },

  completeCleaningTask: async (taskId: string, housekeeperId: string): Promise<CleaningTask> => {
    if (isMock) return (await mockHandlers.completeCleaningTask(taskId, housekeeperId)).task;
    const res = await axiosClient.patch<CleaningTaskResponse>(`/cleaning-tasks/${taskId}/status`, { status: 'DONE' });
    return normalizeCleaningTask(res.data);
  },

  confirmRoomCleaned: async (roomId: string): Promise<Room> => {
    if (isMock) return mockHandlers.confirmRoomCleaned(roomId);
    const res = await axiosClient.put<Room>(`/rooms/${roomId}`, { status: 'AVAILABLE' });
    return res.data;
  },
};
