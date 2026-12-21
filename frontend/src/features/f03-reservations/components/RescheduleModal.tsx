import React, { useEffect, useId, useRef, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Modal } from '../../../components/common/Modal';
import { LuxuryInput } from '../../../components/common/FormControls';
import { LuxuryDatePicker } from '../../../components/common/CalendarPicker';
import { Button } from '../../../components/common/Button';
import { buildRescheduleBody, reservationService } from '../../../api/services/reservation.service';
import { generateIdempotencyKey } from '../../../api/idempotencyHelper';
import {
  Reservation,
  RescheduleRequestBody,
  RescheduleReservationInput,
  RescheduleVoucherMode,
} from '../../../types/reservation.types';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { classifyActionFailure, describeKeptFailure } from '../reservationActionOutcome';
import {
  isPendingReservationActionExpired,
  StoredReservationActionAttempt,
} from '../pendingReservationActionStorage';

interface RescheduleModalProps {
  reservation: Reservation | null;
  pendingAction?: StoredReservationActionAttempt;
  onPendingAction: (
    attempt: Omit<StoredReservationActionAttempt, 'savedAt'> & { savedAt?: number },
  ) => boolean;
  onPendingActionResolved: (reservationId: string) => void;
  onSwitchToCancel?: (reservation: Reservation) => void;
  onClose: () => void;
  onRescheduled?: (updated: Reservation) => void;
}

type RetryMode = 'none' | 'retry' | 'in_progress';

interface InternalRescheduleAttempt {
  reservationId: string;
  key: string;
  body?: RescheduleRequestBody;
  savedAt?: number;
}

function formatVnd(amount?: number): string {
  if (typeof amount !== 'number' || !Number.isFinite(amount)) return '0 đ';
  return `${amount.toLocaleString('vi-VN')} đ`;
}

function extractApiError(err: unknown): { status?: number; code?: string; message: string } {
  if (typeof err === 'object' && err !== null) {
    const rec = err as {
      status?: unknown;
      code?: unknown;
      message?: unknown;
      response?: { status?: unknown; data?: { code?: unknown; message?: unknown } };
    };
    const status =
      typeof rec.response?.status === 'number'
        ? rec.response.status
        : typeof rec.status === 'number'
          ? rec.status
          : undefined;
    const code =
      typeof rec.response?.data?.code === 'string'
        ? rec.response.data.code
        : typeof rec.code === 'string'
          ? rec.code
          : undefined;
    const apiMessage = rec.response?.data?.message;
    if (typeof apiMessage === 'string' && apiMessage.trim()) {
      return { status, code, message: apiMessage };
    }
    if (typeof rec.message === 'string' && rec.message.trim()) {
      return { status, code, message: rec.message };
    }
    return { status, code, message: 'Không thể đổi lịch đặt phòng.' };
  }
  return { message: 'Không thể đổi lịch đặt phòng.' };
}

function bodyToInput(body: RescheduleRequestBody): RescheduleReservationInput {
  if (!('voucherCode' in body) || body.voucherCode === undefined) {
    return {
      checkInDate: body.checkInDate,
      checkOutDate: body.checkOutDate,
      voucherMode: 'KEEP',
    };
  }
  if (body.voucherCode === '') {
    return {
      checkInDate: body.checkInDate,
      checkOutDate: body.checkOutDate,
      voucherMode: 'REMOVE',
    };
  }
  return {
    checkInDate: body.checkInDate,
    checkOutDate: body.checkOutDate,
    voucherMode: 'CUSTOM',
    voucherCode: body.voucherCode,
  };
}

