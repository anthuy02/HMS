import React, { useState } from 'react';
import { UserCog } from 'lucide-react';
import { authService } from '../../../api/services/auth.service';
import { useMockApi } from '../../../api/config';
import { User, Role } from '../../../types/rbac.types';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { LuxuryInput, LuxurySelect } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { ROLE_OPTIONS } from '../../../utils/rbac';
import {
  PASSWORD_MAX,
  PASSWORD_MIN,
  validateEmail,
  validatePassword,
  validatePhone,
  validateUsername,
} from '../../../utils/passwordPolicy';

interface UserFormModalProps {
  existingUsers: User[];
  onClose: () => void;
  onSuccess: () => void;
}

type FieldErrors = Partial<Record<'username' | 'email' | 'phone' | 'password', string>>;

const errorStyle: React.CSSProperties = { margin: '4px 0 0', fontSize: '12px', color: '#ba1a1a' };

/** Tạo tài khoản nhân viên (UC-02, BR-70, BR-93). Được mount khi mở để state luôn sạch. */
export const UserFormModal: React.FC<UserFormModalProps> = ({ existingUsers, onClose, onSuccess }) => {
  const { notify } = useNotification();
  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  const [role, setRole] = useState<Role>('RECEPTIONIST');
  const [password, setPassword] = useState('');
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  const validate = (): FieldErrors => {
    const name = username.trim();
    const errors: FieldErrors = {};
    const usernameError = validateUsername(name);
    if (usernameError) errors.username = usernameError;
    else if (existingUsers.some((u) => u.username.toLowerCase() === name.toLowerCase())) {
      errors.username = 'Tên đăng nhập đã tồn tại (không phân biệt hoa thường).';
    }
    // API thật (CreateUserRequest) không lưu email/SĐT nên chỉ kiểm tra khi form có các trường này.
    if (useMockApi) {
      const emailError = validateEmail(email.trim());
      if (emailError) errors.email = emailError;
      const phoneError = validatePhone(phone.trim());
      if (phoneError) errors.phone = phoneError;
    }
    const passwordError = validatePassword(password);
    if (passwordError) errors.password = passwordError;
    return errors;
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (loading) return;
    setError('');
    const errors = validate();
    setFieldErrors(errors);
    if (Object.keys(errors).length) return;

    setLoading(true);
    try {
      const name = username.trim();
      await authService.createUser({ username: name, role, password, ...(useMockApi ? { email: email.trim(), phone: phone.trim() } : {}) });
      notify({ title: 'Đã tạo tài khoản', message: `Đã tạo tài khoản ${name}.`, type: 'success', addToCenter: true });
      onSuccess();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Không thể tạo tài khoản.');
      setLoading(false);
    }
  };

  const describe = (key: keyof FieldErrors) => (fieldErrors[key] ? { 'aria-invalid': true, 'aria-describedby': `user-${key}-error` } : {});
  const fieldError = (key: keyof FieldErrors) =>
    fieldErrors[key] ? <p id={`user-${key}-error`} role="alert" style={errorStyle}>{fieldErrors[key]}</p> : null;

  return (
    <Modal
      isOpen
      onClose={onClose}
      title="Thêm nhân viên mới"
      badge="SCR-USR-01"
      subtitle="Tạo tài khoản phân quyền theo vai trò (BR-93)"
      maxWidth="500px"
      footer={
        <>
          <Button type="button" variant="outline" onClick={onClose} disabled={loading}>
            Hủy
          </Button>
          <Button type="submit" form="user-form-modal" variant="primary" isLoading={loading} disabled={loading}>
            {loading ? 'Đang lưu...' : 'Thêm nhân viên'}
          </Button>
        </>
      }
    >
      {error && (
        <div role="alert" style={{ padding: '10px 14px', backgroundColor: '#fef2f2', color: '#ba1a1a', borderRadius: '8px', fontSize: '12.5px', border: '1px solid #fecaca' }}>
          {error}
        </div>
      )}

      <form id="user-form-modal" noValidate onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}>
        <ModalSection title="Thông tin tài khoản & Phân quyền" icon={<UserCog size={14} color="#5c4638" />}>
          <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
            <div>
              <LuxuryInput
                id="user-username"
                label="Tên đăng nhập"
                requiredMark
                autoComplete="off"
                maxLength={30}
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                {...describe('username')}
              />
              {fieldError('username')}
            </div>
            {useMockApi && <div>
              <LuxuryInput
                id="user-email"
                label="Email (không bắt buộc)"
                type="email"
                autoComplete="off"
                maxLength={100}
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                {...describe('email')}
              />
              {fieldError('email')}
            </div>}
            {useMockApi && <div>
              <LuxuryInput
                id="user-phone"
                label="Số điện thoại (không bắt buộc)"
                inputMode="numeric"
                autoComplete="off"
                maxLength={11}
                value={phone}
                onChange={(e) => setPhone(e.target.value)}
                {...describe('phone')}
              />
              {fieldError('phone')}
            </div>}
            <LuxurySelect
              id="user-role"
              label="Vai trò"
              value={role}
              onChange={(e) => setRole(e.target.value as Role)}
              options={ROLE_OPTIONS}
            />
            <div>
              <LuxuryInput
                id="user-password"
                label={`Mật khẩu khởi tạo (${PASSWORD_MIN}–${PASSWORD_MAX} ký tự)`}
                requiredMark
                type="password"
                autoComplete="new-password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                {...describe('password')}
              />
              {fieldError('password')}
            </div>
          </div>
        </ModalSection>
      </form>
    </Modal>
  );
};
