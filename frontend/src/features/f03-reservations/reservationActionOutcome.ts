/**
 * Phân loại phản hồi lỗi của hủy / đổi lịch có Idempotency-Key (BR-90, BR-91, OPEN-47, OPEN-49).
 * Quy tắc đã chốt với An Thùy ở PR #37:
 *
 * - Lần gửi chưa rõ kết quả (key, body, savedAt) chỉ bị xóa khi có 2xx cho đúng key đó, hoặc khi client thấy đã
 *   quá 24 giờ. Vì vậy khi **thử lại** một lần gửi chưa rõ kết quả, mọi lỗi đều giữ nguyên lần gửi.
 * - Ở **lần gửi đầu**, chỉ xóa khi hợp đồng backend xác định lỗi xảy ra **trước** bước xử lý tiền. Mọi trường hợp
 *   khác (mất mạng, 5xx, 401, 409 CONCURRENT_CONFLICT, 409 thiếu `code`, 422 thiếu `code`,
 *   422 INVALID_PAYMENT_AMOUNT, mã lạ) đều giữ, vì tiền có thể đã được thu hoặc hoàn.
 *
 * Các lỗi được coi là trước bước tiền:
 * - 400: request sai hoặc thiếu key, bị chặn trước service;
 * - 403: bị chặn ở bộ lọc phân quyền;
 * - 404: không tìm thấy đơn ở bước (1);
 * - 409 với `code` INVALID_OPERATION_STATE / ROOM_NOT_AVAILABLE: kiểm tra trạng thái, mốc, OPEN-49 hoặc tồn phòng
 *   ở bước (1), dưới khóa đơn;
 * - 422 với `code` thuộc nhóm kiểm dữ liệu đầu vào.
 *
 * Lưu ý: `GlobalExceptionHandler#handleConflict` hiện trả RoomNotAvailableException và
 * IllegalStateTransitionException dưới dạng 409 **không có `code`**. Hai lỗi này không phân biệt được với nhau,
 * mà IllegalStateTransitionException có thể xảy ra ở bước (4), sau khi tiền đã đi, nên 409 thiếu `code` được giữ.
 */

export type KeptRetryMode = 'retry' | 'in_progress';

export type ActionFailureDecision =
  | { keep: false }
  | { keep: true; retryMode: KeptRetryMode; reason: 'auth' | 'in_progress' | 'uncertain' };

const FIRST_SEND_PRE_PAYMENT_409_CODES = new Set(['INVALID_OPERATION_STATE', 'ROOM_NOT_AVAILABLE']);
const FIRST_SEND_PRE_PAYMENT_422_CODES = new Set([
  'INVALID_STAY_DATES',
  'INVALID_VOUCHER',
  'INVALID_GUEST_INFO',
  'CAPACITY_EXCEEDED',
  'IDEMPOTENCY_PAYLOAD_MISMATCH',
]);

/** true khi hợp đồng backend bảo đảm lỗi xảy ra trước bước xử lý tiền (chỉ dùng cho lần gửi đầu). */
export function isFailureBeforePayment(status: number | undefined, code: string | undefined): boolean {
  if (status === 400 || status === 403 || status === 404) return true;
  if (status === 409) return typeof code === 'string' && FIRST_SEND_PRE_PAYMENT_409_CODES.has(code);
  if (status === 422) return typeof code === 'string' && FIRST_SEND_PRE_PAYMENT_422_CODES.has(code);
  return false;
}

export function classifyActionFailure(input: {
  status?: number;
  code?: string;
  /** true khi request vừa thất bại là lần thử lại của một lần gửi chưa rõ kết quả. */
  wasUncertain: boolean;
}): ActionFailureDecision {
  const { status, code, wasUncertain } = input;
  if (!wasUncertain && isFailureBeforePayment(status, code)) {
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

/** Thông báo cho lễ tân khi lần gửi được giữ lại. */
export function describeKeptFailure(
  decision: Extract<ActionFailureDecision, { keep: true }>,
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
