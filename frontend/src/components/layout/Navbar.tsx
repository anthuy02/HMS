import React, { useState, useRef, useEffect } from 'react';
import { useNavigate, useLocation } from 'react-router-dom';
import { Settings, LogOut, ChevronDown, Crown } from 'lucide-react';
import { useAuth } from '../../app/providers/AuthProvider';
import { useNotification } from '../../app/providers/NotificationProvider';
import { Role } from '../../types/rbac.types';
import { LuxurySelect } from '../common/FormControls';
import { useMockApi } from '../../api/config';

const ROLE_LABELS: Record<Role, string> = {
  ADMIN: 'Quản trị viên',
  MANAGER: 'Quản lý khách sạn',
  RECEPTIONIST: 'Lễ tân',
  HOUSEKEEPER: 'Buồng phòng',
};

function getInitials(fullName?: string, role?: Role): string {
  if (!fullName || !fullName.trim()) {
    return role ? role.slice(0, 2) : 'AD';
  }
  const parts = fullName.trim().split(/\s+/);
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

export const Navbar: React.FC<{ menuButton?: React.ReactNode }> = ({ menuButton }) => {
  const navigate = useNavigate();
  const { pathname } = useLocation();
  const { user, role, logout, switchRole } = useAuth();
  const { notify } = useNotification();
  const [dropdownOpen, setDropdownOpen] = useState(false);
  const dropdownRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const handleClickOutside = (event: MouseEvent) => {
      if (dropdownRef.current && !dropdownRef.current.contains(event.target as Node)) {
        setDropdownOpen(false);
      }
    };
    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, []);

  const currentRole: Role = role || user?.role || 'ADMIN';
  const isHousekeeper = currentRole === 'HOUSEKEEPER';
  const displayName = user?.fullName || (currentRole === 'ADMIN' ? 'Quản trị viên' : 'Nhân viên HMS');
  const initials = getInitials(user?.fullName, currentRole);

  return (
    <header
      className="no-print hms-navbar"
      style={{
        height: '64px',
        backgroundColor: '#f8f5ec',
        borderBottom: '1px solid #ebe5d8',
        padding: '0 28px',
        display: 'flex',
        alignItems: 'center',
        justifyContent: isHousekeeper ? 'space-between' : 'flex-end',
        gap: '12px',
        position: 'sticky',
        top: 0,
        zIndex: 50,
      }}
    >
      {menuButton}
      {isHousekeeper && pathname.startsWith('/housekeeping') && (
        <div style={{ display: 'flex', alignItems: 'center', gap: '10px', minWidth: 0 }}>
          <div style={{
            width: '36px', height: '36px', borderRadius: '9px', backgroundColor: '#482e24',
            color: '#f8f5ec', display: 'flex', alignItems: 'center', justifyContent: 'center', flexShrink: 0,
          }}>
            <Crown size={19} aria-hidden="true" />
          </div>
          <div style={{ minWidth: 0 }}>
            <div style={{ color: '#95785c', fontSize: '11px', fontWeight: 700, lineHeight: 1.2 }}>HMS Hotel</div>
            <div style={{
              color: '#482e24', fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
              fontWeight: 700, fontSize: '21px', lineHeight: 1.15,
              overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap',
            }}>
              Công việc dọn phòng
            </div>
          </div>
        </div>
      )}
      <div style={{ display: 'flex', alignItems: 'center', flexShrink: 0 }}>
        {/* Redesigned User Avatar & Profile Trigger */}
        <div style={{ position: 'relative' }} ref={dropdownRef}>
          <button
            type="button"
            onClick={() => {
              setDropdownOpen(!dropdownOpen);
            }}
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: '10px',
              background: dropdownOpen ? '#ffffff' : 'transparent',
              border: dropdownOpen ? '1px solid #dfd2be' : '1px solid transparent',
              padding: '5px 10px 5px 6px',
              borderRadius: '999px',
              cursor: 'pointer',
              transition: 'all 0.15s ease',
            }}
            onMouseEnter={(e) => {
              if (!dropdownOpen) e.currentTarget.style.backgroundColor = 'rgba(72, 46, 36, 0.06)';
            }}
            onMouseLeave={(e) => {
              if (!dropdownOpen) e.currentTarget.style.backgroundColor = 'transparent';
            }}
          >
            {/* Luxury Gradient Avatar Ring with Initials & Online Dot */}
            <div style={{ position: 'relative', flexShrink: 0 }}>
              <div
                style={{
                  width: '36px',
                  height: '36px',
                  borderRadius: '50%',
                  background: 'linear-gradient(135deg, #482e24 0%, #95785c 100%)',
                  border: '2px solid #e7d9c6',
                  boxShadow: '0 2px 8px rgba(72, 46, 36, 0.22)',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  color: '#fdfbf7',
                  fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
                  fontSize: '13px',
                  fontWeight: 700,
                  letterSpacing: '0.5px',
                }}
              >
                {initials}
              </div>
              <span
                title="Đang hoạt động"
                style={{
                  position: 'absolute',
                  bottom: 0,
                  right: 0,
                  width: '10px',
                  height: '10px',
                  borderRadius: '50%',
                  backgroundColor: '#22c55e',
                  border: '2px solid #f8f5ec',
                }}
              />
            </div>

            <div style={{ textAlign: 'left', lineHeight: 1.2 }}>
              <div
                style={{
                  fontFamily: '"Inter", "Nimbus Sans", -apple-system, BlinkMacSystemFont, sans-serif',
                  fontSize: '13.5px',
                  fontWeight: 700,
                  color: '#301910',
                }}
              >
                {isHousekeeper ? user?.username : currentRole === 'ADMIN' ? 'Admin' : displayName}
              </div>
              {!isHousekeeper && <div style={{ fontSize: '11px', color: '#8c7a6b', fontWeight: 500 }}>
                {ROLE_LABELS[currentRole]}
              </div>}
            </div>

            <ChevronDown
              size={14}
              color="#5c4638"
              style={{
                transform: dropdownOpen ? 'rotate(180deg)' : 'rotate(0deg)',
                transition: 'transform 0.2s ease',
              }}
            />
          </button>

          {/* Profile & Role Dropdown Panel */}
          {dropdownOpen && (
            <div
              className="hms-fade-in"
              style={{
                position: 'absolute',
                right: 0,
                top: '52px',
                width: '286px',
                backgroundColor: '#fdfbf7',
                border: '1px solid #e5ded3',
                borderRadius: '14px',
                boxShadow: '0 18px 40px rgba(48, 25, 16, 0.16)',
                padding: '16px',
                zIndex: 120,
              }}
            >
              {/* Profile Header Card */}
              <div
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  gap: '12px',
                  padding: '12px',
                  backgroundColor: '#f7f2e9',
                  borderRadius: '10px',
                  border: '1px solid #eadfd0',
                  marginBottom: '14px',
                }}
              >
                <div
                  style={{
                    width: '44px',
                    height: '44px',
                    borderRadius: '50%',
                    background: 'linear-gradient(135deg, #482e24 0%, #95785c 100%)',
                    border: '2px solid #dfd2be',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    color: '#fdfbf7',
                    fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
                    fontSize: '16px',
                    fontWeight: 700,
                    flexShrink: 0,
                  }}
                >
                  {initials}
                </div>
                <div style={{ minWidth: 0 }}>
                  <div
                    style={{
                      fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
                      fontSize: '15.5px',
                      fontWeight: 700,
                      color: '#362118',
                      whiteSpace: 'nowrap',
                      overflow: 'hidden',
                      textOverflow: 'ellipsis',
                    }}
                  >
                    {displayName}
                  </div>
                  <div style={{ fontSize: '11.5px', color: '#73675e', marginTop: '2px' }}>
                    @{user?.username || 'admin01'} &bull; <b style={{ color: '#95785c' }}>{currentRole}</b>
                  </div>
                </div>
              </div>

              {/* Quick Role Switcher */}
              {!isHousekeeper && useMockApi && <div style={{ marginBottom: '12px' }}>
                <LuxurySelect
                  label="Đổi vai trò thử nghiệm"
                  value={currentRole}
                  onChange={(e) => {
                    const nextRole = e.target.value as Role;
                    switchRole(nextRole);
                    setDropdownOpen(false);
                    notify({
                      title: 'Đã chuyển vai trò',
                      message: `Đang xem hệ thống dưới quyền ${ROLE_LABELS[nextRole]} (${nextRole}).`,
                      type: 'info',
                    });
                  }}
                  options={[
                    { value: 'ADMIN', label: 'Quản trị viên' },
                    { value: 'MANAGER', label: 'Quản lý' },
                    { value: 'RECEPTIONIST', label: 'Lễ tân' },
                    { value: 'HOUSEKEEPER', label: 'Buồng phòng' },
                  ]}
                />
              </div>}

              <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                {!isHousekeeper && <button
                  type="button"
                  onClick={() => {
                    setDropdownOpen(false);
                    navigate('/system-settings');
                  }}
                  style={{
                    width: '100%',
                    padding: '9px 12px',
                    fontSize: '12.5px',
                    fontWeight: 600,
                    color: '#482e24',
                    backgroundColor: '#ffffff',
                    border: '1px solid #e3d8c7',
                    borderRadius: '8px',
                    display: 'flex',
                    alignItems: 'center',
                    gap: '8px',
                    cursor: 'pointer',
                  }}
                >
                  <Settings size={14} color="#95785c" />
                  Tài khoản &amp; Cài đặt hệ thống
                </button>}

                <button
                  type="button"
                  onClick={() => {
                    setDropdownOpen(false);
                    void logout();
                  }}
                  style={{
                    width: '100%',
                    padding: '9px 12px',
                    fontSize: '12.5px',
                    fontWeight: 600,
                    color: '#ba1a1a',
                    backgroundColor: 'rgba(186, 26, 26, 0.07)',
                    border: '1px solid rgba(186, 26, 26, 0.2)',
                    borderRadius: '8px',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    gap: '6px',
                    cursor: 'pointer',
                  }}
                >
                  <LogOut size={14} />
                  Đăng xuất
                </button>
              </div>
            </div>
          )}
        </div>
      </div>
    </header>
  );
};
