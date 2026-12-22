export interface CheckInAttempt {
  reservationId: string;
  roomId: string;
  roomNumber?: string;
  key: string;
  savedAt: number;
  awaitingAuth?: true;
}

const TTL_MS = 24 * 60 * 60 * 1000;
const storageKey = (userId: string) => `hms.pendingCheckIns.v1.${userId}`;

export function isCheckInAttemptExpired(attempt: CheckInAttempt): boolean {
  return Date.now() - attempt.savedAt >= TTL_MS;
}

function readAttempt(value: unknown): CheckInAttempt | null {
  if (!value || typeof value !== 'object') return null;
  const { reservationId, roomId, roomNumber, key, savedAt, awaitingAuth } = value as Partial<CheckInAttempt>;
  if (typeof reservationId !== 'string' || !reservationId || typeof roomId !== 'string' || !roomId ||
      typeof key !== 'string' || !key || typeof savedAt !== 'number' || !Number.isFinite(savedAt)) return null;
  return {
    reservationId, roomId, key, savedAt,
    ...(typeof roomNumber === 'string' ? { roomNumber } : {}),
    ...(awaitingAuth === true ? { awaitingAuth: true } : {}),
  };
}

function load(userId?: string): CheckInAttempt[] {
  if (!userId) return [];
  try {
    const data: unknown = JSON.parse(sessionStorage.getItem(storageKey(userId)) ?? '[]');
    if (!Array.isArray(data)) return [];
    return data.map(readAttempt).filter((item): item is CheckInAttempt =>
      item !== null && !isCheckInAttemptExpired(item),
    );
  } catch {
    return [];
  }
}

function update(userId: string | undefined, attempt: CheckInAttempt, keep: boolean): boolean {
  if (!userId) return false;
  try {
    const current = load(userId).filter((item) => item.reservationId !== attempt.reservationId);
    const next = keep ? [attempt, ...current] : current;
    if (next.length) sessionStorage.setItem(storageKey(userId), JSON.stringify(next));
    else sessionStorage.removeItem(storageKey(userId));
    return true;
  } catch {
    return false;
  }
}

export const pendingCheckInStorage = { load, update };
