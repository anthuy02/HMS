import React, { useState, useMemo } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { UserPlus, Lock, Unlock } from 'lucide-react';
import { authService } from '../../../api/services/auth.service';
import { User, Role } from '../../../types/rbac.types';
import { UserFormModal } from '../components/UserFormModal';
import { useAuth } from '../../../app/providers/AuthProvider';
import { Button } from '../../../components/common/Button';
import { ConfirmModal } from '../../../components/common/ConfirmModal';
import { SearchInput, Pagination } from '../../../components/common/FormControls';
import { useNotification } from '../../../app/providers/NotificationProvider';

// Fallback seed accounts matching Figma node 25-2 if empty
const FIGMA_DEFAULT_USERS: User[] = [
  {
    id: 'u-admin',
    username: 'admin01',
    fullName: 'Nguyễn Hoàng',
    email: 'admin@hotel.vn',
    role: 'ADMIN',
    phone: '0901111222',
    isActive: true,
    createdAt: '2026-01-01T08:00:00Z',
  },
  {
    id: 'u-mgr',
    username: 'quanly01',
    fullName: 'Trần Minh',
    email: 'mgr@hotel.vn',
    role: 'MANAGER',
    phone: '0903333444',
    isActive: true,
    createdAt: '2026-01-02T08:00:00Z',
  },
  {
    id: 'u-rec',
    username: 'letan01',
    fullName: 'Lê Thị Hương',
    email: 'rec@hotel.vn',
    role: 'RECEPTIONIST',
    phone: '0905555666',
    isActive: true,
    createdAt: '2026-01-03T08:00:00Z',
  },
  {
    id: 'u-hk1',
    username: 'donphong01',
    fullName: 'Phạm Văn Nam',
    email: 'hk@hotel.vn',
    role: 'HOUSEKEEPER',
    phone: '0907777888',
    isActive: true,
    createdAt: '2026-01-04T08:00:00Z',
  },
  {
    id: 'u-hk2',
    username: 'donphong02',
    fullName: 'Vũ Thị Mai',
    email: 'acc@hotel.vn',
    role: 'HOUSEKEEPER',
    phone: '0909999000',
    isActive: true,
    createdAt: '2026-01-05T08:00:00Z',
  },
];

