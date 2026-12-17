import React from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuth } from '../../app/providers/AuthProvider';
import { getDefaultRoute } from '../../utils/rbac';
import { Button } from '../common/Button';

const ROLE_LABELS = {
  ADMIN: 'Quản trị viên',
  MANAGER: 'Quản lý',
  RECEPTIONIST: 'Lễ tân',
  HOUSEKEEPER: 'Buồng phòng',
} as const;

/** Khối lỗi 403 (BR-77): người dùng đã đăng nhập nhưng không đủ quyền; giữ nguyên URL, không về /login. */
export const ForbiddenView: React.FC<{ deniedUrl?: string }> = ({ deniedUrl }) => {
  const navigate = useNavigate();
  const { role } = useAuth();
  const home = role ? getDefaultRoute(role) : '/login';

  return (
    <div role="alert" style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', minHeight: '60vh', textAlign: 'center', padding: '24px' }}>
      <div style={{ fontSize: '72px', fontWeight: 900, color: '#ef4444', lineHeight: 1 }}>403</div>
      <h2 style={{ fontSize: '24px', fontWeight: 700, color: '#1e293b', margin: '8px 0' }}>
        Truy cập Bị từ chối — Không có quyền truy cập
      </h2>
      <p style={{ fontSize: '14px', color: '#64748b', maxWidth: '480px', lineHeight: 1.6, margin: '0 0 24px' }}>
        Vai trò hiện tại của bạn{role ? <> (<b>{ROLE_LABELS[role]}</b>)</> : null} không được cấp quyền truy cập
        {deniedUrl ? <> vào đường dẫn <code style={{ backgroundColor: '#fee2e2', color: '#b91c1c', padding: '2px 8px', borderRadius: '4px', overflowWrap: 'anywhere' }}>{deniedUrl}</code></> : ' trang này'}.
      </p>
      <Button variant="primary" onClick={() => navigate(home, { replace: true })}>
        Về trang làm việc chính
      </Button>
    </div>
  );
};
