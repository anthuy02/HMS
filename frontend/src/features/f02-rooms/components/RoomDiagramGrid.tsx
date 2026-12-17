import React, { useMemo } from 'react';
import { Room } from '../../../types/room.types';
import { RoomStatusBadge } from './RoomStatusBadge';
import {
  canDeleteRoom,
  canReturnToService,
  canSetOutOfService,
  formatRoomTypeLabel,
  RoomPermissions,
} from '../roomPermissions';

interface RoomDiagramGridProps {
  rooms: Room[];
  permissions: RoomPermissions;
  onEditRoom: (room: Room) => void;
  onSetOutOfService: (room: Room) => void;
  onReturnToService: (room: Room) => void;
  onDeleteRoom: (room: Room) => void;
}

interface FloorGroup {
  floor: number;
  label: string;
  rooms: Room[];
}

export const RoomDiagramGrid: React.FC<RoomDiagramGridProps> = ({
  rooms,
  permissions,
  onEditRoom,
  onSetOutOfService,
  onReturnToService,
  onDeleteRoom,
}) => {
  const floorGroups = useMemo<FloorGroup[]>(() => {
    const grouped = new Map<number, Room[]>();
    for (const room of rooms) {
      const key = room.floor > 0 ? room.floor : 0;
      const list = grouped.get(key);
      if (list) {
        list.push(room);
      } else {
        grouped.set(key, [room]);
      }
    }

    const sortedKeys = Array.from(grouped.keys()).sort((a, b) => {
      if (a === 0) return 1;
      if (b === 0) return -1;
      return b - a;
    });

    return sortedKeys.map((floor) => {
      const floorRooms = grouped.get(floor) ?? [];
      return {
        floor,
        label: floor > 0 ? `Tầng ${floor}` : 'Chưa phân tầng',
        rooms: floorRooms,
      };
    });
  }, [rooms]);

  if (floorGroups.length === 0) {
    return (
      <div
        style={{
          backgroundColor: '#ffffff',
          borderRadius: '16px',
          border: '1px solid #ebd9c8',
          padding: '40px',
          textAlign: 'center',
          color: '#8c7e74',
        }}
      >
        Không có phòng nào để hiển thị trên sơ đồ.
      </div>
    );
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '20px' }}>
      {floorGroups.map((group) => (
        <section
          key={group.floor}
          aria-label={group.label}
          style={{
            backgroundColor: '#ffffff',
            borderRadius: '16px',
            padding: '18px 22px',
            border: '1px solid #ebd9c8',
            boxShadow: '0 4px 20px rgba(72, 46, 36, 0.04)',
          }}
        >
          <h2
            style={{
              fontSize: '16px',
              fontWeight: 700,
              color: '#482e24',
              margin: '0 0 14px 0',
              borderBottom: '1px solid #f2ece3',
              paddingBottom: '10px',
            }}
          >
            {group.label} ({group.rooms.length} phòng)
          </h2>

          <div
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(auto-fill, minmax(260px, 1fr))',
              gap: '14px',
            }}
          >
            {group.rooms.map((room) => (
              <article
                key={room.id}
                style={{
                  borderRadius: '12px',
                  border: '1px solid #eadfd0',
                  padding: '14px 16px',
                  backgroundColor: room.status === 'OUT_OF_SERVICE' ? '#fdf8f8' : '#fdfbf7',
                  display: 'flex',
                  flexDirection: 'column',
                  gap: '8px',
                }}
              >
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: '8px' }}>
                  <span style={{ fontSize: '16px', fontWeight: 700, color: '#362118' }}>
                    Phòng {room.roomNumber}
                  </span>
                  <RoomStatusBadge status={room.status} />
                </div>

                <div style={{ fontSize: '12.5px', color: '#6d5b52' }}>
                  Loại: <strong>{formatRoomTypeLabel(room.type)}</strong>
                  {room.maxCapacity > 0 && <> &bull; Tối đa {room.maxCapacity} khách</>}
                </div>

                {room.maintenanceReason && (
                  <div
                    style={{
                      fontSize: '11.5px',
                      color: '#b91c1c',
                      backgroundColor: '#fee2e2',
                      padding: '5px 8px',
                      borderRadius: '6px',
                      lineHeight: 1.4,
                    }}
                  >
                    Lý do bảo trì: {room.maintenanceReason}
                  </div>
                )}

                <div
                  style={{
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    flexWrap: 'wrap',
                    gap: '8px',
                    marginTop: '4px',
                    paddingTop: '8px',
                    borderTop: '1px solid #f0e8dc',
                  }}
                >
                  {permissions.canViewPrices ? (
                    <span style={{ fontSize: '13.5px', fontWeight: 700, color: '#362118' }}>
                      {room.pricePerNight > 0
                        ? `${room.pricePerNight.toLocaleString('vi-VN')} VNĐ`
                        : '—'}
                    </span>
                  ) : (
                    <span />
                  )}

                  {permissions.canManageRooms && (
                    <div style={{ display: 'flex', gap: '6px', flexWrap: 'wrap' }}>
                      <button
                        type="button"
                        onClick={() => onEditRoom(room)}
                        style={{
                          padding: '4px 10px',
                          fontSize: '12px',
                          backgroundColor: '#f1ebe1',
                          color: '#482e24',
                          border: '1px solid #dfd5c5',
                          borderRadius: '6px',
                          fontWeight: 600,
                          cursor: 'pointer',
                        }}
                      >
                        Sửa
                      </button>

                      {canSetOutOfService(room.status) && (
                        <button
                          type="button"
                          onClick={() => onSetOutOfService(room)}
                          style={{
                            padding: '4px 10px',
                            fontSize: '12px',
                            backgroundColor: '#fef2f2',
                            color: '#ba1a1a',
                            border: '1px solid #fecaca',
                            borderRadius: '6px',
                            fontWeight: 600,
                            cursor: 'pointer',
                          }}
                        >
                          Đặt bảo trì
                        </button>
                      )}

                      {canReturnToService(room.status) && (
                        <button
                          type="button"
                          onClick={() => onReturnToService(room)}
                          style={{
                            padding: '4px 10px',
                            fontSize: '12px',
                            backgroundColor: '#f0fdf4',
                            color: '#15803d',
                            border: '1px solid #bbf7d0',
                            borderRadius: '6px',
                            fontWeight: 600,
                            cursor: 'pointer',
                          }}
                        >
                          Mở lại phòng
                        </button>
                      )}

                      {canDeleteRoom(room.status) && (
                        <button
                          type="button"
                          onClick={() => onDeleteRoom(room)}
                          style={{
                            padding: '4px 10px',
                            fontSize: '12px',
                            backgroundColor: '#ffffff',
                            color: '#b91c1c',
                            border: '1px solid #fca5a5',
                            borderRadius: '6px',
                            fontWeight: 600,
                            cursor: 'pointer',
                          }}
                        >
                          Xóa phòng
                        </button>
                      )}
                    </div>
                  )}
                </div>
              </article>
            ))}
          </div>
        </section>
      ))}
    </div>
  );
};