export const UserManagementPage: React.FC = () => {
  const queryClient = useQueryClient();
  const { user: currentLoggedUser } = useAuth();
  const { notify } = useNotification();
  const [toggleTarget, setToggleTarget] = useState<User | null>(null);

  // Search & Pagination
  const [searchTerm, setSearchTerm] = useState('');
  const [currentPage, setCurrentPage] = useState(1);

  // Modals
  const [isModalOpen, setIsModalOpen] = useState(false);
  const [editingUser, setEditingUser] = useState<User | null>(null);

  const { data: dbUsers = [], isLoading } = useQuery({
    queryKey: ['users'],
    queryFn: authService.getUsers,
  });

  const allUsers = dbUsers.length > 0 ? dbUsers : FIGMA_DEFAULT_USERS;

  // Search filter
  const filteredUsers = useMemo(() => {
    return allUsers.filter((u) => {
      const q = searchTerm.toLowerCase().trim();
      if (!q) return true;
      const roleStr =
        u.role === 'ADMIN'
          ? 'quản trị admin'
          : u.role === 'MANAGER'
          ? 'quản lý manager'
          : u.role === 'RECEPTIONIST'
          ? 'lễ tân receptionist'
          : 'nhân viên buồng phòng housekeeper';
      return (
        u.fullName.toLowerCase().includes(q) ||
        u.email.toLowerCase().includes(q) ||
        (u.phone && u.phone.includes(q)) ||
        roleStr.includes(q)
      );
    });
  }, [allUsers, searchTerm]);

  // Pagination (5 items per page matching Figma)
  const pageSize = 5;
  const totalPages = Math.ceil(filteredUsers.length / pageSize) || 1;
  const pagedUsers = useMemo(() => {
    const start = (currentPage - 1) * pageSize;
    return filteredUsers.slice(start, start + pageSize);
  }, [filteredUsers, currentPage]);

  const handleOpenCreateModal = () => {
    setEditingUser(null);
    setIsModalOpen(true);
  };

  const handleOpenEditModal = (u: User) => {
    setEditingUser(u);
    setIsModalOpen(true);
  };

  const handleToggleActive = (targetUser: User) => {
    setToggleTarget(targetUser);
  };

  const handleConfirmToggleActive = async () => {
    if (!toggleTarget) return;
    try {
      await authService.toggleUserActive(toggleTarget.id, currentLoggedUser?.id || '');
      queryClient.invalidateQueries({ queryKey: ['users'] });
      notify({
        title: toggleTarget.isActive ? 'Đã khóa tài khoản' : 'Đã kích hoạt tài khoản',
        message: `Tài khoản ${toggleTarget.fullName} đã được cập nhật trạng thái.`,
        type: toggleTarget.isActive ? 'warning' : 'success',
        addToCenter: true,
      });
      setToggleTarget(null);
    } catch (err: any) {
      notify({ title: 'Lỗi cập nhật trạng thái', message: err.message || 'Không thể cập nhật tài khoản.', type: 'error' });
      setToggleTarget(null);
    }
  };

  const formatRoleLabel = (role: Role) => {
    switch (role) {
      case 'ADMIN':
        return 'Quản trị';
      case 'MANAGER':
        return 'Quản lý';
      case 'RECEPTIONIST':
        return 'Lễ tân';
      case 'HOUSEKEEPER':
        return 'Nhân viên';
      default:
        return role;
    }
  };

  return (
    <div style={{ maxWidth: '1400px', margin: '0 auto' }}>
      {/* Title & Add Button */}
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: '24px' }}>
        <div>
          <h1
            style={{
              fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
              fontSize: '32px',
              fontWeight: 700,
              color: '#482e24',
              lineHeight: 1.15,
              margin: '0 0 6px 0',
              letterSpacing: '-0.3px',
            }}
          >
            Quản lý nhân viên
          </h1>
          <p
            style={{
              fontFamily: '"Inter", "Nimbus Sans", -apple-system, BlinkMacSystemFont, sans-serif',
              fontSize: '13.5px',
              color: '#73675e',
              margin: 0,
            }}
          >
            Quản lý danh sách nhân viên, phân quyền và kiểm soát tài khoản hệ thống.
          </p>
        </div>

        <Button variant="primary" icon={<UserPlus size={16} />} onClick={handleOpenCreateModal}>
          Thêm nhân viên
        </Button>
      </div>

      {/* Synchronized Search Bar */}
      <div className="hms-fade-up" style={{ marginBottom: '20px' }}>
        <SearchInput
          value={searchTerm}
          onChange={(val) => {
            setSearchTerm(val);
            setCurrentPage(1);
          }}
          placeholder="Tìm kiếm tên, email, vai trò..."
        />
      </div>

      {/* Main Table Card */}
      <div
        className="hms-fade-up"
        style={{
          animationDelay: '80ms',
          backgroundColor: '#ffffff',
          borderRadius: '16px',
          boxShadow: '0 4px 20px rgba(72, 46, 36, 0.04)',
          border: '1px solid #ebd9c8',
          overflow: 'hidden',
        }}
      >
        <table style={{ width: '100%', borderCollapse: 'collapse', textAlign: 'left' }}>
          <thead>
            <tr style={{ backgroundColor: '#ede6da' }}>
              <th
                style={{
                  padding: '14px 24px',
                  fontSize: '12px',
                  fontWeight: 700,
                  color: '#6d5b52',
                  letterSpacing: '0.5px',
                  width: '24%',
                }}
              >
                HỌ TÊN
              </th>
              <th
                style={{
                  padding: '14px 20px',
                  fontSize: '12px',
                  fontWeight: 700,
                  color: '#6d5b52',
                  letterSpacing: '0.5px',
                  width: '26%',
                }}
              >
                EMAIL
              </th>
              <th
                style={{
                  padding: '14px 20px',
                  fontSize: '12px',
                  fontWeight: 700,
                  color: '#6d5b52',
                  letterSpacing: '0.5px',
                  width: '18%',
                }}
              >
                VAI TRÒ
              </th>
              <th
                style={{
                  padding: '14px 20px',
                  fontSize: '12px',
                  fontWeight: 700,
                  color: '#6d5b52',
                  letterSpacing: '0.5px',
                  width: '20%',
                }}
              >
                TRẠNG THÁI
              </th>
              <th
                style={{
                  padding: '14px 24px',
                  fontSize: '12px',
                  fontWeight: 700,
                  color: '#6d5b52',
                  letterSpacing: '0.5px',
                  textAlign: 'right',
                  width: '12%',
                }}
              >
                THAO TÁC
              </th>
            </tr>
          </thead>
          <tbody>
            {isLoading ? (
              <tr>
                <td colSpan={5} style={{ padding: '40px', textAlign: 'center', color: '#8c7e74' }}>
                  Đang tải danh sách nhân viên...
                </td>
              </tr>
            ) : pagedUsers.length === 0 ? (
              <tr>
                <td colSpan={5} style={{ padding: '40px', textAlign: 'center', color: '#8c7e74' }}>
                  Không tìm thấy nhân viên phù hợp với từ khóa.
                </td>
              </tr>
            ) : (
              pagedUsers.map((emp) => {
                return (
                  <tr
                    key={emp.id}
                    style={{
                      borderBottom: '1px solid #f2ece3',
                      transition: 'background-color 0.15s ease',
                    }}
                    onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = '#fdfbf7')}
                    onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = '#ffffff')}
                  >
                    {/* Full Name */}
                    <td style={{ padding: '16px 24px', fontSize: '14.5px', fontWeight: 600, color: '#362118' }}>
                      {emp.fullName}
                    </td>

                    {/* Email */}
                    <td style={{ padding: '16px 20px', fontSize: '13.5px', color: '#64748b' }}>
                      {emp.email}
                    </td>

                    {/* Role */}
                    <td style={{ padding: '16px 20px', fontSize: '13.5px', color: '#1d4ed8', fontWeight: 600 }}>
                      {formatRoleLabel(emp.role)}
                    </td>

                    {/* Status */}
                    <td style={{ padding: '16px 20px' }}>
                      {emp.isActive ? (
                        <span
                          style={{
                            display: 'inline-flex',
                            alignItems: 'center',
                            padding: '4px 14px',
                            backgroundColor: '#dcfce7',
                            color: '#15803d',
                            borderRadius: '6px',
                            fontSize: '12px',
                            fontWeight: 600,
                          }}
                        >
                          Đang hoạt động
                        </span>
                      ) : (
                        <span
                          style={{
                            display: 'inline-flex',
                            alignItems: 'center',
                            padding: '4px 14px',
                            backgroundColor: '#fee2e2',
                            color: '#ba1a1a',
                            borderRadius: '6px',
                            fontSize: '12px',
                            fontWeight: 600,
                          }}
                        >
                          Tạm khóa
                        </span>
                      )}
                    </td>

                    {/* Actions */}
                    <td style={{ padding: '16px 24px', textAlign: 'right' }}>
                      <div style={{ display: 'inline-flex', alignItems: 'center', gap: '8px', position: 'relative' }}>
                        {/* Edit Button */}
                        <button
                          onClick={() => handleOpenEditModal(emp)}
                          title="Chỉnh sửa thông tin nhân viên"
                          style={{
                            background: 'none',
                            border: 'none',
                            color: '#6d5b52',
                            cursor: 'pointer',
                            padding: '6px',
                            borderRadius: '4px',
                            display: 'inline-flex',
                            alignItems: 'center',
                            justifyContent: 'center',
                          }}
                          onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = '#ede5d8')}
                          onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = 'transparent')}
                        >
                          <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                            <path d="M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7"></path>
                            <path d="M18.5 2.5a2.121 2.121 0 0 1 3 3L12 15l-4 1 1-4 9.5-9.5z"></path>
                          </svg>
                        </button>

                        {/* Lock / Unlock Account Button */}
                        <button
                          onClick={() => handleToggleActive(emp)}
                          title={emp.isActive ? 'Khóa tài khoản' : 'Mở khóa tài khoản'}
                          style={{
                            background: 'none',
                            border: 'none',
                            color: emp.isActive ? '#ba1a1a' : '#15803d',
                            cursor: 'pointer',
                            padding: '6px',
                            borderRadius: '4px',
                            display: 'inline-flex',
                            alignItems: 'center',
                            justifyContent: 'center',
                          }}
                          onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = emp.isActive ? '#fef2f2' : '#f0fdf4')}
                          onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = 'transparent')}
                        >
                          {emp.isActive ? <Lock size={15} /> : <Unlock size={15} />}
                        </button>
                      </div>
                    </td>
                  </tr>
                );
              })
            )}
          </tbody>
        </table>

        {/* Synchronized Pagination Footer */}
        <Pagination
          currentPage={Math.min(currentPage, totalPages)}
          totalItems={filteredUsers.length}
          pageSize={pageSize}
          itemLabel="nhân viên"
          onPageChange={setCurrentPage}
        />
      </div>

      {/* User Create / Edit Modal */}
      <UserFormModal
        isOpen={isModalOpen}
        userToEdit={editingUser}
        onClose={() => {
          setIsModalOpen(false);
          setEditingUser(null);
        }}
        onSuccess={() => {
          setIsModalOpen(false);
          setEditingUser(null);
          queryClient.invalidateQueries({ queryKey: ['users'] });
        }}
      />

      {/* Confirm Toggle User Active Modal */}
      <ConfirmModal
        isOpen={Boolean(toggleTarget)}
        title={toggleTarget?.isActive ? `Khóa tài khoản ${toggleTarget?.fullName}` : `Kích hoạt lại ${toggleTarget?.fullName}`}
        message={`Bạn có chắc chắn muốn ${toggleTarget?.isActive ? 'khóa' : 'kích hoạt lại'} tài khoản ${toggleTarget?.fullName || ''}?`}
        confirmText={toggleTarget?.isActive ? 'Xác nhận khóa' : 'Kích hoạt lại'}
        isDangerous={Boolean(toggleTarget?.isActive)}
        onConfirm={handleConfirmToggleActive}
        onCancel={() => setToggleTarget(null)}
      />
    </div>
  );
};
