import { isAxiosError } from 'axios';
import { Role } from '../../types/rbac.types';
import { RoomStatus } from '../../types/room.types';

export interface RoomPermissions {
  canManageRooms: boolean;
  canViewRoomTypes: boolean;
  canViewPrices: boolean;
  canCreateRoomType: boolean;
  canEditRoomType: boolean;
  canEditRoomTypePrice: boolean;
  canDeleteRoomType: boolean;
}

/**
 * Nguồn kiểm quyền duy nhất cho phân hệ F02 (BR-79, PL-01, hợp đồng API BE-04).
 */
export function getRoomPermissions(role: Role): RoomPermissions {
  const isManager = role === 'MANAGER';
  const isAdminOrManager = role === 'ADMIN' || isManager;
  const isHousekeeper = role === 'HOUSEKEEPER';

  return {
    canManageRooms: isAdminOrManager,
    canViewRoomTypes: !isHousekeeper,
    canViewPrices: !isHousekeeper,
    canCreateRoomType: isManager,
    canEditRoomType: isAdminOrManager,
    canEditRoomTypePrice: isManager,
    canDeleteRoomType: isAdminOrManager,
  };
}

export function canSetOutOfService(status: RoomStatus): boolean {
  return status === 'AVAILABLE' || status === 'CLEANING';
}

export function canReturnToService(status: RoomStatus): boolean {
  return status === 'OUT_OF_SERVICE';
}

export function canDeleteRoom(status: RoomStatus): boolean {
  return status === 'AVAILABLE';
}

export function hasRoomRowMenuActions(status: RoomStatus): boolean {
  return canSetOutOfService(status) || canReturnToService(status) || canDeleteRoom(status);
}

export function getHttpStatus(error: unknown): number | undefined {
  if (isAxiosError(error)) {
    return error.response?.status;
  }
  if (typeof error === 'object' && error !== null) {
    const record = error as { status?: unknown; response?: { status?: unknown } };
    if (typeof record.response?.status === 'number') return record.response.status;
    if (typeof record.status === 'number') return record.status;
  }
  return undefined;
}

export function getErrorMessage(error: unknown, fallback: string): string {
  if (error instanceof Error && error.message.trim()) {
    return error.message;
  }
  return fallback;
}

export function formatRoomTypeLabel(type: string): string {
  if (type === 'STANDARD') return 'Standard';
  if (type === 'DELUXE') return 'Deluxe';
  if (type === 'SUITE') return 'Suite';
  return type;
}

export const ROOM_NUMBER_REGEX = /^[A-Za-z0-9]{1,10}$/;
export const ROOM_TYPE_MIN_CAPACITY = 1;
export const ROOM_TYPE_MAX_CAPACITY = 6;
export const ROOM_TYPE_MIN_RATE = 1;
export const ROOM_TYPE_MAX_RATE = 100_000_000;
export const MAINTENANCE_REASON_MAX_LENGTH = 200;
