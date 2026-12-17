import React, { createContext, useContext, useState, useEffect } from 'react';
import { User, Role, LoginCredentials } from '../../types/rbac.types';
import { authService } from '../../api/services/auth.service';
import { useMockApi } from '../../api/config';
import { clearReturnTo, clearStoredSession, MOCK_LOGGED_OUT_KEY, SESSION_EXPIRED_EVENT } from '../../api/session';
import { useQueryClient } from '@tanstack/react-query';
import { useNotification } from './NotificationProvider';

interface AuthContextType {
  user: User | null;
  role: Role | null;
  token: string | null;
  isAuthenticated: boolean;
  sessionExpired: boolean;
  /** true sau khi người dùng chủ động đăng xuất: không nhớ trang cũ cho lần đăng nhập sau. */
  manualLogout: boolean;
  login: (credentials: LoginCredentials) => Promise<User>;
  logout: () => Promise<void>;
  hasRole: (allowedRoles: Role[]) => boolean;
  switchRole: (newRole: Role) => void;
}

const AuthContext = createContext<AuthContextType | undefined>(undefined);

const DEFAULT_MOCK_USER: User = {
  id: 'u-01',
  username: 'admin01',
  fullName: 'Nguyễn Quản Trị (Admin)',
  email: 'admin01@hotel.com',
  phone: '0901234567',
  role: 'ADMIN',
  isActive: true,
  createdAt: '2026-01-01T00:00:00Z',
};
const DEFAULT_MOCK_TOKEN = 'mock-token-admin01';

export const AuthProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const queryClient = useQueryClient();
  const { notify } = useNotification();
  const [sessionExpired, setSessionExpired] = useState(false);
  const [manualLogout, setManualLogout] = useState(false);
  const [user, setUser] = useState<User | null>(() => {
    const saved = localStorage.getItem('currentUser');
    if (saved) {
      try {
        return JSON.parse(saved);
      } catch {
        // ignore
      }
    }
    // Auto-login default admin in mock mode (trừ khi đã đăng xuất/hết phiên chủ động)
    if (useMockApi && !localStorage.getItem(MOCK_LOGGED_OUT_KEY)) {
      localStorage.setItem('currentUser', JSON.stringify(DEFAULT_MOCK_USER));
      localStorage.setItem('token', DEFAULT_MOCK_TOKEN);
      return DEFAULT_MOCK_USER;
    }
    return null;
  });
  const [token, setToken] = useState<string | null>(() => {
    const saved = localStorage.getItem('token');
    if (saved) return saved;
    if (useMockApi && !localStorage.getItem(MOCK_LOGGED_OUT_KEY)) return DEFAULT_MOCK_TOKEN;
    return null;
  });

  useEffect(() => {
    const expireSession = () => {
      setSessionExpired(true);
      setUser(null);
      setToken(null);
      queryClient.clear();
    };
    const handleStorage = (event: StorageEvent) => {
      if (event.storageArea !== localStorage || !token) return;
      if (event.key === 'token' || event.key === 'currentUser' || event.key === null) {
        if (localStorage.getItem('token') !== token || !localStorage.getItem('currentUser')) {
          expireSession();
        }
      }
    };
    window.addEventListener(SESSION_EXPIRED_EVENT, expireSession);
    window.addEventListener('storage', handleStorage);
    return () => {
      window.removeEventListener(SESSION_EXPIRED_EVENT, expireSession);
      window.removeEventListener('storage', handleStorage);
    };
  }, [queryClient, token]);

  const login = async (credentials: LoginCredentials) => {
    const res = await authService.login(credentials);
    setSessionExpired(false);
    setManualLogout(false);
    queryClient.clear();
    localStorage.removeItem(MOCK_LOGGED_OUT_KEY);
    localStorage.setItem('currentUser', JSON.stringify(res.user));
    localStorage.setItem('token', res.token);
    setUser(res.user);
    setToken(res.token);
    return res.user;
  };

  const logout = async () => {
    if (token) {
      try {
        // BR-73: thu hồi token trước khi xóa phiên ở client.
        await authService.logout(token);
      } catch {
        notify({
          title: 'Đã đăng xuất trên thiết bị này',
          message: 'Chưa xác nhận được việc thu hồi phiên trên máy chủ.',
          type: 'warning',
        });
      }
    }
    if (localStorage.getItem('token') === token) clearStoredSession();
    clearReturnTo();
    setManualLogout(true);
    queryClient.clear();
    setUser(null);
    setToken(null);
  };

  const hasRole = (allowedRoles: Role[]) => {
    if (!user) return false;
    return allowedRoles.includes(user.role);
  };

  const switchRole = (newRole: Role) => {
    if (!user || user.role === 'HOUSEKEEPER' || !useMockApi) return;
    const updated = { ...user, role: newRole };
    setUser(updated);
    localStorage.setItem('currentUser', JSON.stringify(updated));
  };

  return (
    <AuthContext.Provider
      value={{
        user,
        role: user ? user.role : null,
        token,
        isAuthenticated: !!token && !!user,
        sessionExpired,
        manualLogout,
        login,
        logout,
        hasRole,
        switchRole,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
};

export const useAuth = () => {
  const context = useContext(AuthContext);
  if (!context) throw new Error('useAuth must be used within an AuthProvider');
  return context;
};
