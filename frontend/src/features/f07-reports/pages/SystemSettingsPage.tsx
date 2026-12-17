import React, { useState, useEffect } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { renderQueryState } from '../../../components/common/queryState';
import { Save, KeyRound, ShieldCheck, RotateCcw, CheckCircle2, XCircle } from 'lucide-react';
import { systemConfigService } from '../../../api/services/systemConfig.service';
import { useAuth } from '../../../app/providers/AuthProvider';
import { Role } from '../../../types/rbac.types';
import { ModalSection } from '../../../components/common/Modal';
import { LuxuryInput, LuxurySelect } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';

const OPTIONS_STORAGE_KEY = 'hms_user_preferences_v1';

const RBAC_MATRIX = [
  { fn: 'Quản lý Nhân sự & Phân quyền', admin: true, manager: false, receptionist: false, housekeeper: false, rule: 'BR-75, BR-94' },
  { fn: 'Cấu hình Tỷ lệ Cọc / Phí DV / VAT', admin: true, manager: false, receptionist: false, housekeeper: false, rule: 'BR-55, BR-88' },
  { fn: 'Thiết lập Giá phòng & Voucher', admin: false, manager: true, receptionist: false, housekeeper: false, rule: 'BR-101' },
  { fn: 'Khóa / Mở lại phòng Bảo trì', admin: true, manager: true, receptionist: false, housekeeper: false, rule: 'BR-61, BR-104' },
  { fn: 'Tạo Đặt phòng, Đổi lịch & Hủy cọc', admin: true, manager: true, receptionist: true, housekeeper: false, rule: 'BR-03, BR-21, BR-25' },
  { fn: 'Check-in / Check-out tại Quầy lễ tân', admin: true, manager: true, receptionist: true, housekeeper: false, rule: 'BR-27, BR-40' },
  { fn: 'Áp dụng Chiết khấu Hóa đơn', admin: true, manager: true, receptionist: false, housekeeper: false, rule: 'BR-53' },
  { fn: 'Thu tiền / Hoàn tiền', admin: true, manager: true, receptionist: true, housekeeper: false, rule: 'BR-06, BR-86' },
  { fn: 'Gọi Dịch vụ Phòng & Báo hư hao', admin: true, manager: true, receptionist: true, housekeeper: true, rule: 'BR-34, BR-36' },
  { fn: 'Bảng việc Buồng phòng & Dọn dẹp', admin: true, manager: true, receptionist: false, housekeeper: true, rule: 'BR-112' },
  { fn: 'Báo cáo Điều hành & Xuất Excel', admin: true, manager: true, receptionist: false, housekeeper: false, rule: 'BR-75' },
];