export const RescheduleModal: React.FC<RescheduleModalProps> = ({
  reservation,
  pendingAction,
  onPendingAction,
  onPendingActionResolved,
  onSwitchToCancel,
  onClose,
  onRescheduled,
}) => {
  const queryClient = useQueryClient();
  const { notify } = useNotification();

  const formId = useId();
  const voucherInputId = useId();
  const radioName = useId();

  const attemptRef = useRef<InternalRescheduleAttempt | null>(null);
  const inFlightRef = useRef(false);
  const openedReservationIdRef = useRef<string | null>(null);

  const [checkInDate, setCheckInDate] = useState('');
  const [checkOutDate, setCheckOutDate] = useState('');
  const [voucherMode, setVoucherMode] = useState<RescheduleVoucherMode>('KEEP');
  const [customVoucherCode, setCustomVoucherCode] = useState('');
  const [apiError, setApiError] = useState<string | null>(null);
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [hasUncertainAttempt, setHasUncertainAttempt] = useState(false);
  // Review PR #37 vòng 4: bản ghi đang giữ là do 401 ở lần gửi đầu ("chờ đăng nhập"), chưa phải lần gửi chưa rõ kết quả.
  const [awaitingAuth, setAwaitingAuth] = useState(false);
  const [retryMode, setRetryMode] = useState<RetryMode>('none');

  const existingVoucherCode = reservation?.snapVoucherCode?.trim() || '';
  const hasExistingVoucher = Boolean(existingVoucherCode);
  const matchingPending =
    reservation && pendingAction && pendingAction.reservationId === reservation.id
      ? pendingAction
      : undefined;
  const blockedByPendingCancel = Boolean(matchingPending && matchingPending.action === 'cancel');

  useEffect(() => {
    if (!reservation) {
      openedReservationIdRef.current = null;
      attemptRef.current = null;
      setHasUncertainAttempt(false);
      setAwaitingAuth(false);
      setRetryMode('none');
      setApiError(null);
      setFieldError(null);
      return;
    }

    const isNewOpen = openedReservationIdRef.current !== reservation.id;
    if (!isNewOpen) return;
    openedReservationIdRef.current = reservation.id;

    setApiError(null);
    setFieldError(null);
    setSubmitting(false);
    inFlightRef.current = false;

    if (matchingPending && matchingPending.action === 'reschedule' && matchingPending.body) {
      const restoredInput = bodyToInput(matchingPending.body);
      setCheckInDate(restoredInput.checkInDate);
      setCheckOutDate(restoredInput.checkOutDate);
      setVoucherMode(restoredInput.voucherMode);
      setCustomVoucherCode(restoredInput.voucherCode ?? '');
      attemptRef.current = {
        reservationId: reservation.id,
        key: matchingPending.key,
        body: matchingPending.body,
        savedAt: matchingPending.savedAt,
      };
      setHasUncertainAttempt(true);
      setAwaitingAuth(matchingPending.awaitingAuth === true);
      setRetryMode('retry');
      return;
    }

    setCheckInDate(reservation.checkInDate);
    setCheckOutDate(reservation.checkOutDate);
    setVoucherMode('KEEP');
    setCustomVoucherCode('');
    attemptRef.current = {
      reservationId: reservation.id,
      key: generateIdempotencyKey(),
    };
    setHasUncertainAttempt(false);
      setAwaitingAuth(false);
    setRetryMode('none');
  }, [reservation, matchingPending]);

  const resetFreshAttempt = () => {
    if (!reservation) return;
    attemptRef.current = {
      reservationId: reservation.id,
      key: generateIdempotencyKey(),
    };
  };

  const handleCheckInChange = (nextDate: string) => {
    if (hasUncertainAttempt) return;
    setCheckInDate(nextDate);
    setFieldError(null);
    resetFreshAttempt();
  };

  const handleCheckOutChange = (nextDate: string) => {
    if (hasUncertainAttempt) return;
    setCheckOutDate(nextDate);
    setFieldError(null);
    resetFreshAttempt();
  };

  const handleVoucherModeChange = (nextMode: RescheduleVoucherMode) => {
    if (hasUncertainAttempt) return;
    setVoucherMode(nextMode);
    setFieldError(null);
    resetFreshAttempt();
  };

  const handleCustomVoucherChange = (value: string) => {
    if (hasUncertainAttempt) return;
    setCustomVoucherCode(value);
    setFieldError(null);
    resetFreshAttempt();
  };

  const handleSubmit = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!reservation || inFlightRef.current || blockedByPendingCancel) return;

    // Bản ghi "chờ đăng nhập" được gửi lại cùng key, cùng body nhưng phân loại như lần gửi đầu.
    const wasUncertain = hasUncertainAttempt && !awaitingAuth;
    if (!attemptRef.current) {
      attemptRef.current = {
        reservationId: reservation.id,
        key: generateIdempotencyKey(),
      };
    }
    const attempt = attemptRef.current;

    // BR-90: Kiểm tra hạn 24 giờ ngay trước khi thử lại
    if (typeof attempt.savedAt === 'number' && isPendingReservationActionExpired(attempt.savedAt)) {
      onPendingActionResolved(reservation.id);
      attemptRef.current = {
        reservationId: reservation.id,
        key: generateIdempotencyKey(),
      };
      setHasUncertainAttempt(false);
      setAwaitingAuth(false);
      setRetryMode('none');
      setApiError(
        'Lần thao tác trước đã quá 24 giờ nên khóa không còn hiệu lực. Đã tải lại danh sách đơn.',
      );
      void queryClient.invalidateQueries({ queryKey: ['reservations'] });
      void queryClient.invalidateQueries({ queryKey: ['rooms'] });
      return;
    }

    let requestBody: RescheduleRequestBody;
    if (hasUncertainAttempt && attempt.body) {
      requestBody = attempt.body;
    } else {
      if (!checkInDate || !checkOutDate) {
        setFieldError('Vui lòng chọn đầy đủ ngày nhận phòng và ngày trả phòng.');
        return;
      }
      if (voucherMode === 'CUSTOM' && !customVoucherCode.trim()) {
        setFieldError('Vui lòng nhập mã khuyến mãi.');
        return;
      }
      requestBody = buildRescheduleBody({
        checkInDate,
        checkOutDate,
        voucherMode,
        voucherCode: voucherMode === 'CUSTOM' ? customVoucherCode.trim() : undefined,
      });
      attempt.body = requestBody;
    }

    if (typeof attempt.savedAt !== 'number') {
      attempt.savedAt = Date.now();
    }

    const attemptSnapshot: StoredReservationActionAttempt = {
      reservationId: reservation.id,
      action: 'reschedule',
      key: attempt.key,
      body: requestBody,
      savedAt: attempt.savedAt,
    };

    // Write-ahead vào sessionStorage trước khi gửi (BR-90, BR-91)
    const persisted = onPendingAction(attemptSnapshot);
    if (!persisted && !wasUncertain) {
      attempt.savedAt = undefined;
      setApiError(
        'Không lưu được thông tin lần thao tác trên trình duyệt (sessionStorage bị chặn hoặc đầy). Chưa gửi yêu cầu để tránh mất khóa thanh toán.',
      );
      return;
    }

    inFlightRef.current = true;
    setSubmitting(true);
    setApiError(null);
    setFieldError(null);

    try {
      const updated = await reservationService.rescheduleReservation(
        reservation.id,
        bodyToInput(requestBody),
        attempt.key,
      );
      onPendingActionResolved(reservation.id);
      setHasUncertainAttempt(false);
      setAwaitingAuth(false);
      setRetryMode('none');
      attemptRef.current = null;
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
      const { status, code, message } = extractApiError(err);
      // Quy tắc chốt ở PR #37: chỉ xóa lần gửi khi có 2xx, hết 24 giờ, hoặc lần gửi đầu gặp lỗi chắc chắn xảy ra
      // trước bước tiền (xem reservationActionOutcome.ts). Thay cho các nhánh liệt kê từng mã của vòng trước.
      const decision = classifyActionFailure({ status, code, wasUncertain });

      if (decision.keep) {
        // 401 khi chưa có gì mơ hồ: lưu là "chờ đăng nhập". Mọi trường hợp giữ khác: lần gửi chưa rõ kết quả.
        const awaitingAuthNow = decision.reason === 'auth' && !wasUncertain;
        setHasUncertainAttempt(true);
        setAwaitingAuth(awaitingAuthNow);
        setRetryMode(decision.retryMode);
        onPendingAction(awaitingAuthNow ? { ...attemptSnapshot, awaitingAuth: true } : attemptSnapshot);
        const keptMessage = describeKeptFailure(decision, status, message, 'đổi lịch');
        setApiError(keptMessage);
        if (decision.reason !== 'in_progress') {
          notify({
            title: 'Đổi lịch chưa hoàn tất',
            message: keptMessage,
            type: 'error',
          });
        }
      } else if (status === 409) {
        // Lần gửi đầu nhận 409 xảy ra trước bước tiền (INVALID_OPERATION_STATE, ROOM_NOT_AVAILABLE)
        onPendingActionResolved(reservation.id);
        setHasUncertainAttempt(false);
      setAwaitingAuth(false);
        setRetryMode('none');
        resetFreshAttempt();
        queryClient.invalidateQueries({ queryKey: ['reservations'] });
        queryClient.invalidateQueries({ queryKey: ['rooms'] });
        setApiError(message);
        notify({
          title: 'Lỗi đổi lịch đặt phòng',
          message,
          type: 'error',
        });
      } else {
        // Lần gửi đầu nhận 400, 403, 404, 422 kiểm dữ liệu (trước bước tiền) -> xóa bản ghi, sinh key mới
        onPendingActionResolved(reservation.id);
        setHasUncertainAttempt(false);
      setAwaitingAuth(false);
        setRetryMode('none');
        resetFreshAttempt();
        setApiError(message);
        notify({
          title: 'Lỗi đổi lịch đặt phòng',
          message,
          type: 'error',
        });
      }
    } finally {
      inFlightRef.current = false;
      setSubmitting(false);
    }
  };

  const inputsDisabled = submitting || hasUncertainAttempt || blockedByPendingCancel;
  const confirmButtonLabel =
    retryMode === 'in_progress'
      ? 'Kiểm tra lại'
      : retryMode === 'retry'
        ? 'Thử lại'
        : 'Xác nhận đổi lịch';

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
          {blockedByPendingCancel && reservation ? (
            <Button
              type="button"
              variant="primary"
              onClick={() => {
                onClose();
                onSwitchToCancel?.(reservation);
              }}
            >
              Mở lại hủy đơn
            </Button>
          ) : (
            <Button type="submit" form={formId} variant="primary" isLoading={submitting}>
              {confirmButtonLabel}
            </Button>
          )}
        </>
      }
    >
      <form id={formId} onSubmit={handleSubmit} noValidate style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
        {blockedByPendingCancel && (
          <div
            role="alert"
            style={{
              padding: '10px 14px',
              borderRadius: '8px',
              backgroundColor: '#fef3c7',
              border: '1px solid #fde68a',
              color: '#92400e',
              fontSize: '13px',
              fontWeight: 500,
            }}
          >
            Đơn đang có lần hủy chưa rõ kết quả, hãy thử lại thao tác đó trước.
          </div>
        )}

        {hasUncertainAttempt && !blockedByPendingCancel && (
          <div
            role="status"
            style={{
              padding: '10px 14px',
              borderRadius: '8px',
              backgroundColor: '#fef3c7',
              border: '1px solid #fde68a',
              color: '#92400e',
              fontSize: '13px',
              fontWeight: 500,
            }}
          >
            {awaitingAuth
              ? <>Lần đổi lịch trước bị từ chối vì phiên đăng nhập đã hết nên chưa được xử lý. Bấm &quot;{confirmButtonLabel}&quot; để gửi lại đúng yêu cầu cũ.</>
              : <>Lần đổi lịch trước chưa có kết quả xác nhận. Bấm &quot;{confirmButtonLabel}&quot; để gửi lại đúng khóa và dữ liệu cũ.</>}
          </div>
        )}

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
            disabled={inputsDisabled}
          />
          <LuxuryDatePicker
            label="Ngày trả phòng mới"
            requiredMark
            value={checkOutDate}
            onChange={handleCheckOutChange}
            disabled={inputsDisabled}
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
                <label style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: '13.5px', color: '#362118', cursor: inputsDisabled ? 'not-allowed' : 'pointer' }}>
                  <input
                    type="radio"
                    name={radioName}
                    value="KEEP"
                    checked={voucherMode === 'KEEP'}
                    disabled={inputsDisabled}
                    onChange={() => handleVoucherModeChange('KEEP')}
                  />
                  <span>Giữ mã hiện tại ({existingVoucherCode})</span>
                </label>

                <label style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: '13.5px', color: '#362118', cursor: inputsDisabled ? 'not-allowed' : 'pointer' }}>
                  <input
                    type="radio"
                    name={radioName}
                    value="REMOVE"
                    checked={voucherMode === 'REMOVE'}
                    disabled={inputsDisabled}
                    onChange={() => handleVoucherModeChange('REMOVE')}
                  />
                  <span>Gỡ mã</span>
                </label>

                <label style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: '13.5px', color: '#362118', cursor: inputsDisabled ? 'not-allowed' : 'pointer' }}>
                  <input
                    type="radio"
                    name={radioName}
                    value="CUSTOM"
                    checked={voucherMode === 'CUSTOM'}
                    disabled={inputsDisabled}
                    onChange={() => handleVoucherModeChange('CUSTOM')}
                  />
                  <span>Dùng mã khác</span>
                </label>
              </>
            ) : (
              <>
                <label style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: '13.5px', color: '#362118', cursor: inputsDisabled ? 'not-allowed' : 'pointer' }}>
                  <input
                    type="radio"
                    name={radioName}
                    value="KEEP"
                    checked={voucherMode === 'KEEP'}
                    disabled={inputsDisabled}
                    onChange={() => handleVoucherModeChange('KEEP')}
                  />
                  <span>Không dùng mã</span>
                </label>

                {hasUncertainAttempt && voucherMode === 'REMOVE' && (
                  <label style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: '13.5px', color: '#362118', cursor: 'not-allowed' }}>
                    <input
                      type="radio"
                      name={radioName}
                      value="REMOVE"
                      checked
                      disabled
                      readOnly
                    />
                    <span>Gỡ mã</span>
                  </label>
                )}

                <label style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: '13.5px', color: '#362118', cursor: inputsDisabled ? 'not-allowed' : 'pointer' }}>
                  <input
                    type="radio"
                    name={radioName}
                    value="CUSTOM"
                    checked={voucherMode === 'CUSTOM'}
                    disabled={inputsDisabled}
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
                  disabled={inputsDisabled}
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
