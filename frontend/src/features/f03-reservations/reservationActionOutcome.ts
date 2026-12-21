/**
 * Phân loại phản hồi lỗi của hủy / đổi lịch có Idempotency-Key (BR-90, BR-91, OPEN-47, OPEN-49).
 * Quy tắc đã chốt với An Thùy ở PR #37; ủy quyền về hàm dùng chung `src/api/uncertainAttemptRule.ts`
 * với tập lỗi trước bước tiền riêng của hủy / đổi lịch (không có ngoại lệ 422 khi thử lại).
 *
 * Các lỗi được coi là trước bước tiền ở lần gửi đầu:
 * - 400: request sai hoặc thiếu key, bị chặn trước service;
 * - 403: bị chặn ở bộ lọc phân quyền;
 * - 404: không tìm thấy đơn ở bước (1);
 * - 409 với `code` INVALID_OPERATION_STATE / ROOM_NOT_AVAILABLE: kiểm tra trạng thái, mốc, OPEN-49 hoặc tồn phòng
 *   ở bước (1), dưới khóa đơn;
 * - 422 với `code` thuộc nhóm kiểm dữ liệu đầu vào (không gồm INVALID_PAYMENT_AMOUNT vì ở hủy/đổi lịch mã này
 *   có thể ném sau gateway).
 *
 * Lưu ý: `GlobalExceptionHandler#handleConflict` hiện trả RoomNotAvailableException và
 * IllegalStateTransitionException dưới dạng 409 **không có `code`**. Hai lỗi này không phân biệt được với nhau,
 * mà IllegalStateTransitionException có thể xảy ra ở bước (4), sau khi tiền đã đi, nên 409 thiếu `code` được giữ.
 */

import {
  classifyUncertainFailure,
  describeKeptUncertainFailure,
  type KeptRetryMode,
  type UncertainFailureDecision,
} from '../../api/uncertainAttemptRule';

export type { KeptRetryMode };
export type ActionFailureDecision = UncertainFailureDecision;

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
  return classifyUncertainFailure({
    ...input,
    isFailureBeforePayment,
  });
}

/** Thông báo cho lễ tân khi lần gửi được giữ lại. */
export function describeKeptFailure(
  decision: Extract<ActionFailureDecision, { keep: true }>,
  status: number | undefined,
  apiMessage: string,
  actionLabel: string,
): string {
  return describeKeptUncertainFailure(decision, status, apiMessage, actionLabel);
}
