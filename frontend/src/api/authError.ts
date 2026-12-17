import axios from 'axios';

export type AuthErrorCode = 'ACCOUNT_LOCKED' | 'ACCOUNT_DISABLED' | 'INVALID_CREDENTIALS' | 'INVALID_INPUT' | 'UNKNOWN';

export const LOCK_MINUTES = 15;

/** Lỗi đăng nhập đã chuẩn hóa (BR-71, BR-93). */
export class AuthError extends Error {
  code: AuthErrorCode;
  lockedUntil?: string;
  constructor(code: AuthErrorCode, message: string, lockedUntil?: string) {
    super(message);
    this.name = 'AuthError';
    this.code = code;
    this.lockedUntil = lockedUntil;
  }
}

/** Định dạng thời điểm theo múi giờ nghiệp vụ Asia/Ho_Chi_Minh (UTC+7). */
export function formatVietnamTime(iso: string | Date): string {
  const date = typeof iso === 'string' ? new Date(iso) : iso;
  return new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    hour: '2-digit',
    minute: '2-digit',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour12: false,
  }).format(date);
}

export function lockedMessage(lockedUntil?: string | null): string {
  const until = lockedUntil ? new Date(lockedUntil) : null;
  if (until && !Number.isNaN(until.getTime())) {
    return `Tài khoản bị khóa ${LOCK_MINUTES} phút do nhập sai mật khẩu 5 lần liên tiếp. Thời điểm mở khóa: ${formatVietnamTime(until)} (giờ Việt Nam, UTC+7).`;
  }
  // Backend chưa trả lockedUntil: không tự suy ra giờ cụ thể (mỗi lần thử lại sẽ lệch).
  return `Tài khoản bị khóa ${LOCK_MINUTES} phút kể từ lần nhập sai thứ 5. Vui lòng thử lại sau.`;
}

export const DISABLED_MESSAGE = 'Tài khoản đã bị vô hiệu hóa. Vui lòng liên hệ Quản trị viên (Admin) để được hỗ trợ.';

export function toAuthError(error: unknown): AuthError {
  if (error instanceof AuthError) return error;
  if (axios.isAxiosError<{ code?: string; message?: string; lockedUntil?: string }>(error)) {
    const status = error.response?.status;
    const data = error.response?.data;
    const code = String(data?.code ?? '').toUpperCase();
    if (status === 423 || code.includes('LOCKED')) {
      return new AuthError('ACCOUNT_LOCKED', lockedMessage(data?.lockedUntil), data?.lockedUntil);
    }
    if (code.includes('DISABLED') || code.includes('INACTIVE')) {
      return new AuthError('ACCOUNT_DISABLED', DISABLED_MESSAGE);
    }
    if (status === 401 || code.includes('INVALID')) {
      return new AuthError('INVALID_CREDENTIALS', 'Tên đăng nhập hoặc mật khẩu không chính xác.');
    }
    return new AuthError('UNKNOWN', error.message || 'Đăng nhập thất bại.');
  }
  return new AuthError('UNKNOWN', error instanceof Error ? error.message : 'Đăng nhập thất bại.');
}

/** HTTP 409 – vi phạm quy tắc nghiệp vụ/đồng thời, ví dụ bảo vệ Admin (BR-94). */
export class ConflictError extends Error {
  status = 409 as const;
  constructor(message: string) {
    super(message);
    this.name = 'ConflictError';
  }
}

export function isConflict(error: unknown): boolean {
  return error instanceof ConflictError || (axios.isAxiosError(error) && error.response?.status === 409);
}
