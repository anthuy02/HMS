/**
 * BR-70: mật khẩu dài 8..64 code point Unicode sau khi chuẩn hóa NFC.
 * Tuyệt đối không trim: khoảng trắng đầu/cuối là ký tự hợp lệ.
 */
export const PASSWORD_MIN = 8;
export const PASSWORD_MAX = 64;

export const normalizePassword = (password: string): string => password.normalize('NFC');

export function validatePassword(password: string): string | null {
  const length = [...normalizePassword(password)].length;
  if (length < PASSWORD_MIN || length > PASSWORD_MAX) {
    return `Mật khẩu phải dài từ ${PASSWORD_MIN} đến ${PASSWORD_MAX} ký tự (BR-70).`;
  }
  return null;
}

export const USERNAME_PATTERN = /^[a-zA-Z0-9._]{4,30}$/;
export const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
export const PHONE_PATTERN = /^\d{9,11}$/;

export function validateUsername(username: string): string | null {
  return USERNAME_PATTERN.test(username)
    ? null
    : 'Tên đăng nhập gồm 4–30 ký tự: chữ cái, số, dấu chấm (.) hoặc gạch dưới (_).';
}

export function validateEmail(email: string): string | null {
  if (!email) return null;
  return email.length <= 100 && EMAIL_PATTERN.test(email) ? null : 'Email không đúng định dạng (tối đa 100 ký tự).';
}

export function validatePhone(phone: string): string | null {
  if (!phone) return null;
  return PHONE_PATTERN.test(phone) ? null : 'Số điện thoại gồm 9–11 chữ số.';
}
