export const SESSION_EXPIRED_EVENT = 'hms:session-expired';

export function clearStoredSession() {
  localStorage.removeItem('currentUser');
  localStorage.removeItem('token');
}
