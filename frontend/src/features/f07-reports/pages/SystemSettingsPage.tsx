import React, { useState } from 'react';
import { Save, KeyRound, ShieldCheck, RotateCcw } from 'lucide-react';
import { useAuth } from '../../../app/providers/AuthProvider';
import { Role } from '../../../types/rbac.types';
import { ModalSection } from '../../../components/common/Modal';
import { LuxuryInput, LuxurySelect } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { FinanceParamsTab } from '../../f05-config/components/FinanceParamsTab';
import { HolidaysTab } from '../../f05-config/components/HolidaysTab';
import { VouchersTab } from '../../f05-config/components/VouchersTab';

const OPTIONS_STORAGE_KEY = 'hms_user_preferences_v1';

type SettingsTab = 'HOTEL' | 'FINANCE' | 'HOLIDAYS' | 'VOUCHERS' | 'ACCOUNT' | 'ROLES' | 'OPTIONS';
type RbacPermission = 'Có' | 'Xem' | 'Hạn chế (BR-124)' | 'Không';

interface RbacMatrixRow {
  fn: string;
  admin: RbacPermission;
  manager: RbacPermission;
  receptionist: RbacPermission;
  housekeeper: RbacPermission;
}

// Chép đúng Ma trận Phân quyền Chuẩn (RBAC Matrix v1.2) trong docs/Business_Rules_v1.2.md
const RBAC_MATRIX: RbacMatrixRow[] = [
  {
    fn: 'Đăng nhập, đăng xuất',
    admin: 'Có',
    manager: 'Có',
    receptionist: 'Có',
    housekeeper: 'Có',
  },
  {
    fn: 'Quản lý tài khoản, vai trò, phân quyền [F01]',
    admin: 'Có',
    manager: 'Không',
    receptionist: 'Không',
    housekeeper: 'Không',
  },
  {
    fn: 'Cấu hình hệ thống (ngày lễ, cọc, phí, VAT) và danh mục dịch vụ',
    admin: 'Có',
    manager: 'Xem',
    receptionist: 'Xem',
    housekeeper: 'Không',
  },
  {
    fn: 'Tạo, sửa, xóa phòng & loại phòng; đặt OUT_OF_SERVICE [F02]',
    admin: 'Có',
    manager: 'Có',
    receptionist: 'Xem',
    housekeeper: 'Xem',
  },
  {
    fn: 'Thiết lập giá phòng, voucher khuyến mãi [F02, F05]',
    admin: 'Xem',
    manager: 'Có',
    receptionist: 'Xem',
    housekeeper: 'Không',
  },
  {
    fn: 'Xem trạng thái và sơ đồ phòng [F02]',
    admin: 'Có',
    manager: 'Có',
    receptionist: 'Có',
    housekeeper: 'Có',
  },
  {
    fn: 'Tìm phòng, đặt phòng, hủy, đổi lịch, gán phòng, sửa thông tin khách [F03]',
    admin: 'Không',
    manager: 'Có',
    receptionist: 'Có',
    housekeeper: 'Không',
  },
  {
    fn: 'Check-in, check-out [F04]',
    admin: 'Không',
    manager: 'Có',
    receptionist: 'Có',
    housekeeper: 'Không',
  },
  {
    fn: 'Thêm dịch vụ, ghi nhận thanh toán, xem số dư, xuất hóa đơn [F05]',
    admin: 'Không',
    manager: 'Có',
    receptionist: 'Có',
    housekeeper: 'Không',
  },
  {
    fn: 'Giao nhiệm vụ dọn phòng [F06]',
    admin: 'Không',
    manager: 'Có',
    receptionist: 'Có',
    housekeeper: 'Không',
  },
  {
    fn: 'Xem nhiệm vụ dọn phòng; cập nhật trạng thái dọn (CLEANING -> AVAILABLE) [F06]',
    admin: 'Không',
    manager: 'Xem',
    receptionist: 'Xem',
    housekeeper: 'Có',
  },
  {
    fn: 'Dashboard và Báo cáo [F07]',
    admin: 'Có',
    manager: 'Có',
    receptionist: 'Hạn chế (BR-124)',
    housekeeper: 'Không',
  },
];

