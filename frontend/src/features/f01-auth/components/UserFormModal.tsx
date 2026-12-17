import React, { useState, useEffect } from 'react';
import { UserCog } from 'lucide-react';
import { authService } from '../../../api/services/auth.service';
import { useMockApi } from '../../../api/config';
import { User, Role } from '../../../types/rbac.types';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { LuxuryInput, LuxurySelect } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';

interface UserFormModalProps {
  isOpen: boolean;
  userToEdit?: User | null;
  onClose: () => void;
  onSuccess: () => void;
}

export const UserFormModal: React.FC<UserFormModalProps> = ({
  isOpen,
  userToEdit,
  onClose,
  onSuccess,
}) => {
  const { notify } = useNotification();
  const isEdit = !!userToEdit;

  const [username, setUsername] = useState('');
  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  const [role, setRole] = useState<Role>('RECEPTIONIST');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    setError('');
    setUsername(userToEdit?.username ?? '');
    if (userToEdit) {
      setFullName(userToEdit.fullName);
      setEmail(userToEdit.email);
      setPhone(userToEdit.phone || '');
      setRole(userToEdit.role);
      setPassword('');
    } else {
      setFullName('');
      setEmail('');
      setPhone('');
      setRole('RECEPTIONIST');
      setPassword(useMockApi ? 'Hotel@2026' : '');
    }
  }, [userToEdit, isOpen]);

  if (!isOpen) return null;

  const hasChanges =
    !isEdit ||
    Boolean(
      userToEdit &&
        (fullName.trim() !== (userToEdit.fullName || '').trim() ||
          email.trim() !== (userToEdit.email || '').trim() ||
          phone.trim() !== (userToEdit.phone || '').trim() ||
          role !== userToEdit.role)
    );

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');
    setLoading(true);

    try {
      if (isEdit && userToEdit) {
        await authService.updateUser(userToEdit.id, useMockApi ? {
          fullName: fullName.trim(),
          email: email.trim(),
          phone: phone.trim(),
          role,
        } : { role });
        notify({ title: 'Đã cập nhật nhân viên', message: `Đã lưu thay đổi cho ${userToEdit.username}.`, type: 'success' });
      } else {
        await authService.createUser({
          username: useMockApi ? email.split('@')[0] : username.trim(),
          fullName: fullName.trim(),
          email: email.trim(),
          phone: phone.trim(),
          role,
          isActive: true,
          password,
        });
        notify({ title: 'Thêm nhân viên thành công', message: `Đã tạo tài khoản cho ${useMockApi ? fullName.trim() : username.trim()} - ${role}.`, type: 'success', addToCenter: true });
      }
      onSuccess();
    } catch (err: any) {
      setError(err.message || 'Lỗi khi lưu thông tin nhân viên');
    } finally {
      setLoading(false);
    }
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title={isEdit ? (useMockApi ? 'Chỉnh sửa nhân viên' : 'Chỉnh sửa vai trò nhân viên') : 'Thêm nhân viên mới'}
      badge={isEdit ? 'EDIT STAFF' : 'SCR-USR-01'}
      subtitle={isEdit ? `Cập nhật vai trò & quyền hạn cho ${userToEdit?.fullName}` : 'Tạo tài khoản phân quyền theo chuẩn RBAC'}
      maxWidth="500px"
      footer={
        <>
          <Button type="button" variant="outline" onClick={onClose} disabled={loading}>
            Hủy
          </Button>
          <Button type="submit" form="user-form-modal" variant="primary" isLoading={loading} disabled={loading || (isEdit && !hasChanges)}>
            {loading ? 'Đang lưu...' : isEdit ? 'Lưu thay đổi' : 'Thêm nhân viên'}
          </Button>
        </>
      }
    >
      {error && (
        <div
          style={{
            padding: '10px 14px',
            backgroundColor: '#fef2f2',
            color: '#ba1a1a',
            borderRadius: '8px',
            fontSize: '12px',
            marginBottom: '14px',
            border: '1px solid #fecaca',
          }}
        >
          {error}
        </div>
      )}

      <form id="user-form-modal" onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}>
        <ModalSection title="Thông tin nhân viên & Phân quyền" icon={<UserCog size={14} color="#5c4638" />}>
          <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
            {useMockApi ? (
              <>
                <LuxuryInput
                  label="Họ và tên"
                  requiredMark
                  required
                  placeholder="Ví dụ: Nguyễn Hoàng, Trần Minh..."
                  value={fullName}
                  onChange={(e) => setFullName(e.target.value)}
                />

                <LuxuryInput
                  label="Email công vụ"
                  requiredMark
                  type="email"
                  required
                  placeholder="Ví dụ: admin@hotel.vn, rec@hotel.vn..."
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                />

                <LuxuryInput
                  label="Số điện thoại"
                  requiredMark
                  required
                  placeholder="0901234567"
                  value={phone}
                  onChange={(e) => setPhone(e.target.value)}
                />
              </>
            ) : (
              <LuxuryInput
                label="Tên đăng nhập"
                autoComplete="off"
                required
                disabled={isEdit}
                minLength={4}
                maxLength={30}
                value={username}
                onChange={(e) => setUsername(e.target.value)}
              />
            )}

            <LuxurySelect
              label="Vai trò"
              value={role}
              onChange={(e) => setRole(e.target.value as Role)}
              options={[
                { value: 'ADMIN', label: 'Quản trị' },
                { value: 'MANAGER', label: 'Quản lý' },
                { value: 'RECEPTIONIST', label: 'Lễ tân' },
                { value: 'HOUSEKEEPER', label: 'Nhân viên buồng phòng' },
              ]}
            />

            {!isEdit && (
              <LuxuryInput
                label="Mật khẩu khởi tạo"
                type="password"
                autoComplete="new-password"
                required
                value={password}
                onChange={(e) => setPassword(e.target.value)}
              />
            )}
          </div>
        </ModalSection>
      </form>
    </Modal>
  );
};
