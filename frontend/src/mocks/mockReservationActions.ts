import { mockDb } from './mockDb';
import {
  CancelReservationResponse,
  Reservation,
  RescheduleRequestBody,
  UpdateGuestInput,
} from '../types/reservation.types';
import {
  calculateCancellationRefundRatio,
  validateNightlyDates,
} from '../utils/dateValidation';

export type MockReservationActionName =
  | 'cancel'
  | 'reschedule'
  | 'updateGuest'
  | 'preAssign'
  | 'unassign';

export const MOCK_ACTION_COUNTS_KEY = 'hms_mock_action_counts';
export const MOCK_NEXT_ERROR_KEY = 'hms_mock_next_error';

interface MockActionHttpError extends Error {
  status: number;
  response: {
    status: number;
    data: {
      status: number;
      message: string;
    };
  };
}

interface NextErrorConfig {
  action?: MockReservationActionName;
  status: number;
  message: string;
}

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const PHONE_PATTERN = /^\d{9,11}$/;

function createMockActionError(status: number, message: string): MockActionHttpError {
  const err = new Error(message) as MockActionHttpError;
  err.status = status;
  err.response = {
    status,
    data: { status, message },
  };
  return err;
}

function recordActionCall(action: MockReservationActionName): void {
  try {
    const raw = localStorage.getItem(MOCK_ACTION_COUNTS_KEY);
    const counts: Partial<Record<MockReservationActionName, number>> = raw ? JSON.parse(raw) : {};
    counts[action] = (counts[action] ?? 0) + 1;
    localStorage.setItem(MOCK_ACTION_COUNTS_KEY, JSON.stringify(counts));
  } catch {
    // Ignore storage failures in non-browser contexts
  }
}

