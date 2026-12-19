import React, { useId, useRef, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { isAxiosError } from 'axios';
import { Reservation } from '../../../types/reservation.types';
import { stayService, type CheckInResult } from '../../../api/services/stay.service';
import { roomService } from '../../../api/services/room.service';
import { generateIdempotencyKey } from '../../../api/idempotencyHelper';
import { formatIsoToDisplayVN } from '../../../components/common/CalendarPicker';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { Button } from '../../../components/common/Button';
import { renderQueryState } from '../../../components/common/queryState';

export interface CheckInAttempt {
  reservationId: string;
  roomId: string;
  roomNumber?: string;
  key: string;
}

interface CheckInModalProps {
  isOpen: boolean;
  reservation: Reservation;
  pendingAttempts: readonly CheckInAttempt[];
  onFailedAttempt: (attempt: CheckInAttempt, uncertain: boolean) => void;
  onClose: () => void;
  onSuccess: (result: CheckInResult) => void;
}

export const CheckInModal: React.FC<CheckInModalProps> = ({
  isOpen, reservation, pendingAttempts, onFailedAttempt, onClose, onSuccess,
}) => {
  const [loading, setLoading] = useState(false);
  const [selectedRoomId, setSelectedRoomId] = useState(
    () => pendingAttempts.find((attempt) => attempt.reservationId === reservation.id)?.roomId ?? '',
  );
  const [errorMessage, setErrorMessage] = useState('');
  const selectId = useId();
  const queryClient = useQueryClient();
  const submitting = useRef(false);
  const lastAttempt = useRef<CheckInAttempt | null>(null);
  const roomsQuery = useQuery({
    queryKey: ['rooms'],
    queryFn: roomService.getRooms,
    enabled: isOpen && !reservation.roomId,
    refetchOnMount: 'always',
  });
  const roomOptions = (roomsQuery.data ?? []).filter((room) => room.status === 'AVAILABLE' && (
    reservation.roomTypeId ? room.roomTypeId === reservation.roomTypeId : room.type === reservation.roomType
  ));
  const selectedRoom = roomOptions.find((room) => room.id === selectedRoomId);
  const roomId = reservation.roomId || selectedRoomId;
  const pendingAttempt = pendingAttempts.find((attempt) => attempt.reservationId === reservation.id && attempt.roomId === roomId);
  const canConfirm = Boolean(roomId && (reservation.roomId || pendingAttempt || (selectedRoom && !roomsQuery.isFetching && !roomsQuery.isError)));

  if (!isOpen) return null;

  const handleConfirmCheckIn = async () => {
    if (!canConfirm || submitting.current) return;
    const previous = lastAttempt.current;
    const attempt = pendingAttempt ?? (previous?.reservationId === reservation.id && previous.roomId === roomId ? previous : {
      reservationId: reservation.id,
      roomId,
      roomNumber: reservation.roomNumber || selectedRoom?.roomNumber,
      key: generateIdempotencyKey(),
    });
    lastAttempt.current = attempt;
    submitting.current = true;
    setErrorMessage('');
    setLoading(true);
    try {
      onSuccess(await stayService.checkIn(attempt.reservationId, attempt.roomId, attempt.key));
    } catch (error) {
      const apiError = isAxiosError<{ message?: string; code?: string }>(error) ? error : undefined;
      const response = apiError?.response;
      const conflict = response?.status === 409;
      const unresolvedConflict = conflict && response.data?.code === 'CONCURRENT_CONFLICT' && Boolean(pendingAttempt);
      onFailedAttempt(attempt, Boolean(apiError && (!response || response.status >= 500 || unresolvedConflict)));
      setErrorMessage(conflict
        ? response.data?.message || 'Đơn đặt hoặc phòng vừa thay đổi. Vui lòng kiểm tra lại.'
        : error instanceof Error ? error.message : 'Không thể nhận phòng. Vui lòng thử lại.');
      if (conflict) {
        void roomsQuery.refetch();
        void queryClient.invalidateQueries({ queryKey: ['reservations'] });
      }
    } finally {
      submitting.current = false;
      setLoading(false);
    }
  };
  const close = () => { if (!submitting.current) onClose(); };

  return (
    <Modal
      isOpen={isOpen}
      onClose={close}
      title={reservation.roomNumber ? `Xác nhận Nhận Phòng ${reservation.roomNumber}` : 'Xác nhận Nhận Phòng'}
      maxWidth="480px"
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={loading}>
            Hủy bỏ
          </Button>
          <Button variant="primary" onClick={handleConfirmCheckIn} isLoading={loading} disabled={!canConfirm}>
            Xác nhận Check-in
          </Button>
        </>
      }
    >
      {errorMessage && (
        <div role="alert" style={{ padding: '10px 14px', backgroundColor: '#fee2e2', color: '#dc2626', borderRadius: '8px', fontSize: '13px', marginBottom: '12px' }}>
          {errorMessage}
        </div>
      )}
      {pendingAttempt && (
        <p role="status" style={{ fontSize: '13px' }}>
          Yêu cầu nhận {pendingAttempt.roomNumber ? `phòng ${pendingAttempt.roomNumber}` : 'phòng'} chưa có kết quả xác nhận. Xác nhận lại để kiểm tra.
        </p>
      )}

      <ModalSection title="Thông tin khách nhận phòng">
        <div style={{ fontSize: '13px', color: '#482e24', display: 'flex', flexDirection: 'column', gap: '8px' }}>
          <div>Khách nhận: <b>{reservation.guestInfo.fullName}</b></div>
          {reservation.guestInfo.idCard && <div>CCCD/Hộ chiếu: <b>{reservation.guestInfo.idCard}</b></div>}
          <div>Ngày check-in: <b>{formatIsoToDisplayVN(reservation.checkInDate)}</b></div>
          {reservation.guestCount > 0 && <div>Số lượng khách: <b>{reservation.guestCount} người</b></div>}
          <div>Hạng phòng: <b>{reservation.roomType}</b></div>
        </div>
      </ModalSection>
      {!reservation.roomId && (
        <ModalSection title="Phòng nhận">
          {renderQueryState(roomsQuery) ?? (roomOptions.length ? (
            <fieldset disabled={loading} style={{ border: 0, padding: 0, margin: 0, minWidth: 0 }}>
              <legend style={{ marginBottom: '6px', fontSize: '13px' }}>Chọn phòng cùng hạng</legend>
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: '8px', maxHeight: '160px', overflowY: 'auto' }}>
                {roomOptions.map((room) => (
                  <label key={room.id} style={{ display: 'inline-flex', alignItems: 'center', gap: '4px', padding: '6px 8px', border: '1px solid #e5dccf', borderRadius: '8px' }}>
                    <input
                      type="radio"
                      name={selectId}
                      checked={selectedRoomId === room.id}
                      onChange={() => {
                        setSelectedRoomId(room.id);
                        setErrorMessage('');
                      }}
                    />
                    Phòng {room.roomNumber}
                  </label>
                ))}
              </div>
            </fieldset>
          ) : <p role="status">Chưa có phòng cùng hạng sẵn sàng nhận khách.</p>)}
        </ModalSection>
      )}
      {reservation.bookingType === 'NIGHTLY' && (
        <p style={{ color: '#785123', fontSize: '13px' }}>
          Nhận phòng trước 14:00 ngày nhận có thể phát sinh phụ thu nhận sớm.
        </p>
      )}
    </Modal>
  );
};
