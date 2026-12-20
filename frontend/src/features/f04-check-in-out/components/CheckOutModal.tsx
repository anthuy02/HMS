import React, { useEffect, useRef, useState } from 'react';
import { Link, useInRouterContext } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { generateIdempotencyKey } from '../../../api/idempotencyHelper';
import { Reservation } from '../../../types/reservation.types';
import { stayService, type CheckOutResult, type StayApiError } from '../../../api/services/stay.service';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';
import {
  InvoiceBreakdownTable,
  formatDateTimeVNUtc7,
  formatVnd,
  getSettlementBranch,
} from '../../f05-billing/components/InvoiceBreakdownTable';

interface CheckOutModalProps {
  isOpen: boolean;
  reservation: Reservation;
  onClose: () => void;
  onSuccess?: (result: CheckOutResult) => void;
}

interface CheckoutAttempt {
  reservationId: string;
  amountDue: number;
  key: string;
  dataUpdatedAt: number;
}

function getErrorStatus(error: unknown): number | undefined {
  if (typeof error === 'object' && error !== null) {
    const candidate = error as StayApiError & { response?: { status?: number } };
    if (typeof candidate.status === 'number') return candidate.status;
    if (typeof candidate.response?.status === 'number') return candidate.response.status;
  }
  return undefined;
}

function getErrorMessage(error: unknown, fallback: string): string {
  if (error instanceof Error && error.message.trim()) return error.message;
  return fallback;
}

