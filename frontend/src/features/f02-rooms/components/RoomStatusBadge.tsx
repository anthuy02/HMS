import React from 'react';
import { RoomStatus } from '../../../types/room.types';

export const ROOM_STATUS_META: Record<
  RoomStatus,
  { label: string; bg: string; color: string; border: string }
> = {
  AVAILABLE: { label: 'Trống', bg: '#dcfce7', color: '#15803d', border: '#bbf7d0' },
  RESERVED: { label: 'Đã giữ chỗ', bg: '#ede9fe', color: '#7c3aed', border: '#ddd6fe' },
  OCCUPIED: { label: 'Đang sử dụng', bg: '#e0f2fe', color: '#0284c7', border: '#bae6fd' },
  CLEANING: { label: 'Đang dọn dẹp', bg: '#fef3c7', color: '#b45309', border: '#fde68a' },
  OUT_OF_SERVICE: { label: 'Bảo trì', bg: '#fee2e2', color: '#b91c1c', border: '#fecaca' },
};

interface RoomStatusBadgeProps {
  status: RoomStatus;
}

export const RoomStatusBadge: React.FC<RoomStatusBadgeProps> = ({ status }) => {
  const meta = ROOM_STATUS_META[status];
  if (!meta) return <span>{status}</span>;

  return (
    <span
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        padding: '4px 14px',
        backgroundColor: meta.bg,
        color: meta.color,
        borderRadius: '6px',
        fontSize: '12px',
        fontWeight: 600,
      }}
    >
      {meta.label}
    </span>
  );
};
