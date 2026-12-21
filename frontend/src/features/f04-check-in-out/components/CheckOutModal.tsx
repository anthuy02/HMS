import React, { useEffect, useRef, useState } from 'react';
import { Link, useInRouterContext } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { generateIdempotencyKey } from '../../../api/idempotencyHelper';
import { isPendingCheckOutExpired } from '../pendingCheckOutStorage';
import {
  classifyCheckOutFailure,
  describeKeptCheckOutFailure,
  getClearedCheckOutAction,
} from '../checkOutOutcome';
import { Reservation } from '../../../types/reservation.types';
import {
  stayService,
  type CheckOutPayload,
  type CheckOutResult,
  type StayApiError,
} from '../../../api/services/stay.service';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';
import {
  InvoiceBreakdownTable,
  formatDateTimeVNUtc7,
  formatVnd,
  getSettlementBranch,
} from '../../f05-billing/components/InvoiceBreakdownTable';

export interface CheckOutAttempt {
  reservationId: string;
  key: string;
  payload: CheckOutPayload;
  amountDue: number;
  /** Thời điểm lưu lần gửi đầu tiên (ms). Hạn 24 giờ của key tính từ mốc này (BR-90). */
  savedAt?: number;
  /** true khi lần gửi gần nhất bị 401 trước khi có lỗi mơ hồ (chờ đăng nhập lại, C4). */
  awaitingAuth?: true;
}

interface CheckOutModalProps {
  isOpen: boolean;
  reservation: Reservation;
  pendingAttempt?: CheckOutAttempt;
  /** Trả false nếu không lưu được lần gửi (sessionStorage); modal sẽ không gửi lần gửi mới. */
  onUncertainAttempt?: (attempt: CheckOutAttempt) => boolean | void;
  onAttemptResolved?: (reservationId: string) => void;
  onClose: () => void;
  onSuccess?: (result: CheckOutResult) => void;
}

interface InternalCheckoutAttempt extends CheckOutAttempt {
  dataUpdatedAt: number;
}

type RetryMode = 'none' | 'retry' | 'in_progress';

function getErrorStatus(error: unknown): number | undefined {
  if (typeof error === 'object' && error !== null) {
    const candidate = error as StayApiError & { response?: { status?: number } };
    if (typeof candidate.status === 'number') return candidate.status;
    if (typeof candidate.response?.status === 'number') return candidate.response.status;
  }
  return undefined;
}

function getErrorCode(error: unknown): string | undefined {
  if (typeof error === 'object' && error !== null) {
    const candidate = error as StayApiError & { response?: { data?: { code?: string } } };
    if (typeof candidate.code === 'string' && candidate.code.trim()) return candidate.code;
    if (typeof candidate.response?.data?.code === 'string' && candidate.response.data.code.trim()) {
      return candidate.response.data.code;
    }
  }
  return undefined;
}

function getErrorMessage(error: unknown, fallback: string): string {
  if (error instanceof Error && error.message.trim()) return error.message;
  return fallback;
}

function formatPendingAttemptSummary(amountDue: number): string {
  if (amountDue > 0) return `thu ${formatVnd(amountDue)}`;
  if (amountDue < 0) return `hoàn ${formatVnd(Math.abs(amountDue))}`;
  return 'không phát sinh';
}

