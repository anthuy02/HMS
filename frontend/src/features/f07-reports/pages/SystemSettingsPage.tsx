import React, { useState } from 'react';
import { Save, ShieldCheck, RotateCcw } from 'lucide-react';
import { Link } from 'react-router-dom';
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

type SettingsTab = 'FINANCE' | 'HOLIDAYS' | 'VOUCHERS' | 'ACCOUNT' | 'ROLES' | 'OPTIONS';
type RbacPermission = 'Có' | 'Xem' | 'Hạn chế' | 'Không';

interface RbacMatrixRow {
  fn: string;
  admin: RbacPermission;
  manager: RbacPermission;
  receptionist: RbacPermission;
  housekeeper: RbacPermission;
}

// Quyền theo ma trận RBAC trong docs/BR_v1.2.md.
const RBAC_MATRIX: RbacMatrixRow[] = [
  {
    fn: 'Đăng nhập, đăng xuất',
    admin: 'Có',
    manager: 'Có',
    receptionist: 'Có',
    housekeeper: 'Có',
  },
  {
    fn: 'Quản lý tài khoản, vai trò, phân quyền',
    admin: 'Có',
    manager: 'Không',
    receptionist: 'Không',
    housekeeper: 'Không',
  },
  {
    fn: 'Cấu hình ngày lễ, cọc, phí, VAT và danh mục dịch vụ',
    admin: 'Có',
    manager: 'Xem',
    receptionist: 'Xem',
    housekeeper: 'Không',
  },
  {
    fn: 'Tạo, sửa, xóa phòng và loại phòng, đưa phòng vào bảo trì',
    admin: 'Có',
    manager: 'Có',
    receptionist: 'Xem',
    housekeeper: 'Xem',
  },
  {
    fn: 'Thiết lập giá phòng, voucher khuyến mãi',
    admin: 'Xem',
    manager: 'Có',
    receptionist: 'Xem',
    housekeeper: 'Không',
  },
  {
    fn: 'Xem trạng thái và sơ đồ phòng',
    admin: 'Có',
    manager: 'Có',
    receptionist: 'Có',
    housekeeper: 'Có',
  },
  {
    fn: 'Tìm phòng, đặt phòng, hủy, đổi lịch, gán phòng, sửa thông tin khách',
    admin: 'Không',
    manager: 'Có',
    receptionist: 'Có',
    housekeeper: 'Không',
  },
  {
    fn: 'Check-in, check-out',
    admin: 'Không',
    manager: 'Có',
    receptionist: 'Có',
    housekeeper: 'Không',
  },
  {
    fn: 'Thêm dịch vụ, ghi nhận thanh toán, xem số dư, xuất hóa đơn',
    admin: 'Không',
    manager: 'Có',
    receptionist: 'Có',
    housekeeper: 'Không',
  },
  {
    fn: 'Giao nhiệm vụ dọn phòng',
    admin: 'Không',
    manager: 'Có',
    receptionist: 'Có',
    housekeeper: 'Không',
  },
  {
    fn: 'Xem nhiệm vụ dọn phòng và cập nhật phòng đã dọn xong',
    admin: 'Không',
    manager: 'Xem',
    receptionist: 'Xem',
    housekeeper: 'Có',
  },
  {
    fn: 'Dashboard và Báo cáo',
    admin: 'Có',
    manager: 'Có',
    receptionist: 'Hạn chế',
    housekeeper: 'Không',
  },
];

