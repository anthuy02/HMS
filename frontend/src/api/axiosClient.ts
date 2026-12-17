import axios from 'axios';
import { apiBaseUrl } from './config';
import { clearStoredSession, rememberReturnTo, SESSION_EXPIRED_EVENT } from './session';

export const axiosClient = axios.create({
  baseURL: apiBaseUrl,
  headers: { 'Content-Type': 'application/json' },
  timeout: 10000,
});

axiosClient.interceptors.request.use((config) => {
  const token = localStorage.getItem('token');
  if (token && config.url !== '/auth/login' && !config.headers.has('Authorization')) {
    config.headers.set('Authorization', `Bearer ${token}`);
  }
  return config;
});

axiosClient.interceptors.response.use(
  (response) => response,
  (error: unknown) => {
    if (axios.isAxiosError<{ message?: unknown }>(error)) {
      const token = localStorage.getItem('token');
      const sentAuthorization = error.config?.headers.get('Authorization');
      if (error.response?.status === 401 && error.config?.url !== '/auth/login' && error.config?.url !== '/auth/logout' &&
          (!token || sentAuthorization === `Bearer ${token}`)) {
        rememberReturnTo();
        clearStoredSession();
        window.dispatchEvent(new Event(SESSION_EXPIRED_EVENT));
      }
      const message = error.response?.data?.message;
      if (typeof message === 'string' && message.trim()) {
        error.message = message;
      } else if (error.response?.status === 403) {
        error.message = 'Bạn không có quyền thực hiện thao tác này.';
      } else if (!error.response && !axios.isCancel(error)) {
        error.message = 'Không kết nối được máy chủ. Vui lòng thử lại.';
      }
    }
    return Promise.reject(error);
  }
);

export default axiosClient;
