import React, { useState } from 'react';
import { KeyRound } from 'lucide-react';
import { authService } from '../../../api/services/auth.service';
import { isConflict } from '../../../api/authError';
import { User, Role } from '../../../types/rbac.types';
import { Modal } from '../../../components/common/Modal';
import { LuxuryInput, LuxurySelect } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { ROLE_OPTIONS } from '../../../utils/rbac';
import { PASSWORD_MAX, PASSWORD_MIN, validatePassword } from '../../../utils/passwordPolicy';

const alertStyle: React.CSSProperties = {
  padding: '10px 14px',
  backgroundColor: '#fef2f2',
  color: '#ba1a1a',
  borderRadius: '8px',
  fontSize: '12.5px',
  border: '1px solid #fecaca',
};

interface ChangeRoleModalProps {
  target: User;
  currentAdminId: string;
  onClose: () => void;
  onSuccess: () => void;
  /** 409: dữ liệu đã thay đổi (vd. hai Admin thao tác đồng thời) → cha tải lại danh sách. */
  onConflict: (message: string) => void;
}

export const ChangeRoleModal: React.FC<ChangeRoleModalProps> = ({ target, currentAdminId, onClose, onSuccess, onConflict }) => {
  const { notify } = useNotification();
  const [role, setRole] = useState<Role>(target.role);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (loading || role === target.role) return;
    setError('');
    setLoading(true);
    try {
      await authService.updateUserRole(target.id, role, currentAdminId);
      notify({ title: 'Đã đổi vai trò', message: `Tài khoản ${target.username} đã được cập nhật vai trò.`, type: 'success', addToCenter: true });
      onSuccess();
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Không thể đổi vai trò.';
      if (isConflict(err)) onConflict(message);
      else {
        setError(message);
        setLoading(false);
      }
    }
  };

  return (
    <Modal
      isOpen
      onClose={onClose}
      title="Đổi vai trò"
      subtitle={`Tài khoản ${target.username}. Các phiên đang hoạt động sẽ bị thu hồi.`}
      maxWidth="460px"
      footer={
        <>
          <Button type="button" variant="outline" onClick={onClose} disabled={loading}>Hủy</Button>
          <Button type="submit" form="user-role-form" variant="primary" isLoading={loading} disabled={loading || role === target.role}>
            {loading ? 'Đang lưu...' : 'Lưu vai trò'}
          </Button>
        </>
      }
    >
      {error && <div role="alert" style={alertStyle}>{error}</div>}
      <form id="user-role-form" onSubmit={handleSubmit}>
        <LuxurySelect id="user-role-change" label="Vai trò mới" value={role} onChange={(e) => setRole(e.target.value as Role)} options={ROLE_OPTIONS} />
      </form>
    </Modal>
  );
};

interface ResetPasswordModalProps {
  target: User;
  onClose: () => void;
  onSuccess: () => void;
}

export const ResetPasswordModal: React.FC<ResetPasswordModalProps> = ({ target, onClose, onSuccess }) => {
  const { notify } = useNotification();
  const [password, setPassword] = useState('');
  const [fieldError, setFieldError] = useState('');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (loading) return;
    setError('');
    const invalid = validatePassword(password);
    setFieldError(invalid ?? '');
    if (invalid) return;
    setLoading(true);
    try {
      await authService.resetPassword(target.id, password);
      notify({ title: 'Đã đặt lại mật khẩu', message: `Mật khẩu của ${target.username} đã được đặt lại; các phiên cũ bị thu hồi.`, type: 'success', addToCenter: true });
      onSuccess();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Không thể đặt lại mật khẩu.');
      setLoading(false);
    }
  };

  return (
    <Modal
      isOpen
      onClose={onClose}
      title="Đặt lại mật khẩu"
      subtitle={`Tài khoản ${target.username}`}
      maxWidth="460px"
      footer={
        <>
          <Button type="button" variant="outline" onClick={onClose} disabled={loading}>Hủy</Button>
          <Button type="submit" form="user-password-form" variant="primary" icon={<KeyRound size={15} />} isLoading={loading} disabled={loading}>
            {loading ? 'Đang lưu...' : 'Đặt lại mật khẩu'}
          </Button>
        </>
      }
    >
      {error && <div role="alert" style={alertStyle}>{error}</div>}
      <form id="user-password-form" noValidate onSubmit={handleSubmit}>
        <LuxuryInput
          id="user-reset-password"
          label={`Mật khẩu mới (${PASSWORD_MIN}–${PASSWORD_MAX} ký tự)`}
          requiredMark
          type="password"
          autoComplete="new-password"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          aria-invalid={fieldError ? true : undefined}
          aria-describedby={fieldError ? 'user-reset-password-error' : undefined}
        />
        {fieldError && <p id="user-reset-password-error" role="alert" style={{ margin: '4px 0 0', fontSize: '12px', color: '#ba1a1a' }}>{fieldError}</p>}
      </form>
    </Modal>
  );
};