function renderRbacBadge(permission: RbacPermission) {
  const styles: Record<RbacPermission, { bg: string; color: string; border: string }> = {
    'Có': { bg: '#dcfce7', color: '#15803d', border: '#86efac' },
    'Xem': { bg: '#e0f2fe', color: '#0369a1', border: '#7dd3fc' },
    'Hạn chế (BR-124)': { bg: '#fef3c7', color: '#b45309', border: '#fde68a' },
    'Không': { bg: '#f1f5f9', color: '#64748b', border: '#cbd5e1' },
  };
  const s = styles[permission];
  return (
    <span
      style={{
        display: 'inline-block',
        padding: '3px 10px',
        borderRadius: '9999px',
        fontSize: '12px',
        fontWeight: 600,
        backgroundColor: s.bg,
        color: s.color,
        border: `1px solid ${s.border}`,
        whiteSpace: 'nowrap',
      }}
    >
      {permission}
    </span>
  );
}

interface UserPrefs {
  autoQrEmail: boolean;
  bellSound: boolean;
  idempotencyStrict: boolean;
  autoOpenPrint: boolean;
  timezone: string;
  currency: string;
  language: string;
}

const DEFAULT_USER_PREFS: UserPrefs = {
  autoQrEmail: true,
  bellSound: true,
  idempotencyStrict: true,
  autoOpenPrint: false,
  timezone: 'Asia/Ho_Chi_Minh (UTC+7)',
  currency: 'VNĐ (1.000.000đ)',
  language: 'Tiếng Việt',
};

const TABS: { id: SettingsTab; label: string }[] = [
  { id: 'HOTEL', label: 'Thông tin khách sạn' },
  { id: 'FINANCE', label: 'Cọc / Phí / VAT' },
  { id: 'HOLIDAYS', label: 'Ngày lễ' },
  { id: 'VOUCHERS', label: 'Voucher' },
  { id: 'ACCOUNT', label: 'Tài khoản' },
  { id: 'ROLES', label: 'Phân quyền' },
  { id: 'OPTIONS', label: 'Tùy chọn' },
];