function consumeOneShotError(action: MockReservationActionName): void {
  try {
    const raw = localStorage.getItem(MOCK_NEXT_ERROR_KEY);
    if (!raw) return;
    const config = JSON.parse(raw) as NextErrorConfig;
    if (!config.action || config.action === action) {
      localStorage.removeItem(MOCK_NEXT_ERROR_KEY);
      throw createMockActionError(config.status || 409, config.message || 'Xung đột dữ liệu.');
    }
  } catch (err) {
    if (err instanceof Error && 'status' in err) {
      throw err;
    }
  }
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

export async function cancelReservationAction(
  reservationId: string,
  idempotencyKey?: string,
): Promise<CancelReservationResponse> {
  recordActionCall('cancel');
  await sleep(40);
  consumeOneShotError('cancel');

  if (!idempotencyKey || !idempotencyKey.trim()) {
    throw createMockActionError(400, 'Thiếu header Idempotency-Key.');
  }

  const reservations = mockDb.getReservations();
  const res = reservations.find((r) => r.id === reservationId);
  if (!res) {
    throw createMockActionError(404, 'Không tìm thấy đơn đặt phòng.');
  }

  if (res.status !== 'CONFIRMED') {
    throw createMockActionError(
      409,
      `Chỉ có thể hủy đơn ở trạng thái CONFIRMED (hiện tại: ${res.status}).`,
    );
  }

  const refundCalc = calculateCancellationRefundRatio(res.checkInDate);
  const refundAmount = Math.round(res.depositPaid * refundCalc.refundRatio);
  const remainingDeposit = Math.max(0, res.depositPaid - refundAmount);
  const depositForfeited = remainingDeposit > 0;
  const cancelledAt = new Date().toISOString();

  const assignedId = res.assignedRoomId || res.roomId;
  if (assignedId) {
    const rooms = mockDb.getRooms();
    const room = rooms.find((r) => r.id === assignedId);
    if (room && room.status === 'RESERVED') {
      room.status = 'AVAILABLE';
      room.assignedReservationId = undefined;
      mockDb.saveRooms(rooms);
    }
  }

  res.status = 'CANCELLED';
  res.cancelledAt = cancelledAt;
  res.depositRefunded = refundAmount;
  res.depositPaid = remainingDeposit;
  res.depositForfeited = depositForfeited;
  res.roomId = undefined;
  res.assignedRoomId = undefined;
  res.roomNumber = undefined;

  mockDb.saveReservations(reservations);

  return {
    reservationId: res.id,
    status: 'CANCELLED',
    refundAmount,
    depositPaid: remainingDeposit,
    depositForfeited,
    cancelledAt,
  };
}

export async function rescheduleReservationAction(
  reservationId: string,
  body: RescheduleRequestBody,
  idempotencyKey?: string,
): Promise<Reservation> {
  recordActionCall('reschedule');
  consumeOneShotError('reschedule');

  if (!idempotencyKey || !idempotencyKey.trim()) {
    throw createMockActionError(400, 'Thiếu header Idempotency-Key.');
  }

  if ('voucherCode' in body && body.voucherCode === null) {
    throw createMockActionError(422, 'voucherCode không được là null.');
  }

  const reservations = mockDb.getReservations();
  const res = reservations.find((r) => r.id === reservationId);
  if (!res) {
    throw createMockActionError(404, 'Không tìm thấy đơn đặt phòng.');
  }

  if (res.status !== 'CONFIRMED') {
    throw createMockActionError(409, 'Chỉ đơn ở trạng thái CONFIRMED mới được đổi lịch.');
  }

  if (res.bookingType !== 'NIGHTLY') {
    throw createMockActionError(422, 'Chỉ đơn đặt phòng theo đêm (NIGHTLY) mới được phép đổi lịch.');
  }

  const refundInfo = calculateCancellationRefundRatio(res.checkInDate);
  if (refundInfo.hoursRemaining < 24.0) {
    throw createMockActionError(
      422,
      'Đổi lịch phải thực hiện trước ít nhất 24 giờ so với 14:00 ngày nhận phòng cũ.',
    );
  }

  const validation = validateNightlyDates(body.checkInDate, body.checkOutDate);
  if (!validation.isValid) {
    throw createMockActionError(422, validation.error || 'Khoảng ngày không hợp lệ.');
  }
  const nights = validation.nights || 1;

  // Xử lý 3 chế độ voucher (PL-01 G05)
  let nextVoucherCode = res.snapVoucherCode;
  let nextVoucherType = res.snapVoucherType;
  let nextVoucherValue = res.snapVoucherValue;
  let nextVoucherMaxDiscount = res.snapVoucherMaxDiscount;

  if (body.voucherCode === '') {
    nextVoucherCode = undefined;
    nextVoucherType = undefined;
    nextVoucherValue = undefined;
    nextVoucherMaxDiscount = undefined;
  } else if (typeof body.voucherCode === 'string') {
    const trimmed = body.voucherCode.trim();
    if (!trimmed) {
      throw createMockActionError(422, 'Mã khuyến mãi không hợp lệ.');
    }
    const vouchers = mockDb.getVouchers();
    const matched = vouchers.find((v) => v.code.toUpperCase() === trimmed.toUpperCase());
    if (!matched) {
      throw createMockActionError(422, `Mã khuyến mãi '${trimmed}' không tồn tại hoặc không hợp lệ.`);
    }
    if (matched.minNights && nights < matched.minNights) {
      throw createMockActionError(
        422,
        `Mã khuyến mãi '${matched.code}' yêu cầu tối thiểu ${matched.minNights} đêm.`,
      );
    }
    nextVoucherCode = matched.code;
    nextVoucherType = matched.type;
    nextVoucherValue = matched.value;
    nextVoucherMaxDiscount = matched.maxDiscount ?? undefined;
  } else if (nextVoucherCode) {
    // KEEP: kiểm tra lại điều kiện số đêm của mã hiện tại
    const vouchers = mockDb.getVouchers();
    const matched = vouchers.find((v) => v.code.toUpperCase() === nextVoucherCode!.toUpperCase());
    if (matched && matched.minNights && nights < matched.minNights) {
      throw createMockActionError(
        422,
        `Mã khuyến mãi '${matched.code}' yêu cầu tối thiểu ${matched.minNights} đêm.`,
      );
    }
  }

  // Bỏ gán phòng cũ nếu có (BR-08)
  const rooms = mockDb.getRooms();
  const oldRoomId = res.assignedRoomId || res.roomId;
  if (oldRoomId) {
    const oldRoom = rooms.find((r) => r.id === oldRoomId);
    if (oldRoom && oldRoom.status === 'RESERVED') {
      oldRoom.status = 'AVAILABLE';
      oldRoom.assignedReservationId = undefined;
    }
  }

  const subtotal = nights * res.snapNightlyRate;
  let voucherDiscount = 0;
  if (nextVoucherCode && nextVoucherValue) {
    if (nextVoucherType === 'PERCENT') {
      const raw = Math.round((subtotal * nextVoucherValue) / 100);
      voucherDiscount = nextVoucherMaxDiscount ? Math.min(raw, nextVoucherMaxDiscount) : raw;
    } else {
      voucherDiscount = Math.min(subtotal, nextVoucherValue);
    }
  }
  const afterDiscount = Math.max(0, subtotal - voucherDiscount);
  const newDepositRequired = Math.round((afterDiscount * (res.snapDepositRatePercent || 30)) / 100);

  res.checkInDate = body.checkInDate;
  res.checkOutDate = body.checkOutDate;
  res.snapVoucherCode = nextVoucherCode;
  res.snapVoucherType = nextVoucherType;
  res.snapVoucherValue = nextVoucherValue;
  res.snapVoucherMaxDiscount = nextVoucherMaxDiscount;
  res.totalPrice = afterDiscount;
  res.depositRequired = newDepositRequired;
  res.depositPaid = newDepositRequired;
  res.roomId = undefined;
  res.assignedRoomId = undefined;
  res.roomNumber = undefined;

  mockDb.saveRooms(rooms);
  mockDb.saveReservations(reservations);
  return res;
}

export async function updateGuestAction(
  reservationId: string,
  body: UpdateGuestInput,
): Promise<Reservation> {
  recordActionCall('updateGuest');
  consumeOneShotError('updateGuest');

  const reservations = mockDb.getReservations();
  const res = reservations.find((r) => r.id === reservationId);
  if (!res) {
    throw createMockActionError(404, 'Không tìm thấy đơn đặt phòng.');
  }

  if (res.status !== 'CONFIRMED' && res.status !== 'CHECKED_IN') {
    throw createMockActionError(
      409,
      'Chỉ được sửa thông tin khách đối với đơn CONFIRMED hoặc CHECKED_IN.',
    );
  }

  const name = (body.guestName || '').trim();
  if (!name || name.length > 100) {
    throw createMockActionError(422, 'Họ tên khách hàng bắt buộc và dài từ 1 đến 100 ký tự.');
  }
  const phone = (body.guestPhone || '').trim();
  if (!PHONE_PATTERN.test(phone)) {
    throw createMockActionError(422, 'Số điện thoại phải gồm 9 đến 11 chữ số.');
  }
  const email = (body.guestEmail || '').trim();
  if (email && (!EMAIL_PATTERN.test(email) || email.length > 100)) {
    throw createMockActionError(422, 'Email không đúng định dạng hoặc vượt quá 100 ký tự.');
  }

  res.guestInfo = {
    fullName: name,
    phone,
    email: email || undefined,
  };

  mockDb.saveReservations(reservations);
  return res;
}

export async function preAssignRoomAction(
  reservationId: string,
  roomId: string,
): Promise<Reservation> {
  recordActionCall('preAssign');
  consumeOneShotError('preAssign');

  const reservations = mockDb.getReservations();
  const res = reservations.find((r) => r.id === reservationId);
  if (!res) {
    throw createMockActionError(404, 'Không tìm thấy đơn đặt phòng.');
  }

  if (res.status !== 'CONFIRMED') {
    throw createMockActionError(409, 'Chỉ được gán phòng trước cho đơn ở trạng thái CONFIRMED.');
  }

  if (res.assignedRoomId || res.roomId) {
    throw createMockActionError(409, 'Đơn đặt phòng đã được gán phòng trước đó.');
  }

  const rooms = mockDb.getRooms();
  const targetRoom = rooms.find((r) => r.id === roomId);
  if (!targetRoom) {
    throw createMockActionError(404, 'Không tìm thấy phòng.');
  }

  if (targetRoom.status !== 'AVAILABLE') {
    throw createMockActionError(
      409,
      `Phòng ${targetRoom.roomNumber} đang ở trạng thái ${targetRoom.status}, không thể gán.`,
    );
  }

  const sameType =
    res.roomTypeId && targetRoom.roomTypeId
      ? targetRoom.roomTypeId === res.roomTypeId
      : targetRoom.type === res.roomType;
  if (!sameType) {
    throw createMockActionError(
      409,
      `Phòng ${targetRoom.roomNumber} không cùng loại phòng với đơn đặt.`,
    );
  }

  res.roomId = targetRoom.id;
  res.assignedRoomId = targetRoom.id;
  res.roomNumber = targetRoom.roomNumber;
  targetRoom.status = 'RESERVED';
  targetRoom.assignedReservationId = res.id;

  mockDb.saveRooms(rooms);
  mockDb.saveReservations(reservations);
  return res;
}

export async function unassignRoomAction(reservationId: string): Promise<Reservation> {
  recordActionCall('unassign');
  consumeOneShotError('unassign');

  const reservations = mockDb.getReservations();
  const res = reservations.find((r) => r.id === reservationId);
  if (!res) {
    throw createMockActionError(404, 'Không tìm thấy đơn đặt phòng.');
  }

  if (res.status !== 'CONFIRMED') {
    throw createMockActionError(409, 'Chỉ được bỏ gán phòng cho đơn ở trạng thái CONFIRMED.');
  }

  const assignedId = res.assignedRoomId || res.roomId;
  if (!assignedId) {
    throw createMockActionError(409, 'Đơn đặt phòng chưa được gán phòng.');
  }

  const rooms = mockDb.getRooms();
  const room = rooms.find((r) => r.id === assignedId);
  if (room && room.status === 'RESERVED') {
    room.status = 'AVAILABLE';
    room.assignedReservationId = undefined;
    mockDb.saveRooms(rooms);
  }

  res.roomId = undefined;
  res.assignedRoomId = undefined;
  res.roomNumber = undefined;

  mockDb.saveReservations(reservations);
  return res;
}
