import React, { useEffect, useId, useRef, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Modal } from '../../../components/common/Modal';
import { LuxuryInput } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { reservationService } from '../../../api/services/reservation.service';
import { Reservation } from '../../../types/reservation.types';
import { useNotification } from '../../../app/providers/NotificationProvider';

interface EditGuestModalProps {
  reservation: Reservation | null;
  onClose: () => void;
  onUpdated?: (updated: Reservation) => void;
}

interface FieldErrors {
  guestName?: string;
  guestPhone?: string;
  guestEmail?: string;
}

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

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
    return { status, message: 'Không thể cập nhật thông tin khách.' };
  }
  return { message: 'Không thể cập nhật thông tin khách.' };
}

export const EditGuestModal: React.FC<EditGuestModalProps> = ({
  reservation,
  onClose,
  onUpdated,
}) => {
  const queryClient = useQueryClient();
  const { notify } = useNotification();

  const nameId = useId();
  const phoneId = useId();
  const emailId = useId();
  const formId = useId();

  const inFlightRef = useRef(false);

  const [guestName, setGuestName] = useState('');
  const [guestPhone, setGuestPhone] = useState('');
  const [guestEmail, setGuestEmail] = useState('');
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [apiError, setApiError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (!reservation) return;
    setGuestName(reservation.guestInfo.fullName || '');
    setGuestPhone(reservation.guestInfo.phone || '');
    setGuestEmail(reservation.guestInfo.email || '');
    setFieldErrors({});
    setApiError(null);
    setSubmitting(false);
    inFlightRef.current = false;
  }, [reservation]);

  const validate = (): FieldErrors => {
    const errors: FieldErrors = {};
    if (!guestName.trim()) {
      errors.guestName = 'Vui lòng nhập họ tên khách hàng.';
    }
    if (!guestPhone.trim()) {
      errors.guestPhone = 'Vui lòng nhập số điện thoại.';
    }
    const trimmedEmail = guestEmail.trim();
    if (trimmedEmail && !EMAIL_PATTERN.test(trimmedEmail)) {
      errors.guestEmail = 'Email không đúng định dạng.';
    }
    return errors;
  };

  const handleSubmit = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!reservation || inFlightRef.current) return;

    const errors = validate();
    setFieldErrors(errors);
    if (Object.keys(errors).length > 0) {
      if (errors.guestName) document.getElementById(nameId)?.focus();
      else if (errors.guestPhone) document.getElementById(phoneId)?.focus();
      else if (errors.guestEmail) document.getElementById(emailId)?.focus();
      return;
    }

    inFlightRef.current = true;
    setSubmitting(true);
    setApiError(null);
    try {
      const updated = await reservationService.updateGuest(reservation.id, {
        guestName: guestName.trim(),
        guestPhone: guestPhone.trim(),
        guestEmail: guestEmail.trim(),
      });
      await queryClient.invalidateQueries({ queryKey: ['reservations'] });
      notify({
        title: 'Đã cập nhật thông tin khách',
        message: `Thông tin khách của đơn ${reservation.reservationCode} đã được lưu.`,
        type: 'success',
        addToCenter: true,
      });
      onUpdated?.(updated);
      onClose();
    } catch (err: unknown) {
      const { status, message } = extractApiError(err);
      setApiError(message);
      notify({
        title: 'Lỗi cập nhật thông tin khách',
        message,
        type: 'error',
      });
      if (status === 409) {
        queryClient.invalidateQueries({ queryKey: ['reservations'] });
        queryClient.invalidateQueries({ queryKey: ['rooms'] });
      }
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
      title={`Sửa thông tin khách - ${reservation?.reservationCode || ''}`}
      subtitle="Cập nhật họ tên, số điện thoại và email của khách đại diện (không thay đổi giá hay cọc)."
      maxWidth="480px"
      footer={
        <>
          <Button type="button" variant="outline" disabled={submitting} onClick={onClose}>
            Hủy
          </Button>
          <Button type="submit" form={formId} variant="primary" isLoading={submitting}>
            Lưu thông tin khách
          </Button>
        </>
      }
    >
      <form id={formId} onSubmit={handleSubmit} noValidate style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}>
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

        <div>
          <LuxuryInput
            id={nameId}
            name="guestName"
            label="Họ tên"
            requiredMark
            required
            autoComplete="name"
            value={guestName}
            aria-invalid={Boolean(fieldErrors.guestName)}
            aria-describedby={fieldErrors.guestName ? `${nameId}-error` : undefined}
            onChange={(e) => {
              setGuestName(e.target.value);
              if (fieldErrors.guestName) {
                setFieldErrors((prev) => ({ ...prev, guestName: undefined }));
              }
            }}
            placeholder="Nhập họ tên khách hàng"
          />
          {fieldErrors.guestName && (
            <p id={`${nameId}-error`} role="alert" style={{ margin: '5px 0 0', fontSize: '12px', color: '#ba1a1a' }}>
              {fieldErrors.guestName}
            </p>
          )}
        </div>

        <div>
          <LuxuryInput
            id={phoneId}
            name="guestPhone"
            label="Số điện thoại"
            requiredMark
            required
            type="tel"
            inputMode="numeric"
            autoComplete="tel"
            value={guestPhone}
            aria-invalid={Boolean(fieldErrors.guestPhone)}
            aria-describedby={fieldErrors.guestPhone ? `${phoneId}-error` : undefined}
            onChange={(e) => {
              setGuestPhone(e.target.value);
              if (fieldErrors.guestPhone) {
                setFieldErrors((prev) => ({ ...prev, guestPhone: undefined }));
              }
            }}
            placeholder="Nhập số điện thoại (9–11 chữ số)"
          />
          {fieldErrors.guestPhone && (
            <p id={`${phoneId}-error`} role="alert" style={{ margin: '5px 0 0', fontSize: '12px', color: '#ba1a1a' }}>
              {fieldErrors.guestPhone}
            </p>
          )}
        </div>

        <div>
          <LuxuryInput
            id={emailId}
            name="guestEmail"
            label="Email"
            type="email"
            autoComplete="email"
            autoCapitalize="none"
            spellCheck={false}
            value={guestEmail}
            aria-invalid={Boolean(fieldErrors.guestEmail)}
            aria-describedby={fieldErrors.guestEmail ? `${emailId}-error` : undefined}
            onChange={(e) => {
              setGuestEmail(e.target.value);
              if (fieldErrors.guestEmail) {
                setFieldErrors((prev) => ({ ...prev, guestEmail: undefined }));
              }
            }}
            placeholder="example@email.com (không bắt buộc)"
          />
          {fieldErrors.guestEmail && (
            <p id={`${emailId}-error`} role="alert" style={{ margin: '5px 0 0', fontSize: '12px', color: '#ba1a1a' }}>
              {fieldErrors.guestEmail}
            </p>
          )}
        </div>
      </form>
    </Modal>
  );
};