export const CheckOutModal: React.FC<CheckOutModalProps> = ({
  isOpen,
  reservation,
  pendingAttempt,
  onUncertainAttempt,
  onAttemptResolved,
  onClose,
}) => {
  const queryClient = useQueryClient();
  const { notify } = useNotification();
  const inRouter = useInRouterContext();

  const matchingPending =
    pendingAttempt && pendingAttempt.reservationId === reservation.id ? pendingAttempt : undefined;

  const [isSubmitting, setIsSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState('');
  const [retryMode, setRetryMode] = useState<RetryMode>(() => (matchingPending ? 'retry' : 'none'));
  const [hasUncertainAttempt, setHasUncertainAttempt] = useState<boolean>(() => Boolean(matchingPending));
  const [awaitingAuth, setAwaitingAuth] = useState<boolean>(() => matchingPending?.awaitingAuth === true);
  const [successResult, setSuccessResult] = useState<CheckOutResult | null>(null);

  const submittingRef = useRef(false);
  const attemptRef = useRef<InternalCheckoutAttempt | null>(
    matchingPending ? { ...matchingPending, dataUpdatedAt: -1 } : null
  );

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

  // BR-90, BR-91: Giữ nguyên lần gửi chưa rõ kết quả (pendingAttempt) hoặc sinh key mới theo bản xem trước.
  useEffect(() => {
    if (!isOpen) {
      attemptRef.current = null;
      return;
    }

    if (matchingPending) {
      attemptRef.current = { ...matchingPending, dataUpdatedAt: -1 };
      if (!submittingRef.current) {
        setHasUncertainAttempt(true);
        setAwaitingAuth(matchingPending.awaitingAuth === true);
        setRetryMode((mode) => (mode === 'in_progress' ? 'in_progress' : 'retry'));
      }
      return;
    }

    if (!preview || balanceQuery.dataUpdatedAt === 0) return;

    const current = attemptRef.current;
    // BR-90, BR-91: đang chờ thử lại sau lỗi chưa rõ kết quả thì giữ nguyên key và body của lần gửi dở,
    // kể cả khi bản xem trước được tải lại vì lý do khác.
    if (current && current.reservationId === reservation.id && hasUncertainAttempt) return;
    if (
      !current ||
      current.reservationId !== reservation.id ||
      current.dataUpdatedAt !== balanceQuery.dataUpdatedAt
    ) {
      const payload: CheckOutPayload =
        preview.amountDue > 0 ? { paymentAmount: preview.amountDue } : {};
      attemptRef.current = {
        reservationId: reservation.id,
        amountDue: preview.amountDue,
        payload,
        key: generateIdempotencyKey(),
        dataUpdatedAt: balanceQuery.dataUpdatedAt,
      };
      setRetryMode('none');
      setHasUncertainAttempt(false);
      setAwaitingAuth(false);
    }
  }, [isOpen, matchingPending, preview, balanceQuery.dataUpdatedAt, reservation.id, hasUncertainAttempt]);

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
    // Chỉ xóa attemptRef cục bộ; nếu có lần gửi chưa rõ kết quả, state ở FrontDeskOperationPage vẫn giữ lại (R1).
    attemptRef.current = null;
    onClose();
  };

  const handleConfirmCheckout = async () => {
    if (submittingRef.current || !attemptRef.current) return;
    if (!preview && !hasUncertainAttempt) return;

    const attempt = attemptRef.current;
    // Bản ghi "chờ đăng nhập" (401 trước khi có lỗi mơ hồ) được gửi lại cùng key, cùng payload nhưng phân loại như lần gửi đầu.
    const wasUncertain = hasUncertainAttempt && !awaitingAuth;

    // BR-90 (review PR #33): kiểm hạn 24 giờ ngay trước khi gửi lại. Modal mở lâu vẫn giữ key cũ trong bộ nhớ;
    // key đã hết hạn thì không gửi, bỏ lần gửi dở và tải lại bản xem trước để sinh key mới.
    if (typeof attempt.savedAt === 'number' && isPendingCheckOutExpired(attempt.savedAt)) {
      onAttemptResolved?.(reservation.id);
      attemptRef.current = null;
      setHasUncertainAttempt(false);
      setAwaitingAuth(false);
      setRetryMode('none');
      setErrorMessage(
        'Lần check-out trước đã quá 24 giờ nên khóa không còn hiệu lực. Đã tải lại số dư; nếu tiền đã được thu hoặc hoàn ở lần trước, cần đối soát trước khi check-out lại.'
      );
      void balanceQuery.refetch();
      return;
    }
    // Giữ mốc lưu đầu tiên cho mọi lần gửi lại cùng key.
    if (typeof attempt.savedAt !== 'number') {
      attempt.savedAt = Date.now();
    }

    const attemptSnapshot: CheckOutAttempt = {
      reservationId: attempt.reservationId,
      key: attempt.key,
      payload: attempt.payload,
      amountDue: attempt.amountDue,
      savedAt: attempt.savedAt,
    };

    // Write-ahead vào sessionStorage trước khi gửi (không gắn awaitingAuth vì request đang đi là chưa rõ kết quả).
    const persisted = onUncertainAttempt?.(attemptSnapshot);
    if (persisted === false && !wasUncertain) {
      setErrorMessage(
        'Không lưu được thông tin lần check-out trên trình duyệt (sessionStorage bị chặn hoặc đầy). Chưa gửi yêu cầu để tránh mất khóa thanh toán; hãy kiểm tra cài đặt trình duyệt rồi thử lại.'
      );
      return;
    }

    submittingRef.current = true;
    setIsSubmitting(true);
    setErrorMessage('');

    try {
      const result = await stayService.checkOut(reservation.id, attempt.payload, attempt.key);
      setRetryMode('none');
      setHasUncertainAttempt(false);
      setAwaitingAuth(false);
      onAttemptResolved?.(reservation.id);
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
      const code = getErrorCode(error);
      const message = getErrorMessage(error, 'Không thể hoàn tất trả phòng. Vui lòng thử lại.');
      const decision = classifyCheckOutFailure({ status, code, wasUncertain });

      if (decision.keep) {
        const awaitingAuthNow = decision.reason === 'auth' && !wasUncertain;
        setHasUncertainAttempt(true);
        setAwaitingAuth(awaitingAuthNow);
        setRetryMode(decision.retryMode);
        onUncertainAttempt?.(
          awaitingAuthNow ? { ...attemptSnapshot, awaitingAuth: true } : attemptSnapshot,
        );
        setErrorMessage(describeKeptCheckOutFailure(decision, status, message));
      } else {
        onAttemptResolved?.(reservation.id);
        setHasUncertainAttempt(false);
        setAwaitingAuth(false);
        setRetryMode('none');
        attemptRef.current = null;

        const clearAction = getClearedCheckOutAction(status, code);
        if (clearAction === 'close_and_refresh') {
          notify({
            title: 'Không thể check-out',
            message,
            type: 'error',
          });
          invalidateFrontDeskAndBilling();
          submittingRef.current = false;
          setIsSubmitting(false);
          onClose();
          return;
        }
        setErrorMessage(
          clearAction === 'refetch_amount_mismatch'
            ? `${message} Đã cập nhật lại bản xem trước, vui lòng xác nhận lại với số tiền mới.`
            : message,
        );
        void balanceQuery.refetch();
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
  const canConfirm = Boolean(
    !isSubmitting &&
      !balanceQuery.isFetching &&
      (hasUncertainAttempt ? Boolean(attemptRef.current) : Boolean(preview && !balanceQuery.isError))
  );
  const confirmButtonLabel =
    retryMode === 'in_progress'
      ? 'Kiểm tra lại'
      : retryMode === 'retry'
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
            variant={retryMode !== 'none' ? 'primary' : 'danger'}
            onClick={handleConfirmCheckout}
            isLoading={isSubmitting}
            disabled={!canConfirm}
          >
            {confirmButtonLabel}
          </Button>
        </>
      }
    >
      {matchingPending && hasUncertainAttempt && (
        <div
          role="status"
          style={{
            padding: '10px 14px',
            backgroundColor: '#fef3c7',
            border: '1px solid #fde68a',
            color: '#92400e',
            borderRadius: '8px',
            fontSize: '13px',
            fontWeight: 500,
          }}
        >
          {awaitingAuth
            ? `Lần check-out trước (${formatPendingAttemptSummary(matchingPending.amountDue)}) bị từ chối vì phiên đăng nhập đã hết nên chưa được xử lý. Bấm "${confirmButtonLabel}" để gửi lại đúng yêu cầu cũ.`
            : `Lần check-out trước (${formatPendingAttemptSummary(matchingPending.amountDue)}) chưa có kết quả xác nhận. Xác nhận lại để kiểm tra.`}
        </div>
      )}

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