export const CheckOutModal: React.FC<CheckOutModalProps> = ({ isOpen, reservation, onClose }) => {
  const queryClient = useQueryClient();
  const { notify } = useNotification();
  const inRouter = useInRouterContext();

  const [isSubmitting, setIsSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState('');
  const [canRetrySameKey, setCanRetrySameKey] = useState(false);
  const [successResult, setSuccessResult] = useState<CheckOutResult | null>(null);

  const submittingRef = useRef(false);
  const attemptRef = useRef<CheckoutAttempt | null>(null);

  const balanceQuery = useQuery({
    queryKey: ['interim-balance', reservation.id],
    queryFn: () => stayService.getInterimBalance(reservation.id),
    enabled: isOpen && !successResult,
    refetchOnMount: 'always',
    // BR-91: mạng có lại sau lỗi không được tự tải lại bản xem trước, vì sẽ sinh key mới cho lần "Thử lại".
    refetchOnReconnect: false,
    refetchOnWindowFocus: false,
    retry: false,
    staleTime: 0,
    gcTime: 0,
  });

  const preview = balanceQuery.data ?? null;

  // BR-90: Sinh Idempotency-Key khi tải xong bản xem trước, gắn với amountDue của bản xem trước đó.
  useEffect(() => {
    if (!isOpen) {
      attemptRef.current = null;
      return;
    }
    if (!preview || balanceQuery.dataUpdatedAt === 0) return;

    const current = attemptRef.current;
    // BR-90, BR-91: đang chờ "Thử lại" sau 502/504/lỗi mạng thì giữ nguyên key và body của lần gửi dở,
    // kể cả khi bản xem trước được tải lại vì lý do khác. Chỉ 422 (đã tắt cờ chờ thử lại) mới sinh key mới.
    if (current && current.reservationId === reservation.id && canRetrySameKey) return;
    if (
      !current ||
      current.reservationId !== reservation.id ||
      current.dataUpdatedAt !== balanceQuery.dataUpdatedAt
    ) {
      attemptRef.current = {
        reservationId: reservation.id,
        amountDue: preview.amountDue,
        key: generateIdempotencyKey(),
        dataUpdatedAt: balanceQuery.dataUpdatedAt,
      };
      setCanRetrySameKey(false);
    }
  }, [isOpen, preview, balanceQuery.dataUpdatedAt, reservation.id, canRetrySameKey]);

  // Đóng modal thì bỏ key.
  useEffect(() => {
    return () => {
      attemptRef.current = null;
    };
  }, []);

  if (!isOpen) return null;

  const branch = preview ? getSettlementBranch(preview.amountDue) : null;

  const invalidateFrontDeskAndBilling = (invoiceId?: string) => {
    void queryClient.invalidateQueries({ queryKey: ['reservations'] });
    void queryClient.invalidateQueries({ queryKey: ['rooms'] });
    void queryClient.invalidateQueries({ queryKey: ['cleaning-tasks'] });
    void queryClient.invalidateQueries({ queryKey: ['invoices'] });
    void queryClient.invalidateQueries({ queryKey: ['invoice-by-reservation', reservation.id] });
    if (invoiceId) {
      void queryClient.invalidateQueries({ queryKey: ['invoice', invoiceId] });
    }
  };

  const handleClose = () => {
    if (submittingRef.current) return;
    attemptRef.current = null;
    onClose();
  };

  const handleConfirmCheckout = async () => {
    if (submittingRef.current || !preview || !attemptRef.current) return;

    const attempt = attemptRef.current;
    const payload = attempt.amountDue > 0 ? { paymentAmount: attempt.amountDue } : {};

    submittingRef.current = true;
    setIsSubmitting(true);
    setErrorMessage('');

    try {
      const result = await stayService.checkOut(reservation.id, payload, attempt.key);
      setCanRetrySameKey(false);
      setSuccessResult(result);
      invalidateFrontDeskAndBilling(result.invoiceId);
      notify({
        title: 'Check-out thành công',
        message: `Đã phát hành hóa đơn ${result.invoiceNumber}.`,
        type: 'success',
        addToCenter: true,
        link: result.invoiceId ? `/billing/${result.invoiceId}` : undefined,
      });
    } catch (error) {
      const status = getErrorStatus(error);
      const message = getErrorMessage(error, 'Không thể hoàn tất trả phòng. Vui lòng thử lại.');

      if (status === 422) {
        // BR-87, BR-91: Số tiền thay đổi -> tải lại bản xem trước và sinh key mới, chờ xác nhận lại.
        setCanRetrySameKey(false);
        setErrorMessage(`${message} Đã cập nhật lại bản xem trước, vui lòng xác nhận lại với số tiền mới.`);
        void balanceQuery.refetch();
      } else if (status === 409) {
        // BR-90: 409 -> hiển thị message, đóng modal, làm mới dữ liệu bàn lễ tân.
        notify({
          title: 'Không thể check-out',
          message,
          type: 'error',
        });
        invalidateFrontDeskAndBilling();
        attemptRef.current = null;
        submittingRef.current = false;
        setIsSubmitting(false);
        onClose();
        return;
      } else if (status === undefined || status === 502 || status === 504 || status >= 500) {
        // BR-90, BR-91: Lỗi 502/504/5xx/mạng -> nút "Thử lại" dùng đúng key và body cũ, không tải lại preview.
        setCanRetrySameKey(true);
        setErrorMessage(message);
      } else {
        setCanRetrySameKey(false);
        setErrorMessage(message);
      }
    } finally {
      submittingRef.current = false;
      setIsSubmitting(false);
    }
  };

  if (successResult) {
    const invoiceHref = `/billing/${encodeURIComponent(successResult.invoiceId)}`;
    const settledLabel =
      successResult.amountDue > 0
        ? `Đã thu thêm: ${formatVnd(successResult.amountDue)}`
        : successResult.amountDue < 0
          ? `Đã hoàn khách: ${formatVnd(Math.abs(successResult.amountDue))}`
          : 'Không phát sinh thanh toán';

    return (
      <Modal
        isOpen={isOpen}
        onClose={handleClose}
        title={`Check-out thành công · Phòng ${reservation.roomNumber || ''}`}
        badge="ISSUED"
        subtitle={`Mã đơn: ${successResult.reservationCode} • Phòng chuyển sang CLEANING`}
        maxWidth="520px"
        footer={
          <>
            {inRouter ? (
              <Link
                to={invoiceHref}
                onClick={handleClose}
                style={{
                  display: 'inline-flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  padding: '9px 18px',
                  height: '40px',
                  borderRadius: '8px',
                  backgroundColor: '#482e24',
                  color: '#f8f5ec',
                  fontSize: '13.5px',
                  fontWeight: 600,
                  textDecoration: 'none',
                  boxSizing: 'border-box',
                }}
              >
                Xem hóa đơn
              </Link>
            ) : (
              <a
                href={invoiceHref}
                style={{
                  display: 'inline-flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  padding: '9px 18px',
                  height: '40px',
                  borderRadius: '8px',
                  backgroundColor: '#482e24',
                  color: '#f8f5ec',
                  fontSize: '13.5px',
                  fontWeight: 600,
                  textDecoration: 'none',
                  boxSizing: 'border-box',
                }}
              >
                Xem hóa đơn
              </a>
            )}
            <Button variant="outline" onClick={handleClose}>
              Đóng
            </Button>
          </>
        }
      >
        <div
          role="status"
          style={{
            padding: '12px 14px',
            backgroundColor: '#f0fdf4',
            border: '1px solid #bbf7d0',
            borderRadius: '10px',
            color: '#15803d',
            fontSize: '13.5px',
            fontWeight: 600,
          }}
        >
          Đã hoàn tất check-out và phát hành hóa đơn {successResult.invoiceNumber}.
        </div>

        <ModalSection title="Thông tin hóa đơn đã phát hành">
          <dl
            style={{
              display: 'grid',
              gridTemplateColumns: '1fr auto',
              gap: '10px 16px',
              margin: 0,
              fontSize: '13.5px',
              color: '#362118',
            }}
          >
            <dt style={{ color: '#6d5b52' }}>Số hóa đơn</dt>
            <dd style={{ margin: 0, fontWeight: 700 }}>{successResult.invoiceNumber}</dd>

            <dt style={{ color: '#6d5b52' }}>Tổng tiền</dt>
            <dd style={{ margin: 0, fontWeight: 700 }}>{formatVnd(successResult.totalAmount)}</dd>

            <dt style={{ color: '#6d5b52' }}>Quyết toán</dt>
            <dd style={{ margin: 0, fontWeight: 700 }}>{settledLabel}</dd>
          </dl>
        </ModalSection>
      </Modal>
    );
  }

  const previewErrorMessage = balanceQuery.isError
    ? getErrorMessage(balanceQuery.error, 'Không thể tải số dư tạm tính.')
    : '';
  const canConfirm = Boolean(preview && !balanceQuery.isFetching && !balanceQuery.isError && !isSubmitting);
  const confirmButtonLabel = canRetrySameKey
    ? 'Thử lại'
    : branch
      ? branch.buttonLabel
      : 'Check-out';

  return (
    <Modal
      isOpen={isOpen}
      onClose={handleClose}
      title={`Trả Phòng ${reservation.roomNumber || ''} & Quyết toán`}
      badge="BR-50 • BR-84"
      subtitle={`Khách hàng: ${reservation.guestInfo.fullName}${preview?.asOf ? ` • Tính đến ${formatDateTimeVNUtc7(preview.asOf)}` : ''}`}
      maxWidth="560px"
      footer={
        <>
          <Button variant="outline" onClick={handleClose} disabled={isSubmitting}>
            Hủy
          </Button>
          <Button
            variant={canRetrySameKey ? 'primary' : 'danger'}
            onClick={handleConfirmCheckout}
            isLoading={isSubmitting}
            disabled={!canConfirm}
          >
            {confirmButtonLabel}
          </Button>
        </>
      }
    >
      {(errorMessage || previewErrorMessage) && (
        <div
          role="alert"
          style={{
            padding: '10px 14px',
            backgroundColor: '#fee2e2',
            color: '#dc2626',
            borderRadius: '8px',
            fontSize: '13px',
          }}
        >
          {errorMessage || previewErrorMessage}
        </div>
      )}

      {balanceQuery.isPending || (balanceQuery.isFetching && !preview) ? (
        <p role="status" style={{ fontSize: '13.5px', color: '#6d5b52', margin: 0 }}>
          Đang tải bảng kê tạm tính…
        </p>
      ) : preview ? (
        <ModalSection title="Bảng kê chi phí tạm tính (11 bước)">
          <InvoiceBreakdownTable breakdown={preview} showBranchBanner compact />
        </ModalSection>
      ) : !balanceQuery.isError ? (
        <p role="status" style={{ fontSize: '13.5px', color: '#6d5b52', margin: 0 }}>
          Máy chủ chưa cung cấp đủ dữ liệu để hiển thị số dư tạm tính.
        </p>
      ) : null}
    </Modal>
  );
};
