import React, { useEffect, useId, useRef, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Modal } from '../../../components/common/Modal';
import { LuxuryInput } from '../../../components/common/FormControls';
import { LuxuryDatePicker } from '../../../components/common/CalendarPicker';
import { Button } from '../../../components/common/Button';
import { reservationService } from '../../../api/services/reservation.service';
import { generateIdempotencyKey } from '../../../api/idempotencyHelper';
import { Reservation, RescheduleVoucherMode } from '../../../types/reservation.types';
import { useNotification } from '../../../app/providers/NotificationProvider';

interface RescheduleModalProps {
  reservation: Reservation | null;
  onClose: () => void;
  onRescheduled?: (updated: Reservation) => void;
}

function formatVnd(amount?: number): string {
  if (typeof amount !== 'number' || !Number.isFinite(amount)) return '0 đ';
  return `${amount.toLocaleString('vi-VN')} đ`;
}

function extractApiError(err: unknown): { status?: number; message: string } {
  if (typeof err === 'object' && err !== null) {
    const rec = err as {
      status?: unknown;
      message?: unknown;
      response?: { status?: unknown; data?: { message?: unknown } };
    };
    const status =
      typeof rec.response?.status === 'number'
        ? rec.response.status
        : typeof rec.status === 'number'
          ? rec.status
          : undefined;
    const apiMessage = rec.response?.data?.message;
    if (typeof apiMessage === 'string' && apiMessage.trim()) {
      return { status, message: apiMessage };
    }
    if (typeof rec.message === 'string' && rec.message.trim()) {
      return { status, message: rec.message };
    }
    return { status, message: 'Không thể đổi lịch đặt phòng.' };
  }
  return { message: 'Không thể đổi lịch đặt phòng.' };
}

