import React, { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { KeyRound, UserCog, UserPlus } from 'lucide-react';
import { authService } from '../../../api/services/auth.service';
import { isConflict } from '../../../api/authError';
import { User } from '../../../types/rbac.types';
import { useAuth } from '../../../app/providers/AuthProvider';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { Button } from '../../../components/common/Button';
import { ConfirmModal } from '../../../components/common/ConfirmModal';
import { LuxurySelect, Pagination, SearchInput } from '../../../components/common/FormControls';
import { renderQueryState } from '../../../components/common/queryState';
import { ROLE_LABELS } from '../../../utils/rbac';
import { UserFormModal } from '../components/UserFormModal';
import { ChangeRoleModal, ResetPasswordModal } from '../components/UserActionModals';
import './UserManagementPage.css';

const PAGE_SIZE = 10;

type ModalState =
  | { type: 'create' }
  | { type: 'role'; user: User }
  | { type: 'password'; user: User }
  | { type: 'toggle'; user: User }
  | null;

export const UserManagementPage: React.FC = () => {
  const queryClient = useQueryClient();
  const { user: me } = useAuth();
  const { notify } = useNotification();
  const [modal, setModal] = useState<ModalState>(null);
  const [searchTerm, setSearchTerm] = useState('');
  const [roleFilter, setRoleFilter] = useState('ALL');
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [currentPage, setCurrentPage] = useState(1);

  const usersQuery = useQuery({ queryKey: ['users'], queryFn: authService.getUsers });
  const users = useMemo(() => usersQuery.data ?? [], [usersQuery.data]);
  const activeAdminCount = users.filter((u) => u.role === 'ADMIN' && u.isActive).length;

  const reload = () => queryClient.invalidateQueries({ queryKey: ['users'] });

  const handleConflict = (message: string) => {
    notify({ title: 'Dữ liệu đã thay đổi', message: `${message} Danh sách đã được tải lại.`, type: 'error' });
    setModal(null);
    void reload();
  };

  const toggleMutation = useMutation({
    mutationFn: (target: User) => authService.toggleUserActive(target.id, me?.id ?? ''),
    onSuccess: (_data, target) => {
      notify({
        title: target.isActive ? 'Đã vô hiệu hóa tài khoản' : 'Đã kích hoạt lại tài khoản',
        message: `Tài khoản ${target.username} đã được cập nhật trạng thái.`,
        type: target.isActive ? 'warning' : 'success',
        addToCenter: true,
      });
      setModal(null);
      void reload();
    },
    onError: (err) => {
      if (isConflict(err)) handleConflict(err.message);
      else {
        notify({ title: 'Lỗi cập nhật trạng thái', message: err.message || 'Không thể cập nhật tài khoản.', type: 'error' });
        setModal(null);
      }
    },
  });

  const filteredUsers = useMemo(() => {
    const q = searchTerm.toLowerCase().trim();
    return users.filter((u) => {
      if (roleFilter !== 'ALL' && u.role !== roleFilter) return false;
      if (statusFilter === 'ACTIVE' && !u.isActive) return false;
      if (statusFilter === 'INACTIVE' && u.isActive) return false;
      if (!q) return true;
      return [u.username, u.fullName, u.email, u.phone].some((value) => value?.toLowerCase().includes(q));
    });
  }, [users, searchTerm, roleFilter, statusFilter]);

  const totalPages = Math.ceil(filteredUsers.length / PAGE_SIZE) || 1;
  const page = Math.min(currentPage, totalPages);
  const pagedUsers = filteredUsers.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE);

  /** BR-94: khóa đổi vai trò/vô hiệu hóa với chính mình và với ADMIN hoạt động cuối cùng. */
  const protectionReason = (u: User): string | null => {
    if (u.role !== 'ADMIN') return null;
    if (u.id === me?.id) return 'Không thể đổi vai trò hoặc vô hiệu hóa chính tài khoản ADMIN đang đăng nhập (BR-94).';
    if (u.isActive && activeAdminCount <= 1) return 'Đây là ADMIN đang hoạt động cuối cùng; hệ thống phải luôn còn ít nhất 1 ADMIN (BR-94).';
    return null;
  };

  const resetFilters = (apply: () => void) => {
    apply();
    setCurrentPage(1);
  };

  const state = renderQueryState(usersQuery);

  return (
    <div style={{ maxWidth: '1400px', margin: '0 auto' }}>
      <div className="hms-users-header">
        <div style={{ minWidth: 0 }}>
          <h1 style={{ fontFamily: '"Tinos", "Times New Roman", Georgia, serif', fontSize: '32px', fontWeight: 700, color: '#482e24', lineHeight: 1.15, margin: '0 0 6px', letterSpacing: '-0.3px' }}>
            Quản lý nhân viên
          </h1>
          <p style={{ fontSize: '13.5px', color: '#73675e', margin: 0 }}>
            Tạo tài khoản, phân quyền và kiểm soát trạng thái đăng nhập của nhân viên. Tài khoản không bị xóa, chỉ vô hiệu hóa.
          </p>
        </div>
        <Button variant="primary" icon={<UserPlus size={16} />} onClick={() => setModal({ type: 'create' })}>
          Thêm nhân viên
        </Button>
      </div>

      <div className="hms-users-toolbar">
        <SearchInput
          value={searchTerm}
          onChange={(val) => resetFilters(() => setSearchTerm(val))}
          placeholder="Tìm theo tên đăng nhập, email, SĐT..."
        />
        <LuxurySelect
          id="user-filter-role"
          label="Vai trò"
          value={roleFilter}
          onChange={(e) => resetFilters(() => setRoleFilter(e.target.value))}
          options={[{ value: 'ALL', label: 'Tất cả vai trò' }, ...Object.entries(ROLE_LABELS).map(([value, label]) => ({ value, label }))]}
          containerStyle={{ minWidth: '170px' }}
        />
        <LuxurySelect
          id="user-filter-status"
          label="Trạng thái"
          value={statusFilter}
          onChange={(e) => resetFilters(() => setStatusFilter(e.target.value))}
          options={[
            { value: 'ALL', label: 'Tất cả trạng thái' },
            { value: 'ACTIVE', label: 'Hoạt động' },
            { value: 'INACTIVE', label: 'Vô hiệu hóa' },
          ]}
          containerStyle={{ minWidth: '170px' }}
        />
      </div>

      <div className="hms-users-card">
        {state ? (
          <div style={{ padding: '24px', textAlign: 'center' }}>{state}</div>
        ) : pagedUsers.length === 0 ? (
          <p role="status" style={{ padding: '40px', textAlign: 'center', color: '#8c7e74', margin: 0 }}>
            {users.length ? 'Không tìm thấy tài khoản phù hợp với bộ lọc.' : 'Chưa có tài khoản nhân viên.'}
          </p>
        ) : (
          <table className="hms-users-table">
            <thead>
              <tr>
                <th scope="col">Tên đăng nhập</th>
                <th scope="col">Vai trò</th>
                <th scope="col">Email / SĐT</th>
                <th scope="col">Trạng thái</th>
                <th scope="col">Thao tác</th>
              </tr>
            </thead>
            <tbody>
              {pagedUsers.map((u) => {
                const reason = protectionReason(u);
                const noteId = `user-lock-${u.id}`;
                return (
                  <tr key={u.id}>
                    <td data-label="Tài khoản">
                      <div>
                        <strong>{u.username}</strong>
                        {u.fullName && u.fullName !== u.username && <div style={{ fontSize: '12px', color: '#73675e' }}>{u.fullName}</div>}
                      </div>
                    </td>
                    <td data-label="Vai trò"><span style={{ color: '#1d4ed8', fontWeight: 600 }}>{ROLE_LABELS[u.role]}</span></td>
                    <td data-label="Liên hệ">
                      <div style={{ color: '#64748b' }}>
                        {u.email || u.phone ? <>{u.email && <div>{u.email}</div>}{u.phone && <div>{u.phone}</div>}</> : '—'}
                      </div>
                    </td>
                    <td data-label="Trạng thái">
                      <span className="hms-users-badge" style={u.isActive ? { background: '#dcfce7', color: '#15803d' } : { background: '#fee2e2', color: '#ba1a1a' }}>
                        {u.isActive ? 'Hoạt động' : 'Vô hiệu hóa'}
                      </span>
                    </td>
                    <td data-label="Thao tác">
                      <div className="hms-users-actions">
                        <Button size="sm" variant="outline" icon={<UserCog size={14} />} disabled={Boolean(reason)} title={reason ?? undefined}
                          aria-describedby={reason ? noteId : undefined} aria-label={`Đổi vai trò ${u.username}`}
                          onClick={() => setModal({ type: 'role', user: u })}>
                          Đổi vai trò
                        </Button>
                        <Button size="sm" variant="outline" icon={<KeyRound size={14} />} aria-label={`Đặt lại mật khẩu ${u.username}`}
                          onClick={() => setModal({ type: 'password', user: u })}>
                          Đặt lại MK
                        </Button>
                        <Button size="sm" variant={u.isActive ? 'danger' : 'secondary'} disabled={Boolean(reason) && u.isActive} title={u.isActive ? reason ?? undefined : undefined}
                          aria-describedby={reason && u.isActive ? noteId : undefined}
                          aria-label={`${u.isActive ? 'Vô hiệu hóa' : 'Kích hoạt lại'} ${u.username}`}
                          onClick={() => setModal({ type: 'toggle', user: u })}>
                          {u.isActive ? 'Vô hiệu hóa' : 'Kích hoạt lại'}
                        </Button>
                        {reason && <p id={noteId} className="hms-users-lock-note">{reason}</p>}
                      </div>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        )}

        {!state && (
          <Pagination currentPage={page} totalItems={filteredUsers.length} pageSize={PAGE_SIZE} itemLabel="tài khoản" onPageChange={setCurrentPage} />
        )}
      </div>

      {modal?.type === 'create' && (
        <UserFormModal
          existingUsers={users}
          onClose={() => setModal(null)}
          onSuccess={() => {
            setModal(null);
            void reload();
          }}
        />
      )}
      {modal?.type === 'role' && (
        <ChangeRoleModal
          target={modal.user}
          currentAdminId={me?.id ?? ''}
          onClose={() => setModal(null)}
          onSuccess={() => {
            setModal(null);
            void reload();
          }}
          onConflict={handleConflict}
        />
      )}
      {modal?.type === 'password' && (
        <ResetPasswordModal target={modal.user} onClose={() => setModal(null)} onSuccess={() => setModal(null)} />
      )}
      <ConfirmModal
        isOpen={modal?.type === 'toggle'}
        title={modal?.type === 'toggle' && modal.user.isActive ? 'Vô hiệu hóa tài khoản' : 'Kích hoạt lại tài khoản'}
        message={
          modal?.type === 'toggle'
            ? modal.user.isActive
              ? `Vô hiệu hóa ${modal.user.username}? Người này sẽ không thể đăng nhập cho đến khi được kích hoạt lại.`
              : `Kích hoạt lại tài khoản ${modal.user.username}?`
            : ''
        }
        confirmText={modal?.type === 'toggle' && modal.user.isActive ? 'Vô hiệu hóa' : 'Kích hoạt lại'}
        isDangerous={modal?.type === 'toggle' && modal.user.isActive}
        isLoading={toggleMutation.isPending}
        onConfirm={() => modal?.type === 'toggle' && toggleMutation.mutate(modal.user)}
        onCancel={() => setModal(null)}
      />
    </div>
  );
};
