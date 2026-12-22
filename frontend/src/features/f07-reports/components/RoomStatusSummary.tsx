import { StatusBadge } from '../../../components/common/StatusBadge';
import type { RoomStatusReport } from '../../../types/report.types';
import type { RoomStatus } from '../../../types/room.types';

const roomStates = [
  ['available', 'AVAILABLE'],
  ['reserved', 'RESERVED'],
  ['occupied', 'OCCUPIED'],
  ['cleaning', 'CLEANING'],
  ['outOfService', 'OUT_OF_SERVICE'],
] satisfies [keyof RoomStatusReport, RoomStatus][];

export function RoomStatusSummary({ rooms, className = '' }: { rooms: RoomStatusReport; className?: string }) {
  const occupancy = rooms.total > 0 ? rooms.occupied / rooms.total : 0;

  return (
    <section className={`hms-report-panel hms-fade-up ${className}`} aria-labelledby="room-status-heading">
      <h2 id="room-status-heading">Tình trạng phòng hiện tại</h2>
      <dl className="hms-report-list">
        {roomStates.map(([field, status]) => (
          <div key={field}>
            <dt><StatusBadge status={status} /></dt>
            <dd>{rooms[field].toLocaleString('vi-VN')}</dd>
          </div>
        ))}
        <div>
          <dt>Tổng số phòng</dt>
          <dd>{rooms.total.toLocaleString('vi-VN')}</dd>
        </div>
        <div>
          <dt>Tỷ lệ phòng đang có khách hiện tại</dt>
          <dd>{occupancy.toLocaleString('vi-VN', { style: 'percent', maximumFractionDigits: 1 })}</dd>
        </div>
      </dl>
    </section>
  );
}
