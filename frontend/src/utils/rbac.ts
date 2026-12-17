import type { Role } from '../types/rbac.types';

/**
 * Ma trận phân quyền truy cập màn hình theo 4 vai trò (BR-75, BR-77, BR-79, G04).
 * Là nguồn duy nhất cho router guard, Sidebar và trang mặc định.
 * Quyền Đọc/Ghi chi tiết trong từng màn hình do trang đó tự kiểm soát.
 */
const ALL: Role[] = ['ADMIN', 'MANAGER', 'RECEPTIONIST', 'HOUSEKEEPER'];
const FRONT: Role[] = ['MANAGER', 'RECEPTIONIST'];

export const ROUTE_ROLES = {
  overview: ['ADMIN', 'MANAGER', 'RECEPTIONIST'],
  users: ['ADMIN'],
  systemSettings: ['ADMIN', 'MANAGER', 'RECEPTIONIST'],
  rooms: ALL,
  reservations: FRONT,
  frontDesk: FRONT,
  billing: FRONT,
  housekeeping: ['MANAGER', 'RECEPTIONIST', 'HOUSEKEEPER'],
  services: ['ADMIN', 'MANAGER', 'RECEPTIONIST'],
  serviceOrders: FRONT,
  reports: ['ADMIN', 'MANAGER'],
  shiftReport: ['ADMIN', 'MANAGER', 'RECEPTIONIST'],
} satisfies Record<string, Role[]>;

export interface NavItem {
  to: string;
  label: string;
  iconType: 'dashboard' | 'calendar' | 'door' | 'bed' | 'service' | 'users' | 'receipt' | 'chart' | 'settings' | 'broom';
  roles: Role[];
}

export const NAV_ITEMS: NavItem[] = [
  { to: '/overview', label: 'Tổng quan', iconType: 'dashboard', roles: ROUTE_ROLES.overview },
  { to: '/reservations', label: 'Đặt phòng', iconType: 'calendar', roles: ROUTE_ROLES.reservations },
  { to: '/front-desk', label: 'Check-in & Check-out', iconType: 'door', roles: ROUTE_ROLES.frontDesk },
  { to: '/rooms', label: 'Phòng', iconType: 'bed', roles: ROUTE_ROLES.rooms },
  { to: '/housekeeping', label: 'Nhiệm vụ dọn phòng', iconType: 'broom', roles: ROUTE_ROLES.housekeeping },
  { to: '/services', label: 'Dịch vụ', iconType: 'service', roles: ROUTE_ROLES.services },
  { to: '/service-orders', label: 'Gọi dịch vụ phòng', iconType: 'service', roles: ROUTE_ROLES.serviceOrders },
  { to: '/billing', label: 'Hóa đơn / Quyết toán', iconType: 'receipt', roles: ROUTE_ROLES.billing },
  { to: '/users', label: 'Tài khoản nhân viên', iconType: 'users', roles: ROUTE_ROLES.users },
  { to: '/reports', label: 'Báo cáo', iconType: 'chart', roles: ROUTE_ROLES.reports },
  { to: '/system-settings', label: 'Cấu hình hệ thống', iconType: 'settings', roles: ROUTE_ROLES.systemSettings },
];

/** Các đường dẫn con cũng chịu cùng quy tắc với đường dẫn cha (vd /billing/:id). */
const PATH_RULES: Array<[string, Role[]]> = [
  ['/overview', ROUTE_ROLES.overview],
  ['/users', ROUTE_ROLES.users],
  ['/system-settings', ROUTE_ROLES.systemSettings],
  ['/rooms', ROUTE_ROLES.rooms],
  ['/reservations', ROUTE_ROLES.reservations],
  ['/front-desk', ROUTE_ROLES.frontDesk],
  ['/billing', ROUTE_ROLES.billing],
  ['/housekeeping', ROUTE_ROLES.housekeeping],
  ['/services', ROUTE_ROLES.services],
  ['/service-orders', ROUTE_ROLES.serviceOrders],
  ['/reports/shift', ROUTE_ROLES.shiftReport],
  ['/reports', ROUTE_ROLES.reports],
];

export function getDefaultRoute(role: Role): string {
  return role === 'HOUSEKEEPER' ? '/housekeeping' : '/overview';
}

/** Trả về true nếu `role` được vào `path` (path có thể kèm query/hash). */
export function canAccessPath(role: Role, path: string): boolean {
  const pathname = path.split(/[?#]/)[0].replace(/\/+$/, '') || '/';
  if (pathname === '/') return true;
  const rule = PATH_RULES.find(([prefix]) => pathname === prefix || pathname.startsWith(`${prefix}/`));
  return rule ? rule[1].includes(role) : false;
}

/** Đường dẫn quay lại sau đăng nhập: giữ trang cũ nếu vai trò mới được phép, ngược lại về trang mặc định. */
export function resolvePostLoginPath(role: Role, requested?: string | null): string {
  if (!requested || requested === '/' || requested.startsWith('/login') || requested.startsWith('/403')) {
    return getDefaultRoute(role);
  }
  return canAccessPath(role, requested) ? requested : getDefaultRoute(role);
}

export const ROLE_LABELS: Record<Role, string> = {
  ADMIN: 'Quản trị viên',
  MANAGER: 'Quản lý',
  RECEPTIONIST: 'Lễ tân',
  HOUSEKEEPER: 'Nhân viên buồng phòng',
};

export const ROLE_OPTIONS = (Object.keys(ROLE_LABELS) as Role[]).map((value) => ({ value, label: ROLE_LABELS[value] }));
