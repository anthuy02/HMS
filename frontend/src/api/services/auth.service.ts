import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { mockHandlers } from '../../mocks/mockHandlers';
import { LoginCredentials, AuthResponse, User } from '../../types/rbac.types';

type ApiUser = Pick<User, 'id' | 'username' | 'fullName' | 'role'> &
  { email?: string | null; phone?: string | null; createdAt?: string | null; active: boolean };

const toUser = ({ active, email, phone, createdAt, ...user }: ApiUser): User => ({
  ...user,
  isActive: active,
  email: email ?? '',
  phone: phone ?? '',
  createdAt: createdAt ?? '',
});

export const authService = {
  logout: async (token: string): Promise<void> => {
    if (isMock) return;
    await axiosClient.post('/auth/logout', null, { headers: { Authorization: `Bearer ${token}` } });
  },

  login: async (credentials: LoginCredentials): Promise<AuthResponse> => {
    if (isMock) return mockHandlers.login(credentials);
    const { data } = await axiosClient.post<{ token: string; user: ApiUser }>('/auth/login', credentials);
    return { token: data.token, user: toUser(data.user) };
  },

  getUsers: async (): Promise<User[]> => {
    if (isMock) return mockHandlers.getUsers();
    const res = await axiosClient.get<ApiUser[]>('/auth/users');
    return res.data.map(toUser);
  },

  createUser: async (userData: Omit<User, 'id' | 'createdAt'> & { password?: string }): Promise<User> => {
    if (isMock) return mockHandlers.createUser(userData);
    const { username, role, password } = userData;
    const res = await axiosClient.post<ApiUser>('/auth/users', { username, role, password });
    return toUser(res.data);
  },

  toggleUserActive: async (userId: string, currentAdminId: string): Promise<User> => {
    if (isMock) return mockHandlers.toggleUserActive(userId, currentAdminId);
    const res = await axiosClient.patch<ApiUser>(`/auth/users/${userId}/toggle-active`);
    return toUser(res.data);
  },

  updateUser: async (userId: string, updateData: Partial<User>): Promise<User> => {
    if (isMock) {
      const users = (await mockHandlers.getUsers()) as any[];
      const user = users.find((u) => u.id === userId);
      if (!user) throw new Error('Người dùng không tồn tại.');
      Object.assign(user, updateData);
      return user;
    }
    const res = await axiosClient.put<ApiUser>(`/auth/users/${userId}`, { role: updateData.role });
    return toUser(res.data);
  },
};
