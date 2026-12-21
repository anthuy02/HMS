import type { RescheduleRequestBody } from '../../types/reservation.types';

export type PendingReservationActionType = 'cancel' | 'reschedule';

export interface StoredReservationActionAttempt {
  reservationId: string;
  action: PendingReservationActionType;
  key: string;
  body: RescheduleRequestBody | null;
  savedAt: number;
  /**
   * true khi lần gửi gần nhất bị chặn ở bước xác thực (401) và trước đó chưa có lần gửi nào mơ hồ (review PR #37
   * vòng 4). Khi đó chưa có gì về tiền xảy ra với key này: sau khi đăng nhập lại, lần gửi tiếp (cùng key, cùng body)
   * được phân loại như lần gửi đầu. Bản ghi ghi trước khi gửi (write-ahead) luôn không có cờ này, vì request đã đi
   * thì kết quả lại là chưa rõ.
   */
  awaitingAuth?: true;
}

const STORAGE_KEY_PREFIX = 'hms.pendingReservationActions.v1.';
const IDEMPOTENCY_TTL_MS = 24 * 60 * 60 * 1000;

/**
 * BR-90: Idempotency-Key hết hạn đúng tại mốc 24 giờ kể từ lần gửi đầu
 * (`now - savedAt >= 24h`, khớp quy ước máy chủ `!now.isBefore(createdAt + 24h)`).
 */
export function isPendingReservationActionExpired(savedAt: number, now: number = Date.now()): boolean {
  return now - savedAt >= IDEMPOTENCY_TTL_MS;
}

export interface SavePendingReservationActionResult {
  items: StoredReservationActionAttempt[];
  /** false khi không ghi được vào sessionStorage (không có người dùng, storage bị chặn/đầy, hoặc bản ghi đã hết hạn). */
  persisted: boolean;
}

function getStorageKey(userId?: string | null): string | null {
  const normalized = typeof userId === 'string' ? userId.trim() : '';
  return normalized ? `${STORAGE_KEY_PREFIX}${normalized}` : null;
}

function sanitizeRescheduleBody(raw: unknown): RescheduleRequestBody | null {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    return null;
  }
  const candidate = raw as {
    checkInDate?: unknown;
    checkOutDate?: unknown;
    voucherCode?: unknown;
  };
  if (typeof candidate.checkInDate !== 'string' || !candidate.checkInDate.trim()) return null;
  if (typeof candidate.checkOutDate !== 'string' || !candidate.checkOutDate.trim()) return null;

  if ('voucherCode' in candidate) {
    if (candidate.voucherCode === undefined) {
      return {
        checkInDate: candidate.checkInDate,
        checkOutDate: candidate.checkOutDate,
      };
    }
    if (typeof candidate.voucherCode === 'string') {
      return {
        checkInDate: candidate.checkInDate,
        checkOutDate: candidate.checkOutDate,
        voucherCode: candidate.voucherCode,
      };
    }
    return null;
  }

  return {
    checkInDate: candidate.checkInDate,
    checkOutDate: candidate.checkOutDate,
  };
}

function sanitizeAttempt(raw: unknown, now: number): StoredReservationActionAttempt | null {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    return null;
  }
  const item = raw as {
    reservationId?: unknown;
    action?: unknown;
    key?: unknown;
    body?: unknown;
    savedAt?: unknown;
    awaitingAuth?: unknown;
  };
  if (typeof item.reservationId !== 'string' || !item.reservationId.trim()) return null;
  if (item.action !== 'cancel' && item.action !== 'reschedule') return null;
  if (typeof item.key !== 'string' || !item.key.trim()) return null;
  if (typeof item.savedAt !== 'number' || !Number.isFinite(item.savedAt)) return null;
  if (isPendingReservationActionExpired(item.savedAt, now)) return null;

  const awaitingAuth = item.awaitingAuth === true ? { awaitingAuth: true as const } : {};
  if (item.action === 'cancel') {
    if (item.body !== null) return null;
    return {
      reservationId: item.reservationId,
      action: 'cancel',
      key: item.key,
      body: null,
      savedAt: item.savedAt,
      ...awaitingAuth,
    };
  }

  const body = sanitizeRescheduleBody(item.body);
  if (!body) return null;
  return {
    reservationId: item.reservationId,
    action: 'reschedule',
    key: item.key,
    body,
    savedAt: item.savedAt,
    ...awaitingAuth,
  };
}

function writeList(storageKey: string, items: StoredReservationActionAttempt[]): boolean {
  try {
    if (items.length === 0) {
      window.sessionStorage.removeItem(storageKey);
    } else {
      window.sessionStorage.setItem(storageKey, JSON.stringify(items));
    }
    return true;
  } catch {
    return false;
  }
}

export const pendingReservationActionStorage = {
  getKey: getStorageKey,

  load(userId?: string | null, now: number = Date.now()): StoredReservationActionAttempt[] {
    const storageKey = getStorageKey(userId);
    if (!storageKey) return [];

    try {
      const raw = window.sessionStorage.getItem(storageKey);
      if (!raw) return [];
      const parsed: unknown = JSON.parse(raw);
      if (!Array.isArray(parsed)) return [];

      const seen = new Set<string>();
      const valid: StoredReservationActionAttempt[] = [];
      for (const entry of parsed) {
        const sanitized = sanitizeAttempt(entry, now);
        if (sanitized && !seen.has(sanitized.reservationId)) {
          seen.add(sanitized.reservationId);
          valid.push(sanitized);
        }
      }
      return valid;
    } catch {
      return [];
    }
  },

  save(
    userId: string | null | undefined,
    attempt: Omit<StoredReservationActionAttempt, 'savedAt'> & { savedAt?: number },
    now: number = Date.now(),
  ): SavePendingReservationActionResult {
    const current = pendingReservationActionStorage.load(userId, now);
    const existing = current.find(
      (item) => item.reservationId === attempt.reservationId && item.key === attempt.key,
    );
    const savedAt =
      typeof attempt.savedAt === 'number' && Number.isFinite(attempt.savedAt)
        ? attempt.savedAt
        : existing?.savedAt ?? now;

    const normalizedBody =
      attempt.action === 'cancel' ? null : sanitizeRescheduleBody(attempt.body);
    const others = current.filter((item) => item.reservationId !== attempt.reservationId);

    if (attempt.action === 'reschedule' && !normalizedBody) {
      return { items: others, persisted: false };
    }
    if (isPendingReservationActionExpired(savedAt, now)) {
      return { items: others, persisted: false };
    }

    const record: StoredReservationActionAttempt = {
      reservationId: attempt.reservationId,
      action: attempt.action,
      key: attempt.key,
      body: normalizedBody,
      savedAt,
      ...(attempt.awaitingAuth === true ? { awaitingAuth: true as const } : {}),
    };

    const next = [record, ...others];
    const storageKey = getStorageKey(userId);
    const persisted = storageKey ? writeList(storageKey, next) : false;
    return { items: next, persisted };
  },

  remove(
    userId: string | null | undefined,
    reservationId: string,
    now: number = Date.now(),
  ): StoredReservationActionAttempt[] {
    const current = pendingReservationActionStorage.load(userId, now);
    const next = current.filter((item) => item.reservationId !== reservationId);
    const storageKey = getStorageKey(userId);
    if (storageKey) {
      writeList(storageKey, next);
    }
    return next;
  },
};
