/**
 * Phân loại phản hồi lỗi của check-out có Idempotency-Key (BR-87, BR-90, BR-91, OPEN-47, OPEN-49).
 * Dùng chung quy tắc với hủy / đổi lịch (`src/api/uncertainAttemptRule.ts`), với tập lỗi trước bước tiền
 * riêng cho luồng `POST /reservations/{id}/check-out`:
 *
 * Đối chiếu backend trên `main` (`CheckInOutService#checkOut`, `GlobalExceptionHandler`):
 * - 400 (mọi code): chặn ở `GlobalExceptionHandler.java:42-67` (JSON hỏng, sai tham số, thiếu header) hoặc
 *   `IdempotencyKeyHeader.requireUuid` / `IdempotencyGuard.begin` bước (0) — trước gateway.
 * - 403: chặn ở bộ lọc phân quyền Spring Security — trước controller và gateway.
 * - 404: `CheckInOutService.java:181` (không tìm thấy đơn) và `:192` (không tìm thấy phòng) ở bước (1), trước gateway.
 *   Đường replay (`:169`) chỉ chạy khi key đã hoàn tất trước đó, không thể xảy ra với key mới ở lần gửi đầu.
 * - 409 `INVALID_OPERATION_STATE`: `IdempotencyGuard.java:108,131` (bước 0 / OPEN-49) và `CheckInOutService.java:185,195`
 *   (bước 1, dưới khóa đơn) — trước gateway.
 * - 422 `INVALID_PAYMENT_AMOUNT`: `PaymentPolicy.java:24` chỉ được gọi từ `CheckInOutService.java:262` trong
 *   `resolveOrSaveCheckOutStep2` khi `savedStep2 == null` (chưa chốt bước 2, trước gateway). Nếu key đã có dữ liệu
 *   bước 2 (`CheckInOutService.java:247-258`) thì trả `saved.draft()` và không gọi `validateExactAmount`. Do đó mã này
 *   chắc chắn trước gateway ở cả lần gửi đầu lẫn ngoại lệ duy nhất khi thử lại.
 * - 422 `IDEMPOTENCY_PAYLOAD_MISMATCH`: `IdempotencyGuard.java:73,114` (bước 0) và `:162` (bước 3, trước khi gọi gateway).
 *
 * Mọi mã khác ở lần gửi đầu (mất mạng, 5xx, 401, 409 CONCURRENT_CONFLICT / ILLEGAL_STATE_TRANSITION / DUPLICATE_ENTITY /
 * thiếu code, 422 thiếu code, mã lạ) đều được giữ.
 */

import {
  classifyUncertainFailure,
  describeKeptUncertainFailure,
  type KeptRetryMode,
  type UncertainFailureDecision,
} from '../../api/uncertainAttemptRule';

export type CheckOutFailureDecision = UncertainFailureDecision;
export type CheckOutKeptRetryMode = KeptRetryMode;
export type ClearedCheckOutAction = 'close_and_refresh' | 'refetch_amount_mismatch' | 'refetch_preview';

const FIRST_SEND_PRE_PAYMENT_422_CODES = new Set([
  'INVALID_PAYMENT_AMOUNT',
  'IDEMPOTENCY_PAYLOAD_MISMATCH',
]);

/** true khi hợp đồng backend bảo đảm lỗi check-out xảy ra trước bước gọi gateway (chỉ dùng cho lần gửi đầu). */
export function isCheckOutFailureBeforePayment(
  status: number | undefined,
  code: string | undefined,
): boolean {
  if (status === 400 || status === 403 || status === 404) return true;
  if (status === 409) return code === 'INVALID_OPERATION_STATE';
  if (status === 422) return typeof code === 'string' && FIRST_SEND_PRE_PAYMENT_422_CODES.has(code);
  return false;
}

/**
 * Ngoại lệ duy nhất cho check-out khi thử lại: `422 INVALID_PAYMENT_AMOUNT` chỉ ném khi key chưa chốt bước (2)
 * (`CheckInOutService.java:247-268`), nên gateway chưa từng được gọi với key này.
 */
export function isCheckOutRetryResolvedFailure(
  status: number | undefined,
  code: string | undefined,
): boolean {
  return status === 422 && code === 'INVALID_PAYMENT_AMOUNT';
}

export function classifyCheckOutFailure(input: {
  status?: number;
  code?: string;
  wasUncertain: boolean;
}): CheckOutFailureDecision {
  return classifyUncertainFailure({
    ...input,
    isFailureBeforePayment: isCheckOutFailureBeforePayment,
    isRetryResolvedFailure: isCheckOutRetryResolvedFailure,
  });
}

/** Hành động UI sau khi lần gửi check-out đã được phép xóa (không còn nguy cơ tiền dở dang). */
export function getClearedCheckOutAction(
  status: number | undefined,
  code: string | undefined,
): ClearedCheckOutAction {
  if (status === 409 && code === 'INVALID_OPERATION_STATE') {
    return 'close_and_refresh';
  }
  if (status === 422 && code === 'INVALID_PAYMENT_AMOUNT') {
    return 'refetch_amount_mismatch';
  }
  return 'refetch_preview';
}

export function describeKeptCheckOutFailure(
  decision: Extract<CheckOutFailureDecision, { keep: true }>,
  status: number | undefined,
  apiMessage: string,
): string {
  if (decision.reason === 'in_progress') {
    const guidance = 'Yêu cầu check-out trước vẫn đang được xử lý. Bấm "Kiểm tra lại" sau ít giây.';
    return apiMessage ? `${apiMessage} ${guidance}` : guidance;
  }
  return describeKeptUncertainFailure(decision, status, apiMessage, 'check-out');
}
