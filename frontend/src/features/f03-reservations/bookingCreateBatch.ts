import { isAxiosError } from 'axios';
import { generateIdempotencyKey } from '../../api/idempotencyHelper';
import { reservationService } from '../../api/services/reservation.service';
import { classifyUncertainFailure, describeKeptUncertainFailure } from '../../api/uncertainAttemptRule';
import type { CreateReservationRequest } from '../../types/reservation.types';

const KEY_TTL_MS = 24 * 60 * 60 * 1000;
const validationBeforeDeposit = new Set([
  'INVALID_STAY_DATES', 'INVALID_GUEST_INFO', 'INVALID_ROOM_TYPE_DATA', 'CAPACITY_EXCEEDED', 'INVALID_VOUCHER',
]);

export interface BookingCreateBatch {
  request: CreateReservationRequest;
  keys: string[];
  confirmed: { code: string; depositPaid: number }[];
  attempt?: { startedAt: number; awaitingAuth?: true };
}

export function startBookingBatch(request: CreateReservationRequest, quantity: number): BookingCreateBatch {
  return { request, keys: Array.from({ length: quantity }, generateIdempotencyKey), confirmed: [] };
}

export function bookingAttemptExpired(batch: BookingCreateBatch): boolean {
  return Boolean(batch.attempt && Date.now() - batch.attempt.startedAt >= KEY_TTL_MS);
}

function storageKey(userId: string) {
  return `hms.pendingReservationCreate.v1.${userId}`;
}

export function readBookingBatch(userId: string): BookingCreateBatch | null {
  const raw = sessionStorage.getItem(storageKey(userId));
  if (!raw) return null;
  const batch: Partial<BookingCreateBatch> | null = JSON.parse(raw);
  const request = batch?.request;
  if (!batch || !request || typeof request.guestName !== 'string' || typeof request.guestPhone !== 'string' ||
      typeof request.roomTypeId !== 'string' || typeof request.checkInDate !== 'string' ||
      !['NIGHTLY', 'HOURLY'].includes(request.bookingType) || !Array.isArray(request.childBirthDates) ||
      !Array.isArray(batch.keys) || batch.keys.length < 1 || batch.keys.length > 3 ||
      !batch.keys.every((key) => typeof key === 'string' && key.length === 36) ||
      !Array.isArray(batch.confirmed) || batch.confirmed.length >= batch.keys.length ||
      !batch.confirmed.every((item) => item && typeof item.code === 'string' && Number.isFinite(item.depositPaid)) ||
      (batch.attempt && !Number.isFinite(batch.attempt.startedAt))) {
    throw new Error('Không đọc được lần tạo đơn đang lưu. Vui lòng kiểm tra danh sách đơn trước khi đặt lại.');
  }
  return batch as BookingCreateBatch;
}

export function saveBookingBatch(userId: string, batch: BookingCreateBatch | null) {
  try {
    if (batch) sessionStorage.setItem(storageKey(userId), JSON.stringify(batch));
    else sessionStorage.removeItem(storageKey(userId));
  } catch {
    throw new Error('Không thể lưu tiến độ tạo đơn trong tab này. Vui lòng bật bộ nhớ phiên rồi thử lại.');
  }
}

export async function runBookingBatch(batch: BookingCreateBatch, save: (next: BookingCreateBatch | null) => void) {
  let current = batch;
  while (current.confirmed.length < current.keys.length) {
    if (bookingAttemptExpired(current)) {
      throw new Error('Lần gửi đã quá 24 giờ. Vui lòng đối soát trước khi tạo yêu cầu mới.');
    }
    const wasUncertain = Boolean(current.attempt && !current.attempt.awaitingAuth);
    const attempt = { startedAt: current.attempt?.startedAt ?? Date.now() };
    current = { ...current, attempt };
    save(current);

    let result;
    try {
      result = await reservationService.createReservation(current.request, current.keys[current.confirmed.length]);
    } catch (error) {
      const response = isAxiosError<{ code?: string; noDepositAttempted?: boolean }>(error) ? error.response : undefined;
      const isValidationFailure = (status: number | undefined, code: string | undefined) =>
        status === 422 && validationBeforeDeposit.has(code ?? '');
      const decision = classifyUncertainFailure({
        status: response?.status,
        code: response?.data?.code,
        wasUncertain,
        isFailureBeforePayment: (status, code) => status === 400 || status === 403 || status === 404 ||
          (status === 409 && code === 'ROOM_NOT_AVAILABLE') || isValidationFailure(status, code),
        // OPEN-47: hết phòng lúc thử lại vẫn có thể xảy ra sau khi lần trước đã thu cọc.
        isRetryResolvedFailure: (status, code) => isValidationFailure(status, code) ||
          (status === 409 && code === 'ROOM_NOT_AVAILABLE' && response?.data?.noDepositAttempted === true),
      });
      if (!decision.keep) {
        save(current.confirmed.length ? { ...current, attempt: undefined } : null);
        throw error;
      }
      if (decision.reason === 'auth' && !wasUncertain) {
        save({ ...current, attempt: { ...attempt, awaitingAuth: true } });
      }
      const message = error instanceof Error ? error.message : 'Không thể xác nhận kết quả tạo đặt phòng.';
      throw new Error(describeKeptUncertainFailure(decision, response?.status, message, 'tạo đặt phòng'));
    }

    current = {
      ...current,
      confirmed: [...current.confirmed, { code: result.reservationCode, depositPaid: result.depositPaid }],
      attempt: undefined,
    };
    save(current.confirmed.length < current.keys.length ? current : null);
  }
  return current.confirmed;
}
