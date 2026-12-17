import React, { useRef, useState } from 'react';
import { Reservation } from '../../../types/reservation.types';
import { stayService } from '../../../api/services/stay.service';
import { generateIdempotencyKey } from '../../../api/idempotencyHelper';
import { formatDateVN } from '../../../utils/formatters';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { Button } from '../../../components/common/Button';
import { useMockApi } from '../../../api/config';

interface CheckInModalProps {
  isOpen: boolean;
  reservation: Reservation;
  onClose: () => void;
  onSuccess: () => void;
}

export const CheckInModal: React.FC<CheckInModalProps> = ({ isOpen, reservation, onClose, onSuccess }) => {
  const [loading, setLoading] = useState(false);
  const keyRef = useRef<{ signature: string; key: string } | null>(null);
  const signature = JSON.stringify([reservation.id, reservation.roomId ?? null]);
  if (keyRef.current?.signature !== signature) {
    keyRef.current = { signature, key: generateIdempotencyKey() };
  }
  const [error, setError] = useState('');

  if (!isOpen) return null;

  const handleConfirmCheckIn = async () => {
    if (!useMockApi || loading) return;
    setError('');
    setLoading(true);
    try {
      // Gọi service thực hiện BR03: Đổi phòng sang OCCUPIED, đơn sang CHECKED_IN
      await stayService.checkIn(reservation.id, reservation.roomId ?? undefined, keyRef.current!.key);
      onSuccess();
    } catch (err: any) {
      setError(err.message || 'Lỗi khi nhận phòng');
    } finally {
      setLoading(false);
    }
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title={`Xác nhận Nhận Phòng ${reservation.roomNumber || ''}`}
      badge="BR-03"
      subtitle={useMockApi ? 'Hệ thống sẽ cập nhật trạng thái phòng sang OCCUPIED và khởi tạo bảng kê hóa đơn cho khách.' : 'Nhận phòng đang chờ backend hỗ trợ. Vui lòng liên hệ quản lý để xử lý trong thời gian chờ.'}
      maxWidth="480px"
      footer={
        <>
          <Button variant="outline" onClick={onClose} disabled={loading}>
            Hủy bỏ
          </Button>
          <Button variant="primary" onClick={handleConfirmCheckIn} isLoading={loading} disabled={!useMockApi}>
            Xác nhận Check-in
          </Button>
        </>
      }
    >
      {error && (
        <div style={{ padding: '10px 14px', backgroundColor: '#fee2e2', color: '#dc2626', borderRadius: '8px', fontSize: '13px', marginBottom: '12px' }}>
          {error}
        </div>
      )}

      <ModalSection title="Thông tin khách nhận phòng">
        <div style={{ fontSize: '13px', color: '#482e24', display: 'flex', flexDirection: 'column', gap: '8px' }}>
          <div>Khách nhận: <b>{reservation.guestInfo.fullName}</b></div>
          <div>CCCD/Hộ chiếu: <b>{reservation.guestInfo.idCard || 'Đang cập nhật'}</b></div>
          <div>Ngày check-in: <b>{formatDateVN(reservation.checkInDate)}</b></div>
          <div>Số lượng khách: <b>{reservation.guestCount} người</b></div>
        </div>
      </ModalSection>
    </Modal>
  );
};
