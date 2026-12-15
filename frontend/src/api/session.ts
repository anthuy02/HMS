export const SESSION_EXPIRED_EVENT = 'hms:session-expired';

const RETURN_TO_KEY = 'hms:return-to';
/** Cờ mock: đã đăng xuất chủ động nên không tự đăng nhập lại tài khoản mặc định khi tải lại trang. */
export const MOCK_LOGGED_OUT_KEY = 'hms:mock-logged-out';

export function clearStoredSession() {
  localStorage.removeItem('currentUser');
  localStorage.removeItem('token');
  localStorage.setItem(MOCK_LOGGED_OUT_KEY, '1');
}

/** Lưu đường dẫn hiện tại (pathname + search) để quay lại sau khi đăng nhập lại (BR-72). */
export function rememberReturnTo(path = window.location.pathname + window.location.search) {
  if (path.startsWith('/login') || path.startsWith('/403') || path === '/') return;
  sessionStorage.setItem(RETURN_TO_KEY, path);
}

export function readReturnTo(): string | null {
  return sessionStorage.getItem(RETURN_TO_KEY);
}

export function clearReturnTo() {
  sessionStorage.removeItem(RETURN_TO_KEY);
}