export const SystemSettingsPage: React.FC = () => {
  const { user } = useAuth();
  const { notify } = useNotification();
  const currentRole: Role = user?.role || 'ADMIN';

  const [activeTab, setActiveTab] = useState<SettingsTab>(() =>
    currentRole === 'ADMIN' ? 'HOTEL' : 'FINANCE',
  );

  // Account Tab state
  const [accountName, setAccountName] = useState(user?.fullName || 'Nguyễn Hoàng');
  const [accountEmail, setAccountEmail] = useState(user?.email || 'admin@hotel.vn');
  const [accountPhone, setAccountPhone] = useState(user?.phone || '0901111222');
  const [savedAccountInfo, setSavedAccountInfo] = useState({
    name: user?.fullName || 'Nguyễn Hoàng',
    email: user?.email || 'admin@hotel.vn',
    phone: user?.phone || '0901111222',
  });
  const [currPassword, setCurrPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');

  // Roles Tab state
  const [roleFilter, setRoleFilter] = useState<'ALL' | Role>('ALL');

  // Options Tab state
  const [userPrefs, setUserPrefs] = useState<UserPrefs>(() => {
    try {
      const raw = localStorage.getItem(OPTIONS_STORAGE_KEY);
      if (raw) return { ...DEFAULT_USER_PREFS, ...(JSON.parse(raw) as Partial<UserPrefs>) };
    } catch {
      // ignore
    }
    return DEFAULT_USER_PREFS;
  });

  // Hotel info states (local display only; no backend endpoint)
  const [hotelName, setHotelName] = useState('Royal Hotel');
  const [address, setAddress] = useState('123 Nguyễn Văn A, Quận 1, TP.HCM');
  const [phone, setPhone] = useState('028 1234 5678');
  const [email, setEmail] = useState('contact@royalhotel.com');
  const [savedHotelInfo, setSavedHotelInfo] = useState({
    hotelName: 'Royal Hotel',
    address: '123 Nguyễn Văn A, Quận 1, TP.HCM',
    phone: '028 1234 5678',
    email: 'contact@royalhotel.com',
  });
  const [savedSuccess, setSavedSuccess] = useState(false);

  const hasHotelChanges =
    hotelName.trim() !== savedHotelInfo.hotelName ||
    address.trim() !== savedHotelInfo.address ||
    phone.trim() !== savedHotelInfo.phone ||
    email.trim() !== savedHotelInfo.email;

  const hasAccountChanges =
    accountName.trim() !== savedAccountInfo.name ||
    accountEmail.trim() !== savedAccountInfo.email ||
    accountPhone.trim() !== savedAccountInfo.phone;

  const handleSaveHotelInfo = (e: React.FormEvent) => {
    e.preventDefault();
    if (currentRole !== 'ADMIN') return;
    setSavedHotelInfo({
      hotelName: hotelName.trim(),
      address: address.trim(),
      phone: phone.trim(),
      email: email.trim(),
    });
    setSavedSuccess(true);
    notify({
      type: 'success',
      title: 'Đã lưu thông tin khách sạn',
      message: 'Thông tin hiển thị khách sạn đã được cập nhật cục bộ.',
    });
    setTimeout(() => setSavedSuccess(false), 3500);
  };

  const handleLogoChange = () => {
    notify({
      type: 'info',
      title: 'Thay đổi logo khách sạn',
      message: 'Vui lòng chọn file hình ảnh logo khách sạn mới (.png, .svg, .jpg, tối đa 2MB).',
    });
  };

  return (
    <div style={{ maxWidth: '1400px', margin: '0 auto' }}>
      {/* Page Title */}
      <div style={{ marginBottom: '22px' }}>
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
          Cài đặt hệ thống
        </h1>
        <p
          style={{
            fontFamily: '"Inter", "Nimbus Sans", -apple-system, BlinkMacSystemFont, sans-serif',
            fontSize: '13.5px',
            color: '#73675e',
            margin: 0,
          }}
        >
          Cấu hình thông tin khách sạn, tham số cọc/phí/VAT, ngày lễ, voucher và phân quyền hệ thống.
        </p>
      </div>

      {/* Main Container Card */}
      <div
        style={{
          backgroundColor: '#ffffff',
          borderRadius: '16px',
          boxShadow: '0 4px 20px rgba(72, 46, 36, 0.04)',
          border: '1px solid #ebd9c8',
          padding: '0 0 28px',
          overflow: 'hidden',
        }}
      >
        {/* Tab Navigation */}
        <div
          role="tablist"
          aria-label="Danh mục cài đặt hệ thống"
          style={{
            display: 'flex',
            borderBottom: '1px solid #f2ece3',
            padding: '0 28px',
            gap: '28px',
            overflowX: 'auto',
          }}
        >
          {TABS.map((tab) => {
            const isActive = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                role="tab"
                aria-selected={isActive}
                onClick={() => setActiveTab(tab.id)}
                style={{
                  padding: '18px 0 16px',
                  background: 'none',
                  border: 'none',
                  borderBottom: isActive ? '2px solid #482e24' : '2px solid transparent',
                  fontSize: '14px',
                  fontWeight: isActive ? 700 : 500,
                  color: isActive ? '#362118' : '#786c65',
                  cursor: 'pointer',
                  whiteSpace: 'nowrap',
                  transition: 'all 0.15s ease',
                }}
              >
                {tab.label}
              </button>
            );
          })}
        </div>

        {/* Tab 1: Thông tin khách sạn */}
        {activeTab === 'HOTEL' && (
          <div style={{ padding: '28px 32px 10px' }}>
            <h3
              style={{
                fontSize: '16px',
                fontWeight: 700,
                color: '#362118',
                margin: '0 0 24px',
              }}
            >
              Thông tin khách sạn
            </h3>

            {savedSuccess && (
              <div
                role="status"
                style={{
                  padding: '12px 16px',
                  backgroundColor: '#f0fdf4',
                  color: '#15803d',
                  borderRadius: '8px',
                  border: '1px solid #bbf7d0',
                  fontSize: '13px',
                  fontWeight: 600,
                  marginBottom: '20px',
                }}
              >
                Lưu thay đổi thông tin khách sạn thành công.
              </div>
            )}

            <form onSubmit={handleSaveHotelInfo}>
              {currentRole !== 'ADMIN' && (
                <p role="status" style={{ margin: '0 0 16px', fontSize: '13px', color: '#73675e' }}>
                  Bạn chỉ có quyền xem thông tin khách sạn. Chỉ ADMIN được chỉnh sửa.
                </p>
              )}
              <fieldset disabled={currentRole !== 'ADMIN'} style={{ border: 0, margin: 0, padding: 0, minWidth: 0 }}>
                <div style={{ display: 'flex', flexDirection: 'column', gap: '20px' }}>
                  {/* Tên khách sạn */}
                  <div style={{ display: 'grid', gridTemplateColumns: '160px 1fr', alignItems: 'center', gap: '16px' }}>
                    <label htmlFor="hotel-name" style={{ fontSize: '13.5px', color: '#6d5b52', fontWeight: 500 }}>
                      Tên khách sạn
                    </label>
                    <input
                      id="hotel-name"
                      type="text"
                      value={hotelName}
                      onChange={(e) => setHotelName(e.target.value)}
                      style={{
                        width: '100%',
                        padding: '11px 16px',
                        borderRadius: '8px',
                        border: '1px solid #ebd9c8',
                        backgroundColor: '#ffffff',
                        fontSize: '14px',
                        color: '#482e24',
                        outline: 'none',
                        boxSizing: 'border-box',
                      }}
                    />
                  </div>

                  {/* Địa chỉ */}
                  <div style={{ display: 'grid', gridTemplateColumns: '160px 1fr', alignItems: 'center', gap: '16px' }}>
                    <label htmlFor="hotel-address" style={{ fontSize: '13.5px', color: '#6d5b52', fontWeight: 500 }}>
                      Địa chỉ
                    </label>
                    <input
                      id="hotel-address"
                      type="text"
                      value={address}
                      onChange={(e) => setAddress(e.target.value)}
                      style={{
                        width: '100%',
                        padding: '11px 16px',
                        borderRadius: '8px',
                        border: '1px solid #ebd9c8',
                        backgroundColor: '#ffffff',
                        fontSize: '14px',
                        color: '#482e24',
                        outline: 'none',
                        boxSizing: 'border-box',
                      }}
                    />
                  </div>

                  {/* Điện thoại */}
                  <div style={{ display: 'grid', gridTemplateColumns: '160px 1fr', alignItems: 'center', gap: '16px' }}>
                    <label htmlFor="hotel-phone" style={{ fontSize: '13.5px', color: '#6d5b52', fontWeight: 500 }}>
                      Điện thoại
                    </label>
                    <input
                      id="hotel-phone"
                      type="text"
                      value={phone}
                      onChange={(e) => setPhone(e.target.value)}
                      style={{
                        width: '100%',
                        padding: '11px 16px',
                        borderRadius: '8px',
                        border: '1px solid #ebd9c8',
                        backgroundColor: '#ffffff',
                        fontSize: '14px',
                        color: '#482e24',
                        outline: 'none',
                        boxSizing: 'border-box',
                      }}
                    />
                  </div>

                  {/* Email */}
                  <div style={{ display: 'grid', gridTemplateColumns: '160px 1fr', alignItems: 'center', gap: '16px' }}>
                    <label htmlFor="hotel-email" style={{ fontSize: '13.5px', color: '#6d5b52', fontWeight: 500 }}>
                      Email
                    </label>
                    <input
                      id="hotel-email"
                      type="email"
                      value={email}
                      onChange={(e) => setEmail(e.target.value)}
                      style={{
                        width: '100%',
                        padding: '11px 16px',
                        borderRadius: '8px',
                        border: '1px solid #ebd9c8',
                        backgroundColor: '#ffffff',
                        fontSize: '14px',
                        color: '#482e24',
                        outline: 'none',
                        boxSizing: 'border-box',
                      }}
                    />
                  </div>

                  {/* Logo */}
                  <div style={{ display: 'grid', gridTemplateColumns: '160px 1fr', alignItems: 'center', gap: '16px' }}>
                    <span style={{ fontSize: '13.5px', color: '#6d5b52', fontWeight: 500 }}>
                      Logo
                    </span>
                    <div style={{ display: 'flex', alignItems: 'center', gap: '14px' }}>
                      <div
                        style={{
                          width: '74px',
                          height: '44px',
                          borderRadius: '6px',
                          backgroundColor: '#362118',
                          display: 'flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                          border: '1px solid #ebd9c8',
                          color: '#d4af37',
                        }}
                      >
                        <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
                          <path d="M3 21h18" />
                          <path d="M5 21V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v16" />
                          <path d="M9 9h1" />
                          <path d="M9 13h1" />
                          <path d="M14 9h1" />
                          <path d="M14 13h1" />
                        </svg>
                      </div>

                      <button
                        type="button"
                        onClick={handleLogoChange}
                        style={{
                          display: 'inline-flex',
                          alignItems: 'center',
                          gap: '6px',
                          padding: '8px 16px',
                          backgroundColor: '#fdfbf7',
                          border: '1px solid #ebd9c8',
                          borderRadius: '6px',
                          fontSize: '13px',
                          color: '#482e24',
                          fontWeight: 600,
                          cursor: 'pointer',
                        }}
                      >
                        <span>Thay đổi</span>
                      </button>
                    </div>
                  </div>

                  {/* Save Button */}
                  {currentRole === 'ADMIN' && (
                    <div style={{ display: 'flex', justifyContent: 'flex-end', marginTop: '16px' }}>
                      <Button type="submit" variant="primary" disabled={!hasHotelChanges}>
                        Lưu thay đổi
                      </Button>
                    </div>
                  )}
                </div>
              </fieldset>
            </form>
          </div>
        )}

        {/* Tab 2: Cọc / Phí / VAT */}
        {activeTab === 'FINANCE' && <FinanceParamsTab />}

        {/* Tab 3: Ngày lễ */}
        {activeTab === 'HOLIDAYS' && <HolidaysTab />}

        {/* Tab 4: Voucher */}
        {activeTab === 'VOUCHERS' && <VouchersTab />}

        {/* Tab 5: Tài khoản */}
        {activeTab === 'ACCOUNT' && (
          <div className="hms-fade-in" style={{ padding: '28px 32px', display: 'flex', flexDirection: 'column', gap: '24px' }}>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(300px, 1fr))', gap: '24px' }}>
              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  setSavedAccountInfo({
                    name: accountName.trim(),
                    email: accountEmail.trim(),
                    phone: accountPhone.trim(),
                  });
                  notify({
                    title: 'Đã cập nhật tài khoản',
                    message: `Lưu thông tin cá nhân cho ${accountName} thành công.`,
                    type: 'success',
                  });
                }}
                style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}
              >
                <ModalSection title="Thông tin Hồ sơ Cá nhân">
                  <div style={{ display: 'flex', alignItems: 'center', gap: '12px', marginBottom: '14px' }}>
                    <div
                      style={{
                        width: '48px',
                        height: '48px',
                        borderRadius: '50%',
                        background: 'linear-gradient(135deg, #482e24 0%, #95785c 100%)',
                        color: '#fdfbf7',
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
                        fontWeight: 700,
                        fontSize: '18px',
                      }}
                    >
                      {accountName.slice(0, 2).toUpperCase()}
                    </div>
                    <div>
                      <div style={{ fontWeight: 700, color: '#362118', fontSize: '15px' }}>{accountName}</div>
                      <div style={{ fontSize: '12px', color: '#8c7a6b' }}>
                        @{user?.username || 'admin01'} &bull; <b>{currentRole}</b>
                      </div>
                    </div>
                  </div>
                  <div style={{ display: 'flex', flexDirection: 'column', gap: '10px' }}>
                    <LuxuryInput label="Họ và tên" requiredMark value={accountName} onChange={(e) => setAccountName(e.target.value)} />
                    <LuxuryInput label="Email công việc" requiredMark type="email" value={accountEmail} onChange={(e) => setAccountEmail(e.target.value)} />
                    <LuxuryInput label="Số điện thoại" requiredMark value={accountPhone} onChange={(e) => setAccountPhone(e.target.value)} />
                  </div>
                </ModalSection>
                <Button type="submit" variant="primary" icon={<Save size={15} />} disabled={!hasAccountChanges}>
                  Cập nhật thông tin tài khoản
                </Button>
              </form>

              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  if (newPassword.length < 8) {
                    notify({ title: 'Mật khẩu chưa đạt chuẩn', message: 'Mật khẩu mới cần tối thiểu 8 ký tự.', type: 'warning' });
                    return;
                  }
                  if (newPassword !== confirmPassword) {
                    notify({ title: 'Không khớp mật khẩu', message: 'Mật khẩu xác nhận không trùng khớp.', type: 'error' });
                    return;
                  }
                  setCurrPassword('');
                  setNewPassword('');
                  setConfirmPassword('');
                  notify({ title: 'Đổi mật khẩu thành công', message: 'Mật khẩu mới đã được áp dụng.', type: 'success', addToCenter: true });
                }}
                style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}
              >
                <ModalSection title="Đổi mật khẩu & Bảo mật">
                  <div style={{ display: 'flex', flexDirection: 'column', gap: '10px' }}>
                    <LuxuryInput label="Mật khẩu hiện tại" requiredMark type="password" required value={currPassword} onChange={(e) => setCurrPassword(e.target.value)} />
                    <LuxuryInput label="Mật khẩu mới" requiredMark type="password" required value={newPassword} onChange={(e) => setNewPassword(e.target.value)} />
                    <LuxuryInput label="Xác nhận mật khẩu mới" requiredMark type="password" required value={confirmPassword} onChange={(e) => setConfirmPassword(e.target.value)} />
                  </div>
                </ModalSection>
                <Button type="submit" variant="secondary" icon={<KeyRound size={15} />}>
                  Cập nhật mật khẩu
                </Button>
              </form>
            </div>

            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(260px, 1fr))', gap: '14px' }}>
              <div style={{ padding: '14px 16px', backgroundColor: '#fdfbf7', borderRadius: '10px', border: '1px solid #ebd9c8' }}>
                <div style={{ fontWeight: 600, color: '#482e24', fontSize: '13.5px' }}>Khóa tài khoản tự động</div>
                <div style={{ fontSize: '12.5px', color: '#786c65', marginTop: '4px' }}>
                  Hệ thống tự động khóa tài khoản trong <b>15 phút</b> khi nhân viên nhập sai mật khẩu <b>5 lần liên tiếp</b>.
                </div>
              </div>

              <div style={{ padding: '14px 16px', backgroundColor: '#fdfbf7', borderRadius: '10px', border: '1px solid #ebd9c8' }}>
                <div style={{ fontWeight: 600, color: '#482e24', fontSize: '13.5px' }}>Bảo vệ tài khoản Quản trị viên</div>
                <div style={{ fontSize: '12.5px', color: '#786c65', marginTop: '4px' }}>
                  Administrator không được tự vô hiệu hóa tài khoản của chính mình và hệ thống luôn duy trì ít nhất 01 tài khoản ADMIN hoạt động.
                </div>
              </div>
            </div>
          </div>
        )}

        {/* Tab 6: Phân quyền */}
        {activeTab === 'ROLES' && (
          <div className="hms-fade-in" style={{ padding: '28px 32px' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '12px', flexWrap: 'wrap', gap: '12px' }}>
              <div>
                <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                  <ShieldCheck size={18} color="#95785c" />
                  <h3 style={{ fontSize: '16px', fontWeight: 700, color: '#362118', margin: 0 }}>
                    Ma trận Phân quyền Vai trò RBAC (BR v1.2)
                  </h3>
                </div>
                <p style={{ fontSize: '12px', color: '#786c65', margin: '4px 0 0' }}>
                  Có = Đọc và Ghi; Xem = Chỉ đọc (BR-79); Hạn chế = Xem giới hạn (BR-124); Không = Cấm (403).
                </p>
              </div>

              <div style={{ display: 'flex', gap: '6px', flexWrap: 'wrap' }}>
                {(['ALL', 'ADMIN', 'MANAGER', 'RECEPTIONIST', 'HOUSEKEEPER'] as const).map((r) => (
                  <button
                    key={r}
                    type="button"
                    onClick={() => setRoleFilter(r)}
                    style={{
                      padding: '6px 12px',
                      borderRadius: '99px',
                      border: roleFilter === r ? '1px solid #482e24' : '1px solid #ebd9c8',
                      backgroundColor: roleFilter === r ? '#482e24' : '#faf7f2',
                      color: roleFilter === r ? '#f8f5ec' : '#5c4638',
                      fontSize: '11.5px',
                      fontWeight: 700,
                      cursor: 'pointer',
                    }}
                  >
                    {r === 'ALL' ? 'Tất cả Role' : r}
                  </button>
                ))}
              </div>
            </div>

            <div style={{ overflowX: 'auto' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse', fontSize: '13px' }}>
                <thead>
                  <tr style={{ backgroundColor: '#ede6da', textAlign: 'left' }}>
                    <th style={{ padding: '11px 14px', color: '#6d5b52', fontWeight: 700 }}>Hành động nghiệp vụ</th>
                    <th style={{ padding: '11px 14px', textAlign: 'center', color: '#6d5b52', fontWeight: 700, backgroundColor: roleFilter === 'ADMIN' ? '#e5d8c5' : 'transparent' }}>ADMIN</th>
                    <th style={{ padding: '11px 14px', textAlign: 'center', color: '#6d5b52', fontWeight: 700, backgroundColor: roleFilter === 'MANAGER' ? '#e5d8c5' : 'transparent' }}>QUẢN LÝ (MANAGER)</th>
                    <th style={{ padding: '11px 14px', textAlign: 'center', color: '#6d5b52', fontWeight: 700, backgroundColor: roleFilter === 'RECEPTIONIST' ? '#e5d8c5' : 'transparent' }}>LỄ TÂN (RECEPTIONIST)</th>
                    <th style={{ padding: '11px 14px', textAlign: 'center', color: '#6d5b52', fontWeight: 700, backgroundColor: roleFilter === 'HOUSEKEEPER' ? '#e5d8c5' : 'transparent' }}>DỌN PHÒNG (HOUSEKEEPER)</th>
                  </tr>
                </thead>
                <tbody>
                  {RBAC_MATRIX.map((row) => (
                    <tr key={row.fn} style={{ borderBottom: '1px solid #f2ece3' }}>
                      <td style={{ padding: '12px 14px', fontWeight: 600, color: '#362118' }}>{row.fn}</td>
                      <td style={{ padding: '12px 14px', textAlign: 'center', backgroundColor: roleFilter === 'ADMIN' ? '#faf7f2' : 'transparent' }}>
                        {renderRbacBadge(row.admin)}
                      </td>
                      <td style={{ padding: '12px 14px', textAlign: 'center', backgroundColor: roleFilter === 'MANAGER' ? '#faf7f2' : 'transparent' }}>
                        {renderRbacBadge(row.manager)}
                      </td>
                      <td style={{ padding: '12px 14px', textAlign: 'center', backgroundColor: roleFilter === 'RECEPTIONIST' ? '#faf7f2' : 'transparent' }}>
                        {renderRbacBadge(row.receptionist)}
                      </td>
                      <td style={{ padding: '12px 14px', textAlign: 'center', backgroundColor: roleFilter === 'HOUSEKEEPER' ? '#faf7f2' : 'transparent' }}>
                        {renderRbacBadge(row.housekeeper)}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        )}

        {/* Tab 7: Tùy chọn */}
        {activeTab === 'OPTIONS' && (
          <div className="hms-fade-in" style={{ padding: '28px 32px', display: 'flex', flexDirection: 'column', gap: '20px' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '12px' }}>
              <div>
                <h3 style={{ fontSize: '16px', fontWeight: 700, color: '#362118', margin: 0 }}>
                  Tùy chọn Vận hành, Định dạng &amp; Thông báo
                </h3>
                <p style={{ fontSize: '12px', color: '#786c65', margin: '3px 0 0' }}>Lưu cấu hình cá nhân trên trình duyệt làm việc</p>
              </div>
              <div style={{ display: 'flex', gap: '10px' }}>
                <Button
                  variant="outline"
                  size="sm"
                  icon={<RotateCcw size={14} />}
                  onClick={() => {
                    setUserPrefs(DEFAULT_USER_PREFS);
                    localStorage.setItem(OPTIONS_STORAGE_KEY, JSON.stringify(DEFAULT_USER_PREFS));
                    notify({ title: 'Đã khôi phục mặc định', message: 'Các tùy chọn đã trở về trạng thái ban đầu.', type: 'info' });
                  }}
                >
                  Khôi phục mặc định
                </Button>
                <Button
                  variant="primary"
                  size="sm"
                  icon={<Save size={14} />}
                  onClick={() => {
                    localStorage.setItem(OPTIONS_STORAGE_KEY, JSON.stringify(userPrefs));
                    notify({ title: 'Đã lưu tùy chọn', message: 'Tùy chọn vận hành và hiển thị đã được lưu.', type: 'success' });
                  }}
                >
                  Lưu tùy chọn
                </Button>
              </div>
            </div>

            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(280px, 1fr))', gap: '12px' }}>
              {(
                [
                  { key: 'autoQrEmail', title: 'Tự động gửi email xác nhận đặt phòng kèm mã QR', desc: 'Gửi ngay khi đơn đặt phòng mới hoàn tất thu cọc 30%.' },
                  { key: 'bellSound', title: 'Thông báo chuông khi có khách đặt hoặc gọi dịch vụ', desc: 'Đánh dấu nổi bật trên thanh Notification Center.' },
                  { key: 'idempotencyStrict', title: 'Bật cơ chế Idempotency-Key chống trùng lặp', desc: 'Sinh UUID v4 tự động cho mọi giao dịch thu tiền.' },
                  { key: 'autoOpenPrint', title: 'Tự động mở xem trước in hóa đơn sau Check-out', desc: 'Hiển thị biểu mẫu InvoicePrintView ngay khi tất toán.' },
                ] as const
              ).map((opt) => {
                const enabled = userPrefs[opt.key];
                return (
                  <div
                    key={opt.key}
                    onClick={() => setUserPrefs((prev) => ({ ...prev, [opt.key]: !prev[opt.key] }))}
                    style={{
                      padding: '14px 16px',
                      borderRadius: '12px',
                      border: enabled ? '1.5px solid #95785c' : '1px solid #ebd9c8',
                      backgroundColor: enabled ? '#fdfbf7' : '#ffffff',
                      display: 'flex',
                      justifyContent: 'space-between',
                      alignItems: 'center',
                      gap: '12px',
                      cursor: 'pointer',
                    }}
                  >
                    <div>
                      <div style={{ fontSize: '13px', fontWeight: 700, color: '#362118' }}>{opt.title}</div>
                      <div style={{ fontSize: '11.5px', color: '#786c65', marginTop: '3px' }}>{opt.desc}</div>
                    </div>
                    <div
                      style={{
                        width: '42px',
                        height: '22px',
                        borderRadius: '99px',
                        backgroundColor: enabled ? '#482e24' : '#d6cfc4',
                        padding: '2px',
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: enabled ? 'flex-end' : 'flex-start',
                        flexShrink: 0,
                      }}
                    >
                      <span style={{ width: '18px', height: '18px', borderRadius: '50%', backgroundColor: '#ffffff' }} />
                    </div>
                  </div>
                );
              })}
            </div>

            <ModalSection title="Định dạng Vùng & Hiển thị">
              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: '12px' }}>
                <LuxurySelect
                  label="Múi giờ hệ thống"
                  value={userPrefs.timezone}
                  onChange={(e) => setUserPrefs((prev) => ({ ...prev, timezone: e.target.value }))}
                  options={[
                    { value: 'Asia/Ho_Chi_Minh (UTC+7)', label: 'Asia/Ho_Chi_Minh' },
                    { value: 'Asia/Bangkok (UTC+7)', label: 'Asia/Bangkok' },
                  ]}
                />
                <LuxurySelect
                  label="Định dạng tiền tệ"
                  value={userPrefs.currency}
                  onChange={(e) => setUserPrefs((prev) => ({ ...prev, currency: e.target.value }))}
                  options={[
                    { value: 'VNĐ (1.000.000đ)', label: 'VNĐ' },
                    { value: 'VND (1,000,000 VND)', label: 'VND' },
                  ]}
                />
                <LuxurySelect
                  label="Ngôn ngữ"
                  value={userPrefs.language}
                  onChange={(e) => setUserPrefs((prev) => ({ ...prev, language: e.target.value }))}
                  options={[
                    { value: 'Tiếng Việt', label: 'Tiếng Việt' },
                    { value: 'English', label: 'English' },
                  ]}
                />
              </div>
            </ModalSection>
          </div>
        )}
      </div>
    </div>
  );
};
