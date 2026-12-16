import React, { useRef, useState } from 'react';
import { generateIdempotencyKey } from '../../../api/idempotencyHelper';
import { Reservation } from '../../../types/reservation.types';
import { stayService, type CheckOutResult } from '../../../api/services/stay.service';
import { calculateLateCheckOutFee } from '../../../utils/dateValidation';
import { CurrencyDisplay } from '../../../components/common/CurrencyDisplay';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { LuxuryInput } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { useMockApi } from '../../../api/config';

interface CheckOutModalProps {
  isOpen: boolean;
  reservation: Reservation;
  onClose: () => void;
  onSuccess: (result: CheckOutResult) => void;
}

export const CheckOutModal: React.FC<CheckOutModalProps> = ({ isOpen, reservation, onClose, onSuccess }) => {
  const [actualTime, setActualTime] = useState(() => {
    const now = new Date();
    return `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`;
  });
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const checkoutRef = useRef<{ signature: string; date: Date; key: string } | null>(null);
  const signature = JSON.stringify([reservation.id, actualTime]);
  if (checkoutRef.current?.signature !== signature) {
    const [hours, minutes] = (actualTime || '12:00').split(':').map(Number);
    const date = new Date();
    date.setHours(hours, minutes, 0, 0);
    checkoutRef.current = { signature, date, key: generateIdempotencyKey() };
  }
  const checkout = checkoutRef.current;

  if (!isOpen) return null;

  // Giả lập tính toán phụ thu theo giờ nhập
  const mockDailyRate = (reservation.totalPrice || reservation.snapNightlyRate || 600000) / 2;
  const lateInfo = calculateLateCheckOutFee(mockDailyRate, checkout.date);

  const handleConfirmCheckout = async () => {
    if (!useMockApi || loading) return;
    setError('');
    setLoading(true);
    try {
      // BR04 / BR-65: Check-out chuyển phòng sang CLEANING, tạo CleaningTask & tính phụ thu
      const result = await stayService.checkOut(reservation.id, checkout.date.toISOString(), checkout.key);
      onSuccess(result);
    } catch (err: any) {
      setError(err.message || 'Lỗi khi trả phòng');
    } finally {
      setLoading(false);
    }
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title={`Trả Phòng ${reservation.roomNumber || ''} & Chuyển sang CLEANING`}
      badge="BR-04 • BR-65"
      subtitle={useMockApi ? 'Giờ trả phòng tiêu chuẩn là 12:00 PM. Trả muộn tự động áp dụng phụ thu và kích hoạt nhiệm vụ dọn phòng.' : 'Trả phòng đang chờ backend hỗ trợ giờ trả và quyết toán. Vui lòng liên hệ quản lý để xử lý trong thời gian chờ.'}
      maxWidth="500px"
      footer={
        <>
          <Button variant="outline" onClick={onClose} disabled={loading}>
            Hủy
          </Button>
          <Button variant="danger" onClick={handleConfirmCheckout} isLoading={loading} disabled={!useMockApi || !actualTime}>
            Xác nhận Check-out
          </Button>
        </>
      }
    >
      {error && (
        <div style={{ padding: '10px 14px', backgroundColor: '#fee2e2', color: '#dc2626', borderRadius: '8px', fontSize: '13px', marginBottom: '12px' }}>
          {error}
        </div>
      )}

      {useMockApi && <div style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}>
        <LuxuryInput
          label="Giờ trả phòng thực tế"
          type="time"
          value={actualTime}
          onChange={(e) => setActualTime(e.target.value)}
        />

        <ModalSection title="Tính phụ thu quá giờ">
          <div style={{ display: 'flex', flexDirection: 'column', gap: '8px', fontSize: '13px', color: '#482e24' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span>Chính sách phụ thu quá giờ:</span>
              <b>{lateInfo.percentage}% đơn vị ngày</b>
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <span>Tiền phụ thu trả muộn:</span>
              <CurrencyDisplay amount={lateInfo.surcharge} color={lateInfo.surcharge > 0 ? '#ba1a1a' : '#15803d'} />
            </div>
          </div>
        </ModalSection>
      </div>}
    </Modal>
  );
};