export const SystemSettingsPage: React.FC = () => {
  const queryClient = useQueryClient();
  const { user } = useAuth();
  const { notify } = useNotification();
  const currentRole = user?.role || 'ADMIN';

  const [activeTab, setActiveTab] = useState<'HOTEL' | 'ACCOUNT' | 'ROLES' | 'OPTIONS'>('HOTEL');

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
  const [userPrefs, setUserPrefs] = useState(() => {
    try {
      const raw = localStorage.getItem(OPTIONS_STORAGE_KEY);
      if (raw) return JSON.parse(raw);
    } catch {
      // ignore
    }
    return {
      autoQrEmail: true,
      bellSound: true,
      idempotencyStrict: true,
      autoOpenPrint: false,
      timezone: 'Asia/Ho_Chi_Minh (UTC+7)',
      currency: 'VNĐ (1.000.000đ)',
      language: 'Tiếng Việt',
    };
  });

  // Hotel info states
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

  // Financial parameter states (BR-88)
  const [depositRate, setDepositRate] = useState<number>(30);
  const [serviceFeeRate, setServiceFeeRate] = useState<number>(5);
  const [vatRate, setVatRate] = useState<number>(10);
  const [isEditingParams, setIsEditingParams] = useState(false);

  const [loading, setLoading] = useState(false);
  const [savedSuccess, setSavedSuccess] = useState(false);

  const configQuery = useQuery({
    queryKey: ['system-config'],
    queryFn: systemConfigService.getConfig,
  });
  const { data: config } = configQuery;

  useEffect(() => {
    if (config) {
      setDepositRate(config.depositRatePercent);
      setServiceFeeRate(config.serviceFeeRatePercent);
      setVatRate(config.vatRatePercent);
    }
  }, [config]);

  const hasGeneralChanges =
    hotelName.trim() !== savedHotelInfo.hotelName ||
    address.trim() !== savedHotelInfo.address ||
    phone.trim() !== savedHotelInfo.phone ||
    email.trim() !== savedHotelInfo.email ||
    (config
      ? depositRate !== config.depositRatePercent ||
        serviceFeeRate !== config.serviceFeeRatePercent ||
        vatRate !== config.vatRatePercent
      : depositRate !== 30 || serviceFeeRate !== 5 || vatRate !== 10);

  const hasAccountChanges =
    accountName.trim() !== savedAccountInfo.name ||
    accountEmail.trim() !== savedAccountInfo.email ||
    accountPhone.trim() !== savedAccountInfo.phone;

  const handleSaveHotelInfo = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setSavedSuccess(false);

    try {
      await systemConfigService.updateConfig(
        {
          depositRatePercent: depositRate,
          serviceFeeRatePercent: serviceFeeRate,
          vatRatePercent: vatRate,
        },
        currentRole
      );
      setSavedHotelInfo({
        hotelName: hotelName.trim(),
        address: address.trim(),
        phone: phone.trim(),
        email: email.trim(),
      });
      queryClient.invalidateQueries({ queryKey: ['system-config'] });
      setSavedSuccess(true);
      setTimeout(() => setSavedSuccess(false), 3500);
    } catch (err: any) {
      alert(err.message || 'Lỗi khi lưu cấu hình');
    } finally {
      setLoading(false);
    }
  };

  const handleLogoChange = () => {
    alert('Vui lòng chọn file hình ảnh logo khách sạn mới (.png, .svg, .jpg, max 2MB)');
  };

  const queryState = renderQueryState(configQuery);
  if (queryState) return queryState;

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
          Cấu hình thông tin khách sạn, phụ thu check-in/out và quy định hủy đặt phòng.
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
          style={{
            display: 'flex',
            borderBottom: '1px solid #f2ece3',
            padding: '0 28px',
            gap: '32px',
          }}
        >
          {[
            { id: 'HOTEL', label: 'Thông tin khách sạn' },
            { id: 'ACCOUNT', label: 'Tài khoản' },
            { id: 'ROLES', label: 'Phân quyền' },
            { id: 'OPTIONS', label: 'Tùy chọn' },
          ].map((tab) => {
            const isActive = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                onClick={() => setActiveTab(tab.id as any)}
                style={{
                  padding: '18px 0 16px',
                  background: 'none',
                  border: 'none',
                  borderBottom: isActive ? '2px solid #482e24' : '2px solid transparent',
                  fontSize: '14px',
                  fontWeight: isActive ? 700 : 500,
                  color: isActive ? '#362118' : '#786c65',
                  cursor: 'pointer',
                  transition: 'all 0.15s ease',
                }}
              >
                {tab.label}
              </button>
            );
          })}
        </div>

        {/* Tab 1: Thông tin khách sạn (Figma Node 46-2461) */}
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
                ✓ Lưu thay đổi thông tin khách sạn và tham số tài chính thành công!
              </div>
            )}

            <form onSubmit={handleSaveHotelInfo}>
              {currentRole !== 'ADMIN' && (
                <p role="status" style={{ margin: '0 0 16px', fontSize: '13px', color: '#73675e' }}>
                  Bạn chỉ có quyền xem cấu hình hệ thống. Chỉ ADMIN được chỉnh sửa.
                </p>
              )}
              <fieldset disabled={currentRole !== 'ADMIN'} style={{ border: 0, margin: 0, padding: 0, minWidth: 0 }}>
              <div style={{ display: 'flex', flexDirection: 'column', gap: '20px' }}>
                {/* Tên khách sạn */}
                <div style={{ display: 'grid', gridTemplateColumns: '160px 1fr', alignItems: 'center', gap: '16px' }}>
                  <label style={{ fontSize: '13.5px', color: '#6d5b52', fontWeight: 500 }}>
                    Tên khách sạn
                  </label>
                  <input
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
                  <label style={{ fontSize: '13.5px', color: '#6d5b52', fontWeight: 500 }}>
                    Địa chỉ
                  </label>
                  <input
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
                  <label style={{ fontSize: '13.5px', color: '#6d5b52', fontWeight: 500 }}>
                    Điện thoại
                  </label>
                  <input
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
                  <label style={{ fontSize: '13.5px', color: '#6d5b52', fontWeight: 500 }}>
                    Email
                  </label>
                  <input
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
                  <label style={{ fontSize: '13.5px', color: '#6d5b52', fontWeight: 500 }}>
                    Logo
                  </label>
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
                        <path d="M3 21h18"/>
                        <path d="M5 21V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v16"/>
                        <path d="M9 9h1"/>
                        <path d="M9 13h1"/>
                        <path d="M14 9h1"/>
                        <path d="M14 13h1"/>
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
                      <span>🔄</span>
                      <span>Thay đổi</span>
                    </button>
                  </div>
                </div>

                {/* Bottom Highlighted Banner: Tham số tài chính hệ thống */}
                <div
                  style={{
                    marginTop: '8px',
                    padding: '16px 20px',
                    backgroundColor: '#f7f1e6',
                    borderRadius: '10px',
                    border: '1px solid #ede4d5',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    flexWrap: 'wrap',
                    gap: '12px',
                  }}
                >
                  <div style={{ display: 'flex', alignItems: 'center', gap: '20px', flexWrap: 'wrap' }}>
                    <span style={{ fontSize: '13.5px', fontWeight: 700, color: '#482e24' }}>
                      Tham số tài chính hệ thống:
                    </span>
                    <span style={{ fontSize: '13px', color: '#594539' }}>
                      Tỷ lệ cọc mặc định: <b>{depositRate}%</b>
                    </span>
                    <span style={{ color: '#baa797' }}>•</span>
                    <span style={{ fontSize: '13px', color: '#594539' }}>
                      Phí dịch vụ: <b>{serviceFeeRate}%</b>
                    </span>
                    <span style={{ color: '#baa797' }}>•</span>
                    <span style={{ fontSize: '13px', color: '#594539' }}>
                      Thuế VAT: <b>{vatRate}%</b>
                    </span>
                  </div>

                  <button
                    type="button"
                    onClick={() => setIsEditingParams(!isEditingParams)}
                    style={{
                      background: 'none',
                      border: 'none',
                      fontSize: '12.5px',
                      color: '#95785c',
                      textDecoration: 'underline',
                      fontWeight: 600,
                      cursor: 'pointer',
                    }}
                  >
                    {isEditingParams ? 'Thu gọn' : 'Chỉnh sửa tham số'}
                  </button>
                </div>

                {/* Inline Financial Parameter Inputs if expanded */}
                {isEditingParams && (
                  <div
                    style={{
                      display: 'grid',
                      gridTemplateColumns: 'repeat(3, 1fr)',
                      gap: '14px',
                      padding: '16px',
                      backgroundColor: '#fdfbf7',
                      borderRadius: '8px',
                      border: '1px dashed #ebd9c8',
                    }}
                  >
                    <div>
                      <label style={{ display: 'block', fontSize: '12px', fontWeight: 600, color: '#482e24', marginBottom: '4px' }}>
                        Tỷ lệ cọc mặc định %
                      </label>
                      <input
                        type="number"
                        min={10}
                        max={100}
                        value={depositRate}
                        onChange={(e) => setDepositRate(Number(e.target.value))}
                        style={{ width: '100%', padding: '8px 10px', borderRadius: '6px', border: '1px solid #ebd9c8', fontSize: '13px' }}
                      />
                    </div>
                    <div>
                      <label style={{ display: 'block', fontSize: '12px', fontWeight: 600, color: '#482e24', marginBottom: '4px' }}>
                        Phí phục vụ %
                      </label>
                      <input
                        type="number"
                        min={0}
                        max={20}
                        value={serviceFeeRate}
                        onChange={(e) => setServiceFeeRate(Number(e.target.value))}
                        style={{ width: '100%', padding: '8px 10px', borderRadius: '6px', border: '1px solid #ebd9c8', fontSize: '13px' }}
                      />
                    </div>
                    <div>
                      <label style={{ display: 'block', fontSize: '12px', fontWeight: 600, color: '#482e24', marginBottom: '4px' }}>
                        Thuế GTGT VAT %
                      </label>
                      <input
                        type="number"
                        min={0}
                        max={30}
                        value={vatRate}
                        onChange={(e) => setVatRate(Number(e.target.value))}
                        style={{ width: '100%', padding: '8px 10px', borderRadius: '6px', border: '1px solid #ebd9c8', fontSize: '13px' }}
                      />
                    </div>
                  </div>
                )}

                {/* Save Button */}
                <div style={{ display: 'flex', justifyContent: 'flex-end', marginTop: '16px' }}>
                  <button
                    type="submit"
                    disabled={loading || !hasGeneralChanges}
                    style={{
                      padding: '11px 26px',
                      backgroundColor: loading || !hasGeneralChanges ? '#cbbdb0' : '#482e24',
                      color: '#f8f5ec',
                      border: 'none',
                      borderRadius: '8px',
                      fontSize: '13.5px',
                      fontWeight: 600,
                      cursor: loading || !hasGeneralChanges ? 'not-allowed' : 'pointer',
                      boxShadow: loading || !hasGeneralChanges ? 'none' : '0 4px 12px rgba(72, 46, 36, 0.2)',
                      transition: 'background-color 0.15s ease',
                    }}
                    onMouseEnter={(e) => {
                      if (!loading && hasGeneralChanges) e.currentTarget.style.backgroundColor = '#362118';
                    }}
                    onMouseLeave={(e) => {
                      if (!loading && hasGeneralChanges) e.currentTarget.style.backgroundColor = '#482e24';
                    }}
                  >
                    {loading ? 'Đang lưu...' : 'Lưu thay đổi'}
                  </button>
                </div>
              </div>
              </fieldset>
            </form>
          </div>
        )}

        {/* Tab 2: Tài khoản */}
        {activeTab === 'ACCOUNT' && (
          <div className="hms-fade-in" style={{ padding: '28px 32px', display: 'flex', flexDirection: 'column', gap: '24px' }}>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(300px, 1fr))', gap: '24px' }}>
              {/* Profile Card & Form */}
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

              {/* Change Password & Security Rules */}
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

        {/* Tab 3: Phân quyền */}
        {activeTab === 'ROLES' && (
          <div className="hms-fade-in" style={{ padding: '28px 32px' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '16px', flexWrap: 'wrap', gap: '12px' }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                <ShieldCheck size={18} color="#95785c" />
                <h3 style={{ fontSize: '16px', fontWeight: 700, color: '#362118', margin: 0 }}>
                  Ma trận Phân quyền Vai trò RBAC
                </h3>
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
                    <th style={{ padding: '11px 14px', color: '#6d5b52', fontWeight: 700 }}>Chức năng nghiệp vụ</th>
                    <th style={{ padding: '11px 14px', textAlign: 'center', color: '#6d5b52', fontWeight: 700, backgroundColor: roleFilter === 'ADMIN' ? '#e5d8c5' : 'transparent' }}>ADMIN</th>
                    <th style={{ padding: '11px 14px', textAlign: 'center', color: '#6d5b52', fontWeight: 700, backgroundColor: roleFilter === 'MANAGER' ? '#e5d8c5' : 'transparent' }}>MANAGER</th>
                    <th style={{ padding: '11px 14px', textAlign: 'center', color: '#6d5b52', fontWeight: 700, backgroundColor: roleFilter === 'RECEPTIONIST' ? '#e5d8c5' : 'transparent' }}>RECEPTIONIST</th>
                    <th style={{ padding: '11px 14px', textAlign: 'center', color: '#6d5b52', fontWeight: 700, backgroundColor: roleFilter === 'HOUSEKEEPER' ? '#e5d8c5' : 'transparent' }}>HOUSEKEEPER</th>
                    <th style={{ padding: '11px 14px', textAlign: 'right', color: '#6d5b52', fontWeight: 700 }}>Quy tắc</th>
                  </tr>
                </thead>
                <tbody>
                  {RBAC_MATRIX.map((row) => (
                    <tr key={row.fn} style={{ borderBottom: '1px solid #f2ece3' }}>
                      <td style={{ padding: '12px 14px', fontWeight: 600, color: '#362118' }}>{row.fn}</td>
                      <td style={{ padding: '12px 14px', textAlign: 'center', backgroundColor: roleFilter === 'ADMIN' ? '#faf7f2' : 'transparent' }}>
                        {row.admin ? <CheckCircle2 size={16} color="#15803d" style={{ margin: '0 auto' }} /> : <XCircle size={15} color="#d6cfc4" style={{ margin: '0 auto' }} />}
                      </td>
                      <td style={{ padding: '12px 14px', textAlign: 'center', backgroundColor: roleFilter === 'MANAGER' ? '#faf7f2' : 'transparent' }}>
                        {row.manager ? <CheckCircle2 size={16} color="#15803d" style={{ margin: '0 auto' }} /> : <XCircle size={15} color="#d6cfc4" style={{ margin: '0 auto' }} />}
                      </td>
                      <td style={{ padding: '12px 14px', textAlign: 'center', backgroundColor: roleFilter === 'RECEPTIONIST' ? '#faf7f2' : 'transparent' }}>
                        {row.receptionist ? <CheckCircle2 size={16} color="#15803d" style={{ margin: '0 auto' }} /> : <XCircle size={15} color="#d6cfc4" style={{ margin: '0 auto' }} />}
                      </td>
                      <td style={{ padding: '12px 14px', textAlign: 'center', backgroundColor: roleFilter === 'HOUSEKEEPER' ? '#faf7f2' : 'transparent' }}>
                        {row.housekeeper ? <CheckCircle2 size={16} color="#15803d" style={{ margin: '0 auto' }} /> : <XCircle size={15} color="#d6cfc4" style={{ margin: '0 auto' }} />}
                      </td>
                      <td style={{ padding: '12px 14px', textAlign: 'right', fontSize: '11.5px', fontWeight: 700, color: '#95785c' }}>{row.rule}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        )}

        {/* Tab 4: Tùy chọn */}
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
                    const def = {
                      autoQrEmail: true,
                      bellSound: true,
                      idempotencyStrict: true,
                      autoOpenPrint: false,
                      timezone: 'Asia/Ho_Chi_Minh (UTC+7)',
                      currency: 'VNĐ (1.000.000đ)',
                      language: 'Tiếng Việt',
                    };
                    setUserPrefs(def);
                    localStorage.setItem(OPTIONS_STORAGE_KEY, JSON.stringify(def));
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
              {[
                { key: 'autoQrEmail', title: 'Tự động gửi email xác nhận đặt phòng kèm mã QR', desc: 'Gửi ngay khi đơn đặt phòng mới hoàn tất thu cọc 30%.' },
                { key: 'bellSound', title: 'Thông báo chuông khi có khách đặt hoặc gọi dịch vụ', desc: 'Đánh dấu nổi bật trên thanh Notification Center.' },
                { key: 'idempotencyStrict', title: 'Bật cơ chế Idempotency-Key chống trùng lặp', desc: 'Sinh UUID v4 tự động cho mọi giao dịch thu tiền.' },
                { key: 'autoOpenPrint', title: 'Tự động mở xem trước in hóa đơn sau Check-out', desc: 'Hiển thị biểu mẫu InvoicePrintView ngay khi tất toán.' },
              ].map((opt) => {
                const enabled = Boolean(userPrefs[opt.key]);
                return (
                  <div
                    key={opt.key}
                    onClick={() => setUserPrefs((prev: any) => ({ ...prev, [opt.key]: !prev[opt.key] }))}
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
                  onChange={(e) => setUserPrefs((prev: any) => ({ ...prev, timezone: e.target.value }))}
                  options={[
                    { value: 'Asia/Ho_Chi_Minh (UTC+7)', label: 'Asia/Ho_Chi_Minh' },
                    { value: 'Asia/Bangkok (UTC+7)', label: 'Asia/Bangkok' },
                  ]}
                />
                <LuxurySelect
                  label="Định dạng tiền tệ"
                  value={userPrefs.currency}
                  onChange={(e) => setUserPrefs((prev: any) => ({ ...prev, currency: e.target.value }))}
                  options={[
                    { value: 'VNĐ (1.000.000đ)', label: 'VNĐ' },
                    { value: 'VND (1,000,000 VND)', label: 'VND' },
                  ]}
                />
                <LuxurySelect
                  label="Ngôn ngữ"
                  value={userPrefs.language}
                  onChange={(e) => setUserPrefs((prev: any) => ({ ...prev, language: e.target.value }))}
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
