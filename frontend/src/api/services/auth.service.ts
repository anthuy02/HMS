import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { mockHandlers } from '../../mocks/mockHandlers';
import { LoginCredentials, AuthResponse, Role, User } from '../../types/rbac.types';
import { toAuthError } from '../authError';
import { normalizePassword } from '../../utils/passwordPolicy';

type ApiUser = Pick<User, 'id' | 'username' | 'role'> & {
  fullName?: string | null;
  email?: string | null;
  phone?: string | null;
  createdAt?: string | null;
  active: boolean;
};

const toUser = ({ active, fullName, email, phone, createdAt, ...user }: ApiUser): User => ({
  ...user,
  fullName: fullName ?? '',
  isActive: active,
  email: email ?? '',
  phone: phone ?? '',
  createdAt: createdAt ?? '',
});

export interface CreateUserInput {
  username: string;
  role: Role;
  password: string;
  email?: string;
  phone?: string;
}

export const authService = {
  login: async (credentials: LoginCredentials): Promise<AuthResponse> => {
    // BR-70: chuẩn hóa NFC, không trim mật khẩu.
    const payload = { ...credentials, password: normalizePassword(credentials.password) };
    try {
      if (isMock) return await mockHandlers.login(payload);
      const { data } = await axiosClient.post<{ token: string; user: ApiUser }>('/auth/login', payload);
      return { token: data.token, user: toUser(data.user) };
    } catch (error) {
      throw toAuthError(error);
    }
  },

  /** BR-73: thu hồi token ngay. 401 (token đã hết hạn) vẫn coi là đã đăng xuất. */
  logout: async (token: string): Promise<void> => {
    if (isMock) return;
    await axiosClient.post('/auth/logout', null, {
      headers: { Authorization: `Bearer ${token}` },
      validateStatus: (status) => status < 500,
    });
  },

  getUsers: async (): Promise<User[]> => {
    if (isMock) return mockHandlers.getUsers();
    const res = await axiosClient.get<ApiUser[]>('/auth/users');
    return res.data.map(toUser);
  },

  createUser: async ({ username, role, password, email, phone }: CreateUserInput): Promise<User> => {
    const normalized = normalizePassword(password);
    if (isMock) {
      return mockHandlers.createUser({
        username,
        role,
        password: normalized,
        fullName: username,
        email: email || `${username.toLowerCase()}@hotel.com`,
        phone: phone ?? '',
        isActive: true,
      });
    }
    const res = await axiosClient.post<ApiUser>('/auth/users', {
      username,
      role,
      password: normalized,
      ...(email ? { email } : {}),
      ...(phone ? { phone } : {}),
    });
    return toUser(res.data);
  },

  toggleUserActive: async (userId: string, currentAdminId: string): Promise<User> => {
    if (isMock) return mockHandlers.toggleUserActive(userId, currentAdminId);
    const res = await axiosClient.patch<ApiUser>(`/auth/users/${userId}/toggle-active`);
    return toUser(res.data);
  },

  updateUserRole: async (userId: string, role: Role, currentAdminId: string): Promise<User> => {
    if (isMock) return mockHandlers.updateUserRole(userId, role, currentAdminId);
    const res = await axiosClient.put<ApiUser>(`/auth/users/${userId}`, { role });
    return toUser(res.data);
  },

  resetPassword: async (userId: string, password: string): Promise<void> => {
    const normalized = normalizePassword(password);
    if (isMock) return mockHandlers.resetUserPassword(userId, normalized);
    await axiosClient.put(`/auth/users/${userId}/password`, { password: normalized });
  },
};
