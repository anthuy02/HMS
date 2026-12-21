/**
 * Quy tắc phân loại lỗi dùng chung cho các thao tác có Idempotency-Key (BR-90, BR-91, OPEN-47, OPEN-49, PR #37).
 *
 * Bất biến: lần gửi chưa rõ kết quả (key, body/payload, savedAt) chỉ bị xóa khi có phản hồi 2xx cho đúng key đó,
 * hoặc khi client xác định đã quá 24 giờ (`now - savedAt >= 24h`, kiểm ngay trước khi gửi).
 * - Khi thử lại một lần gửi chưa rõ kết quả: mọi lỗi đều giữ lần gửi, trừ ngoại lệ được backend chứng minh
 *   chưa tới bước tiền (`isRetryResolvedFailure`, chỉ dùng cho check-out với 422 INVALID_PAYMENT_AMOUNT).
 * - Ở lần gửi đầu: chỉ xóa khi `isFailureBeforePayment(status, code)` trả true theo hợp đồng backend của thao tác đó.
 */

export type KeptRetryMode = 'retry' | 'in_progress';

export type UncertainFailureDecision =
  | { keep: false }
  | { keep: true; retryMode: KeptRetryMode; reason: 'auth' | 'in_progress' | 'uncertain' };

export interface ClassifyUncertainFailureInput {
  status?: number;
  code?: string;
  /** true khi request vừa thất bại là lần thử lại của một lần gửi chưa rõ kết quả. */
  wasUncertain: boolean;
  /** true khi hợp đồng backend bảo đảm lỗi xảy ra trước bước xử lý tiền (chỉ dùng cho lần gửi đầu). */
  isFailureBeforePayment: (status: number | undefined, code: string | undefined) => boolean;
  /** Ngoại lệ tùy chọn cho phép xóa khi thử lại (chỉ check-out dùng cho 422 INVALID_PAYMENT_AMOUNT). */
  isRetryResolvedFailure?: (status: number | undefined, code: string | undefined) => boolean;
}

export function classifyUncertainFailure(input: ClassifyUncertainFailureInput): UncertainFailureDecision {
  const { status, code, wasUncertain, isFailureBeforePayment, isRetryResolvedFailure } = input;
  if (!wasUncertain && isFailureBeforePayment(status, code)) {
    return { keep: false };
  }
  if (wasUncertain && isRetryResolvedFailure?.(status, code)) {
    return { keep: false };
  }
  if (status === 409 && code === 'CONCURRENT_CONFLICT') {
    return { keep: true, retryMode: 'in_progress', reason: 'in_progress' };
  }
  if (status === 401) {
    return { keep: true, retryMode: 'retry', reason: 'auth' };
  }
  return { keep: true, retryMode: 'retry', reason: 'uncertain' };
}

/** Thông báo cho lễ tân khi lần gửi được giữ lại (OPEN-47, OPEN-51). */
export function describeKeptUncertainFailure(
  decision: Extract<UncertainFailureDecision, { keep: true }>,
  status: number | undefined,
  apiMessage: string,
  actionLabel: string,
): string {
  if (decision.reason === 'auth') {
    return `Phiên đăng nhập đã hết. Lần ${actionLabel} trước vẫn được giữ: đăng nhập lại cùng tài khoản rồi bấm "Thử lại" để gửi tiếp đúng yêu cầu cũ.`;
  }
  if (decision.reason === 'in_progress') {
    return apiMessage || `Yêu cầu ${actionLabel} trước vẫn đang được xử lý. Bấm "Kiểm tra lại" sau ít giây.`;
  }
  if (status === undefined || status >= 500) {
    return apiMessage;
  }
  return `${apiMessage} Giao dịch tiền của lần ${actionLabel} trước có thể đã được xử lý nên không tạo yêu cầu mới. `
    + 'Bấm "Thử lại" sau, hoặc báo Quản lý đối soát.';
}