export const RescheduleModal: React.FC<RescheduleModalProps> = ({
  reservation,
  onClose,
  onRescheduled,
}) => {
  const queryClient = useQueryClient();
  const { notify } = useNotification();

  const formId = useId();
  const voucherInputId = useId();
  const radioName = useId();

  const idempotencyKeyRef = useRef<string>('');
  const inFlightRef = useRef(false);

  const [checkInDate, setCheckInDate] = useState('');
  const [checkOutDate, setCheckOutDate] = useState('');
  const [voucherMode, setVoucherMode] = useState<RescheduleVoucherMode>('KEEP');
  const [customVoucherCode, setCustomVoucherCode] = useState('');
  const [apiError, setApiError] = useState<string | null>(null);
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const existingVoucherCode = reservation?.snapVoucherCode?.trim() || '';
  const hasExistingVoucher = Boolean(existingVoucherCode);

  useEffect(() => {
    if (!reservation) {
      idempotencyKeyRef.current = '';
      return;
    }
    setCheckInDate(reservation.checkInDate);
    setCheckOutDate(reservation.checkOutDate);
    setVoucherMode('KEEP');
    setCustomVoucherCode('');
    setApiError(null);
    setFieldError(null);
    setSubmitting(false);
    inFlightRef.current = false;
    idempotencyKeyRef.current = generateIdempotencyKey();
  }, [reservation]);

  const resetIdempotencyKey = () => {
    idempotencyKeyRef.current = generateIdempotencyKey();
  };

  const handleCheckInChange = (nextDate: string) => {
    setCheckInDate(nextDate);
    setFieldError(null);
    resetIdempotencyKey();
  };

  const handleCheckOutChange = (nextDate: string) => {
    setCheckOutDate(nextDate);
    setFieldError(null);
    resetIdempotencyKey();
  };

  const handleVoucherModeChange = (nextMode: RescheduleVoucherMode) => {
    setVoucherMode(nextMode);
    setFieldError(null);
    resetIdempotencyKey();
  };

  const handleCustomVoucherChange = (value: string) => {
    setCustomVoucherCode(value);
    setFieldError(null);
    resetIdempotencyKey();
  };

  const handleSubmit = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!reservation || inFlightRef.current) return;

    if (!checkInDate || !checkOutDate) {
      setFieldError('Vui lòng chọn đầy đủ ngày nhận phòng và ngày trả phòng.');
      return;
    }
    if (voucherMode === 'CUSTOM' && !customVoucherCode.trim()) {
      setFieldError('Vui lòng nhập mã khuyến mãi.');
      return;
    }

    if (!idempotencyKeyRef.current) {
      idempotencyKeyRef.current = generateIdempotencyKey();
    }

    inFlightRef.current = true;
    setSubmitting(true);
    setApiError(null);
    setFieldError(null);

    try {
      const updated = await reservationService.rescheduleReservation(
        reservation.id,
        {
          checkInDate,
          checkOutDate,
          voucherMode,
          voucherCode: voucherMode === 'CUSTOM' ? customVoucherCode.trim() : undefined,
        },
        idempotencyKeyRef.current,
      );
      await queryClient.invalidateQueries({ queryKey: ['reservations'] });
      await queryClient.invalidateQueries({ queryKey: ['rooms'] });
      notify({
        title: `Đã đổi lịch đơn ${reservation.reservationCode}`,
        message: `Cọc yêu cầu mới: ${formatVnd(updated.depositRequired)} • Cọc đã thu: ${formatVnd(updated.depositPaid)}. Phòng đã gán trước (nếu có) đã được bỏ gán.`,
        type: 'success',
        addToCenter: true,
      });
      onRescheduled?.(updated);
      onClose();
    } catch (err: unknown) {
      const { status, message } = extractApiError(err);
      if (status && status >= 400 && status < 500) {
        // 4xx -> sinh key mới cho lần gửi kế tiếp (BR-90)
        resetIdempotencyKey();
      }
      if (status === 409) {
        queryClient.invalidateQueries({ queryKey: ['reservations'] });
        queryClient.invalidateQueries({ queryKey: ['rooms'] });
      }
      setApiError(message);
      notify({
        title: 'Lỗi đổi lịch đặt phòng',
        message,
        type: 'error',
      });
    } finally {
      inFlightRef.current = false;
      setSubmitting(false);
    }
  };

  return (
    <Modal
      isOpen={Boolean(reservation)}
      onClose={() => {
        if (!submitting) onClose();
      }}
      title={`Đổi lịch đặt phòng - ${reservation?.reservationCode || ''}`}
      subtitle="Chỉ thay đổi ngày lưu trú và mã khuyến mãi. Phòng đã gán trước (nếu có) sẽ tự động bỏ gán."
      maxWidth="520px"
      footer={
        <>
          <Button type="button" variant="outline" disabled={submitting} onClick={onClose}>
            Hủy
          </Button>
          <Button type="submit" form={formId} variant="primary" isLoading={submitting}>
            Xác nhận đổi lịch
          </Button>
        </>
      }
    >
      <form id={formId} onSubmit={handleSubmit} noValidate style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
        {apiError && (
          <div
            role="alert"
            style={{
              padding: '10px 12px',
              borderRadius: '8px',
              backgroundColor: '#fef2f2',
              border: '1px solid #fecaca',
              color: '#991b1b',
              fontSize: '13px',
            }}
          >
            {apiError}
          </div>
        )}

        {fieldError && (
          <div
            role="alert"
            style={{
              padding: '8px 12px',
              borderRadius: '8px',
              backgroundColor: '#fff7ed',
              border: '1px solid #fed7aa',
              color: '#9a3412',
              fontSize: '12.5px',
            }}
          >
            {fieldError}
          </div>
        )}

        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px' }}>
          <LuxuryDatePicker
            label="Ngày nhận phòng mới"
            requiredMark
            value={checkInDate}
            onChange={handleCheckInChange}
            disabled={submitting}
          />
          <LuxuryDatePicker
            label="Ngày trả phòng mới"
            requiredMark
            value={checkOutDate}
            onChange={handleCheckOutChange}
            disabled={submitting}
          />
        </div>

        <fieldset
          style={{
            border: '1px solid #eadfd0',
            borderRadius: '10px',
            padding: '12px 14px',
            margin: 0,
            backgroundColor: '#f7f2e9',
          }}
        >
          <legend style={{ fontSize: '12px', fontWeight: 700, color: '#482e24', padding: '0 6px' }}>
            Mã khuyến mãi
          </legend>

          <div style={{ display: 'flex', flexDirection: 'column', gap: '10px', marginTop: '4px' }}>
            {hasExistingVoucher ? (
              <>
                <label style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: '13.5px', color: '#362118', cursor: 'pointer' }}>
                  <input
                    type="radio"
                    name={radioName}
                    value="KEEP"
                    checked={voucherMode === 'KEEP'}
                    disabled={submitting}
                    onChange={() => handleVoucherModeChange('KEEP')}
                  />
                  <span>Giữ mã hiện tại ({existingVoucherCode})</span>
                </label>

                <label style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: '13.5px', color: '#362118', cursor: 'pointer' }}>
                  <input
                    type="radio"
                    name={radioName}
                    value="REMOVE"
                    checked={voucherMode === 'REMOVE'}
                    disabled={submitting}
                    onChange={() => handleVoucherModeChange('REMOVE')}
                  />
                  <span>Gỡ mã</span>
                </label>

                <label style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: '13.5px', color: '#362118', cursor: 'pointer' }}>
                  <input
                    type="radio"
                    name={radioName}
                    value="CUSTOM"
                    checked={voucherMode === 'CUSTOM'}
                    disabled={submitting}
                    onChange={() => handleVoucherModeChange('CUSTOM')}
                  />
                  <span>Dùng mã khác</span>
                </label>
              </>
            ) : (
              <>
                <label style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: '13.5px', color: '#362118', cursor: 'pointer' }}>
                  <input
                    type="radio"
                    name={radioName}
                    value="KEEP"
                    checked={voucherMode === 'KEEP'}
                    disabled={submitting}
                    onChange={() => handleVoucherModeChange('KEEP')}
                  />
                  <span>Không dùng mã</span>
                </label>

                <label style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: '13.5px', color: '#362118', cursor: 'pointer' }}>
                  <input
                    type="radio"
                    name={radioName}
                    value="CUSTOM"
                    checked={voucherMode === 'CUSTOM'}
                    disabled={submitting}
                    onChange={() => handleVoucherModeChange('CUSTOM')}
                  />
                  <span>Dùng mã khác</span>
                </label>
              </>
            )}

            {voucherMode === 'CUSTOM' && (
              <div style={{ marginTop: '4px' }}>
                <LuxuryInput
                  id={voucherInputId}
                  name="voucherCode"
                  label="Nhập mã khuyến mãi"
                  requiredMark
                  autoCapitalize="characters"
                  spellCheck={false}
                  value={customVoucherCode}
                  disabled={submitting}
                  onChange={(e) => handleCustomVoucherChange(e.target.value)}
                  placeholder="Ví dụ: OFF300K, SALE10..."
                />
              </div>
            )}
          </div>
        </fieldset>
      </form>
    </Modal>
  );
};
