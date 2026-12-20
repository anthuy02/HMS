import type { CheckOutPayload } from '../../api/services/stay.service';

export interface StoredCheckOutAttempt {
  reservationId: string;
  key: string;
  payload: CheckOutPayload;
  amountDue: number;
  savedAt: number;
}

const STORAGE_KEY_PREFIX = 'hms.pendingCheckOuts.v1.';
const IDEMPOTENCY_TTL_MS = 24 * 60 * 60 * 1000;

function getStorageKey(userId?: string | null): string | null {
  const normalized = typeof userId === 'string' ? userId.trim() : '';
  return normalized ? `${STORAGE_KEY_PREFIX}${normalized}` : null;
}

function sanitizePayload(raw: unknown): CheckOutPayload | null {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    return null;
  }
  const candidate = raw as { paymentAmount?: unknown };
  if (candidate.paymentAmount === undefined) {
    return {};
  }
  if (typeof candidate.paymentAmount === 'number' && Number.isFinite(candidate.paymentAmount)) {
    return { paymentAmount: candidate.paymentAmount };
  }
  return null;
}

function sanitizeAttempt(raw: unknown, now: number): StoredCheckOutAttempt | null {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    return null;
  }
  const item = raw as {
    reservationId?: unknown;
    key?: unknown;
    payload?: unknown;
    amountDue?: unknown;
    savedAt?: unknown;
  };
  if (typeof item.reservationId !== 'string' || !item.reservationId.trim()) return null;
  if (typeof item.key !== 'string' || !item.key.trim()) return null;
  if (typeof item.amountDue !== 'number' || !Number.isFinite(item.amountDue)) return null;
  if (typeof item.savedAt !== 'number' || !Number.isFinite(item.savedAt)) return null;
  if (now - item.savedAt > IDEMPOTENCY_TTL_MS) return null;

  const payload = sanitizePayload(item.payload);
  if (!payload) return null;

  return {
    reservationId: item.reservationId,
    key: item.key,
    payload,
    amountDue: item.amountDue,
    savedAt: item.savedAt,
  };
}

function writeList(storageKey: string, items: StoredCheckOutAttempt[]): void {
  try {
    if (items.length === 0) {
      window.sessionStorage.removeItem(storageKey);
    } else {
      window.sessionStorage.setItem(storageKey, JSON.stringify(items));
    }
  } catch {
    // Bỏ qua lỗi khi sessionStorage không khả dụng hoặc đầy bộ nhớ.
  }
}

export const pendingCheckOutStorage = {
  getKey: getStorageKey,

  load(userId?: string | null, now: number = Date.now()): StoredCheckOutAttempt[] {
    const storageKey = getStorageKey(userId);
    if (!storageKey) return [];

    try {
      const raw = window.sessionStorage.getItem(storageKey);
      if (!raw) return [];
      const parsed: unknown = JSON.parse(raw);
      if (!Array.isArray(parsed)) return [];

      const seen = new Set<string>();
      const valid: StoredCheckOutAttempt[] = [];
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
    attempt: Omit<StoredCheckOutAttempt, 'savedAt'> & { savedAt?: number },
    now: number = Date.now(),
  ): StoredCheckOutAttempt[] {
    const payload = sanitizePayload(attempt.payload) ?? {};
    const current = pendingCheckOutStorage.load(userId, now);
    // BR-90: hạn 24 giờ của Idempotency-Key tính từ lần gửi đầu. Thử lại cùng đơn, cùng key thì giữ savedAt cũ,
    // không làm mới, để phía client không giữ key lâu hơn phía máy chủ.
    const existing = current.find(
      (item) => item.reservationId === attempt.reservationId && item.key === attempt.key,
    );
    const savedAt = typeof attempt.savedAt === 'number' && Number.isFinite(attempt.savedAt)
      ? attempt.savedAt
      : existing?.savedAt ?? now;
    const record: StoredCheckOutAttempt = {
      reservationId: attempt.reservationId,
      key: attempt.key,
      payload,
      amountDue: attempt.amountDue,
      savedAt,
    };

    const next = [record, ...current.filter((item) => item.reservationId !== record.reservationId)];
    const storageKey = getStorageKey(userId);
    if (storageKey) {
      writeList(storageKey, next);
    }
    return next;
  },

  remove(userId: string | null | undefined, reservationId: string, now: number = Date.now()): StoredCheckOutAttempt[] {
    const current = pendingCheckOutStorage.load(userId, now);
    const next = current.filter((item) => item.reservationId !== reservationId);
    const storageKey = getStorageKey(userId);
    if (storageKey) {
      writeList(storageKey, next);
    }
    return next;
  },
};
