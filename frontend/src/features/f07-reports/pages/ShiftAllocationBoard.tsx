import React from 'react';
import { useQuery } from '@tanstack/react-query';
import { renderQueryState } from '../../../components/common/queryState';
import { roomService } from '../../../api/services/room.service';
import { reservationService } from '../../../api/services/reservation.service';
import { StatusBadge } from '../../../components/common/StatusBadge';

export const ShiftAllocationBoard: React.FC = () => {
  const roomsQuery = useQuery({ queryKey: ['rooms'], queryFn: roomService.getRooms });
  const { data: rooms = [] } = roomsQuery;
  const reservationsQuery = useQuery({ queryKey: ['reservations'], queryFn: reservationService.getReservations });
  const { data: reservations = [] } = reservationsQuery;

  const activeReservations = reservations.filter((r) => r.status === 'CONFIRMED' || r.status === 'CHECKED_IN');

  const queryState = renderQueryState(roomsQuery, reservationsQuery);
  if (queryState) return queryState;

  return (
    <div style={{ maxWidth: '1400px', margin: '0 auto' }}>
      <div style={{ marginBottom: '20px' }}>
        <h1 style={{ fontSize: '20px', fontWeight: 700, color: '#0f172a' }}>
          [F07 - REP_02] Bảng Phân bổ Phòng Ca trực Lễ tân
        </h1>
        <p style={{ fontSize: '13px', color: '#64748b' }}>
          Theo dõi tổng hợp tình trạng phòng và lượng khách dự kiến phục vụ trong ca làm việc.
        </p>
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '20px' }}>
        <div style={{ backgroundColor: '#fff', borderRadius: '10px', padding: '20px', border: '1px solid #e2e8f0' }}>
          <h3 style={{ fontSize: '16px', fontWeight: 700, marginBottom: '14px' }}>Tình trạng phòng ({rooms.length})</h3>
          <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
            {rooms.length === 0 && <p>Chưa có phòng.</p>}
            {rooms.map((r) => (
              <div key={r.id} style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', padding: '8px 12px', backgroundColor: '#f8fafc', borderRadius: '6px' }}>
                <span><b>Phòng {r.roomNumber}</b>{r.floor > 0 && <> • Tầng {r.floor}</>} - {r.type}</span>
                <StatusBadge status={r.status} />
              </div>
            ))}
          </div>
        </div>

        <div style={{ backgroundColor: '#fff', borderRadius: '10px', padding: '20px', border: '1px solid #e2e8f0' }}>
          <h3 style={{ fontSize: '16px', fontWeight: 700, marginBottom: '14px' }}>Lượt Khách Trong Ca Làm Việc</h3>
          <div style={{ display: 'flex', flexDirection: 'column', gap: '10px' }}>
            {activeReservations.length === 0 && <p>Chưa có lượt khách trong ca.</p>}
            {activeReservations.map((res) => (
              <div key={res.id} style={{ padding: '10px', border: '1px solid #e2e8f0', borderRadius: '6px' }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '4px' }}>
                  <b>Phòng {res.roomNumber} - {res.guestInfo.fullName}</b>
                  <StatusBadge status={res.status} />
                </div>
                <div style={{ fontSize: '12px', color: '#64748b' }}>
                  Lưu trú: {res.checkInDate} đến {res.checkOutDate} &bull; {res.guestCount} khách
                </div>
              </div>
            ))}
          </div>
        </div>
      </div>
    </div>
  );
};
