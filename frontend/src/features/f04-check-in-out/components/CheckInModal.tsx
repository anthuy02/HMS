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
import { classifyUncertainFailure } from '../../../api/uncertainAttemptRule';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { isCheckInAttemptExpired, type CheckInAttempt } from '../pendingCheckInStorage';

interface CheckInModalProps {
  isOpen: boolean;
  reservation: Reservation;
  pendingAttempts: readonly CheckInAttempt[];
  onAttemptChange: (attempt: CheckInAttempt, keep: boolean) => boolean;
  onClose: () => void;
  onSuccess: (result: CheckInResult) => void;
}

export const CheckInModal: React.FC<CheckInModalProps> = ({
  isOpen, reservation, pendingAttempts, onAttemptChange, onClose, onSuccess,
}) => {
  const [loading, setLoading] = useState(false);
  const [selectedRoomId, setSelectedRoomId] = useState(
    () => pendingAttempts.find((attempt) => attempt.reservationId === reservation.id)?.roomId ?? '',
  );
  const [errorMessage, setErrorMessage] = useState('');
  const selectId = useId();
  const queryClient = useQueryClient();
  const { notify } = useNotification();
  const submitting = useRef(false);
  const pendingAttempt = pendingAttempts.find((attempt) => attempt.reservationId === reservation.id);
  const roomsQuery = useQuery({
    queryKey: ['rooms'],
    queryFn: roomService.getRooms,
    enabled: isOpen && !reservation.roomId && !pendingAttempt,
    refetchOnMount: 'always',
  });
  const roomOptions = (roomsQuery.data ?? []).filter((room) => room.status === 'AVAILABLE' && (
    reservation.roomTypeId ? room.roomTypeId === reservation.roomTypeId : room.type === reservation.roomType
  ));
  const selectedRoom = roomOptions.find((room) => room.id === selectedRoomId);
  const roomId = pendingAttempt?.roomId || reservation.roomId || selectedRoomId;
  const canConfirm = Boolean(pendingAttempt || (reservation.status === 'CONFIRMED' && roomId &&
    (reservation.roomId || (selectedRoom && !roomsQuery.isFetching && !roomsQuery.isError))));

  if (!isOpen) return null;

  const handleConfirmCheckIn = async () => {
    if (!canConfirm || submitting.current) return;
    if (pendingAttempt && isCheckInAttemptExpired(pendingAttempt)) {
      onAttemptChange(pendingAttempt, false);
      setErrorMessage('Yêu cầu đã quá 24 giờ. Vui lòng kiểm tra lại tình trạng đơn trước khi tiếp tục.');
      void queryClient.invalidateQueries({ queryKey: ['reservations'] });
      return;
    }
    const attempt: CheckInAttempt = {
      reservationId: reservation.id,
      roomId,
      roomNumber: pendingAttempt?.roomNumber || reservation.roomNumber || selectedRoom?.roomNumber,
      key: pendingAttempt?.key ?? generateIdempotencyKey(),
      savedAt: pendingAttempt?.savedAt ?? Date.now(),
    };
    if (!onAttemptChange(attempt, true)) {
      setErrorMessage('Không thể lưu lần nhận phòng trong tab này. Vui lòng bật bộ nhớ phiên rồi thử lại.');
      return;
    }
    submitting.current = true;
    setErrorMessage('');
    setLoading(true);
    try {
      const result = await stayService.checkIn(attempt.reservationId, attempt.roomId, attempt.key);
      onAttemptChange(attempt, false);
      onSuccess(result);
    } catch (error) {
      const apiError = isAxiosError<{ message?: string; code?: string }>(error) ? error : undefined;
      const response = apiError?.response;
      const conflict = response?.status === 409;
      const code = response?.data?.code;
      // A completed check-in is replayed before the backend checks the current reservation state.
      const resolvedConflict = conflict && (code === 'INVALID_OPERATION_STATE' || code === 'ILLEGAL_STATE_TRANSITION');
      const wasUncertain = Boolean(pendingAttempt && !pendingAttempt.awaitingAuth);
      const decision = classifyUncertainFailure({
        status: response?.status,
        code,
        wasUncertain,
        isFailureBeforePayment: (status) => status === 400 || status === 403 || status === 404 ||
          status === 409 || status === 422,
        isRetryResolvedFailure: () => resolvedConflict,
      });
      if (!decision.keep) onAttemptChange(attempt, false);
      else if (decision.reason === 'auth' && !wasUncertain) onAttemptChange({ ...attempt, awaitingAuth: true }, true);
      const message = conflict
        ? response.data?.message || 'Đơn đặt hoặc phòng vừa thay đổi. Vui lòng kiểm tra lại.'
        : error instanceof Error ? error.message : 'Không thể nhận phòng. Vui lòng thử lại.';
      if (conflict) {
        void roomsQuery.refetch();
        void queryClient.invalidateQueries({ queryKey: ['reservations'] });
      }
      if (pendingAttempt && resolvedConflict) {
        notify({ title: 'Không thể check-in', message, type: 'error' });
        onClose();
        return;
      }
      setErrorMessage(decision.keep && decision.reason === 'auth'
        ? 'Phiên đăng nhập đã hết. Đăng nhập lại cùng tài khoản để kiểm tra yêu cầu nhận phòng.'
        : message);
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
      {!reservation.roomId && !pendingAttempt && (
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