function renderRbacBadge(permission: RbacPermission) {
  const styles: Record<RbacPermission, { bg: string; color: string; border: string }> = {
    'Có': { bg: '#dcfce7', color: '#15803d', border: '#86efac' },
    'Xem': { bg: '#e0f2fe', color: '#0369a1', border: '#7dd3fc' },
    'Hạn chế': { bg: '#fef3c7', color: '#b45309', border: '#fde68a' },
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

  const [activeTab, setActiveTab] = useState<SettingsTab>('FINANCE');

  const accountName = user?.fullName || user?.username || 'Tài khoản';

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
          Quản lý tham số cọc/phí/VAT, ngày lễ, voucher và phân quyền hệ thống.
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

        {/* Cọc / Phí / VAT */}
        {activeTab === 'FINANCE' && <FinanceParamsTab />}

        {/* Ngày lễ */}
        {activeTab === 'HOLIDAYS' && <HolidaysTab />}

        {/* Voucher */}
        {activeTab === 'VOUCHERS' && <VouchersTab />}

        {/* Tài khoản */}
        {activeTab === 'ACCOUNT' && (
          <div className="hms-fade-in" style={{ padding: '28px 32px', display: 'flex', flexDirection: 'column', gap: '24px' }}>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(min(100%, 300px), 1fr))', gap: '24px' }}>
              <div>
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
                        @{user?.username || ''} &bull; <b>{currentRole}</b>
                      </div>
                    </div>
                  </div>
                  <div style={{ display: 'flex', flexDirection: 'column', gap: '10px' }}>
                    <LuxuryInput id="account-full-name" label="Họ và tên" readOnly value={accountName} />
                    <LuxuryInput id="account-email" label="Email công việc" type="email" readOnly value={user?.email ?? ''} />
                    <LuxuryInput id="account-phone" label="Số điện thoại" readOnly value={user?.phone ?? ''} />
                  </div>
                </ModalSection>
              </div>

              <ModalSection title="Mật khẩu">
                {currentRole === 'ADMIN' ? (
                  <p>Đặt lại mật khẩu trong <Link to="/users">Quản lý nhân viên</Link>.</p>
                ) : (
                  <p>Liên hệ Quản trị viên để đặt lại mật khẩu.</p>
                )}
              </ModalSection>
            </div>

            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(260px, 1fr))', gap: '14px' }}>
              <div style={{ padding: '14px 16px', backgroundColor: '#fdfbf7', borderRadius: '10px', border: '1px solid #ebd9c8' }}>
                <div style={{ fontWeight: 600, color: '#482e24', fontSize: '13.5px' }}>Khóa tài khoản tự động</div>
                <div style={{ fontSize: '12.5px', color: '#786c65', marginTop: '4px' }}>
                  Hệ thống tự động khóa tài khoản trong <b>15 phút</b> khi nhân viên nhập sai mật khẩu <b>5 lần liên tiếp</b>.
                </div>
              </div>

              <div style={{ padding: '14px 16px', backgroundColor: '#fdfbf7', borderRadius: '10px', border: '1px solid #ebd9c8' }}>
                <div style={{ fontWeight: 600, color: '#482e24', fontSize: '13.5px' }}>Bảo vệ tài khoản ADMIN</div>
                <div style={{ fontSize: '12.5px', color: '#786c65', marginTop: '4px' }}>
                  ADMIN không thể tự vô hiệu hóa tài khoản của mình. Hệ thống luôn duy trì ít nhất một tài khoản ADMIN đang hoạt động.
                </div>
              </div>
            </div>
          </div>
        )}

        {/* Phân quyền */}
        {activeTab === 'ROLES' && (
          <div className="hms-fade-in" style={{ padding: '28px 32px' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '12px', flexWrap: 'wrap', gap: '12px' }}>
              <div>
                <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                  <ShieldCheck size={18} color="#95785c" />
                  <h3 style={{ fontSize: '16px', fontWeight: 700, color: '#362118', margin: 0 }}>
                    Ma trận phân quyền RBAC
                  </h3>
                </div>
                <p style={{ fontSize: '12px', color: '#786c65', margin: '4px 0 0' }}>
                  Có = Đọc và ghi · Xem = Chỉ đọc · Hạn chế = Xem giới hạn · Không = Không có quyền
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
                    {r === 'ALL' ? 'Tất cả vai trò' : r}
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
                    <th style={{ padding: '11px 14px', textAlign: 'center', color: '#6d5b52', fontWeight: 700, backgroundColor: roleFilter === 'MANAGER' ? '#e5d8c5' : 'transparent' }}>MANAGER</th>
                    <th style={{ padding: '11px 14px', textAlign: 'center', color: '#6d5b52', fontWeight: 700, backgroundColor: roleFilter === 'RECEPTIONIST' ? '#e5d8c5' : 'transparent' }}>RECEPTIONIST</th>
                    <th style={{ padding: '11px 14px', textAlign: 'center', color: '#6d5b52', fontWeight: 700, backgroundColor: roleFilter === 'HOUSEKEEPER' ? '#e5d8c5' : 'transparent' }}>HOUSEKEEPER</th>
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

        {/* Tùy chọn */}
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
