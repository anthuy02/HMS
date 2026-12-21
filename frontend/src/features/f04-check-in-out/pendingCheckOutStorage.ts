import type { CheckOutPayload } from '../../api/services/stay.service';

export interface StoredCheckOutAttempt {
  reservationId: string;
  key: string;
  payload: CheckOutPayload;
  amountDue: number;
  savedAt: number;
  /**
   * true khi lần gửi gần nhất bị chặn ở bước xác thực (401) và trước đó chưa có lần gửi nào mơ hồ (C4, PR #37 vòng 4).
   * Sau khi đăng nhập lại, lần gửi tiếp (cùng key, cùng payload) được phân loại như lần gửi đầu.
   * Bản ghi ghi trước khi gửi (write-ahead) luôn không có cờ này.
   */
  awaitingAuth?: true;
}

const STORAGE_KEY_PREFIX = 'hms.pendingCheckOuts.v1.';
const IDEMPOTENCY_TTL_MS = 24 * 60 * 60 * 1000;

/**
 * BR-90: Idempotency-Key hết hạn đúng tại mốc 24 giờ kể từ lần gửi đầu (cùng quy ước với máy chủ:
 * `!now.isBefore(createdAt + 24h)`). Dùng chung cho lúc đọc sessionStorage và lúc ngay trước khi thử lại.
 */
export function isPendingCheckOutExpired(savedAt: number, now: number = Date.now()): boolean {
  return now - savedAt >= IDEMPOTENCY_TTL_MS;
}

export interface SavePendingCheckOutResult {
  items: StoredCheckOutAttempt[];
  /** false khi không ghi được vào sessionStorage (không có người dùng, storage bị chặn hoặc đầy, hoặc lần gửi đã hết hạn). */
  persisted: boolean;
}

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
    awaitingAuth?: unknown;
  };
  if (typeof item.reservationId !== 'string' || !item.reservationId.trim()) return null;
  if (typeof item.key !== 'string' || !item.key.trim()) return null;
  if (typeof item.amountDue !== 'number' || !Number.isFinite(item.amountDue)) return null;
  if (typeof item.savedAt !== 'number' || !Number.isFinite(item.savedAt)) return null;
  if (isPendingCheckOutExpired(item.savedAt, now)) return null;

  const payload = sanitizePayload(item.payload);
  if (!payload) return null;

  const awaitingAuth = item.awaitingAuth === true ? { awaitingAuth: true as const } : {};
  return {
    reservationId: item.reservationId,
    key: item.key,
    payload,
    amountDue: item.amountDue,
    savedAt: item.savedAt,
    ...awaitingAuth,
  };
}

/** Trả false khi sessionStorage không khả dụng hoặc đầy bộ nhớ, để nơi gọi quyết định có gửi request hay không. */
function writeList(storageKey: string, items: StoredCheckOutAttempt[]): boolean {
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
  ): SavePendingCheckOutResult {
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
      ...(attempt.awaitingAuth === true ? { awaitingAuth: true as const } : {}),
    };

    const others = current.filter((item) => item.reservationId !== record.reservationId);
    // Lần gửi đã quá 24 giờ thì không lưu lại với mốc mới (BR-90); nơi gọi phải bỏ key cũ.
    if (isPendingCheckOutExpired(record.savedAt, now)) {
      return { items: others, persisted: false };
    }
    const next = [record, ...others];
    const storageKey = getStorageKey(userId);
    const persisted = storageKey ? writeList(storageKey, next) : false;
    return { items: next, persisted };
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
