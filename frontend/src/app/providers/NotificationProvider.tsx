import React, { createContext, useContext, useState, useCallback, useLayoutEffect } from 'react';
import { createPortal } from 'react-dom';

export type NotificationType = 'success' | 'error' | 'warning' | 'info';

export interface ToastMessage {
  id: string;
  title?: string;
  message: string;
  type: NotificationType;
  duration?: number;
}

export interface SystemNotification {
  id: string;
  title: string;
  description: string;
  type: NotificationType;
  timeLabel: string;
  read: boolean;
  link?: string;
}

interface NotificationContextValue {
  notify: (input: { title?: string; message: string; type?: NotificationType; duration?: number; addToCenter?: boolean; link?: string }) => void;
  notifications: SystemNotification[];
  unreadCount: number;
  markAsRead: (id: string) => void;
  markAllAsRead: () => void;
  clearRead: () => void;
}

const INITIAL_NOTIFICATIONS: SystemNotification[] = [
  {
    id: 'notif-1',
    title: 'Phòng 202 cần dọn dẹp',
    description: 'Nhiệm vụ buồng phòng [TASK-202] đang chờ nhân viên tiếp nhận.',
    type: 'warning',
    timeLabel: '5 phút trước',
    read: false,
    link: '/housekeeping',
  },
  {
    id: 'notif-2',
    title: 'Lịch Check-in hôm nay',
    description: 'Đơn DP00122 (Phòng 205) dự kiến check-in lúc 14:30.',
    type: 'info',
    timeLabel: '18 phút trước',
    read: false,
    link: '/front-desk?tab=CHECK_IN',
  },
  {
    id: 'notif-3',
    title: 'Hóa đơn HD00122 chờ quyết toán',
    description: 'Khách Trần Thị B còn dư nợ 1.550.000 VNĐ cần thanh toán.',
    type: 'success',
    timeLabel: '1 giờ trước',
    read: true,
    link: '/billing/inv-122',
  },
];

const NotificationContext = createContext<NotificationContextValue | null>(null);

export const NotificationProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [toasts, setToasts] = useState<ToastMessage[]>([]);
  const [toastHost, setToastHost] = useState<HTMLElement>(document.body);
  const hasToasts = toasts.length > 0;

  useLayoutEffect(() => {
    if (!hasToasts) return;
    // A modal can open or close while an existing toast is still visible.
    const syncHost = () => {
      const dialogs = document.querySelectorAll<HTMLDialogElement>('dialog.hms-modal-backdrop[open]');
      setToastHost(dialogs[dialogs.length - 1] ?? document.body);
    };
    syncHost();
    const observer = new MutationObserver(syncHost);
    observer.observe(document.body, { childList: true, subtree: true, attributes: true, attributeFilter: ['open'] });
    return () => observer.disconnect();
  }, [hasToasts]);
  const [notifications, setNotifications] = useState<SystemNotification[]>(INITIAL_NOTIFICATIONS);

  const dismissToast = useCallback((id: string) => {
    setToasts((prev) => prev.filter((t) => t.id !== id));
  }, []);

  const notify = useCallback(
    ({
      title,
      message,
      type = 'info',
      duration = 4000,
      addToCenter = false,
      link,
    }: {
      title?: string;
      message: string;
      type?: NotificationType;
      duration?: number;
      addToCenter?: boolean;
      link?: string;
    }) => {
      const id = `toast-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
      setToasts((prev) => [...prev.slice(-3), { id, title, message, type, duration }]);

      if (addToCenter) {
        setNotifications((prev) => [
          {
            id: `notif-${Date.now()}`,
            title: title || (type === 'success' ? 'Thao tác thành công' : type === 'error' ? 'Cảnh báo lỗi' : 'Thông báo mới'),
            description: message,
            type,
            timeLabel: 'Vừa xong',
            read: false,
            link,
          },
          ...prev,
        ]);
      }

      if (duration > 0) {
        window.setTimeout(() => {
          setToasts((prev) => prev.filter((t) => t.id !== id));
        }, duration);
      }
    },
    []
  );

  const markAsRead = useCallback((id: string) => {
    setNotifications((prev) => prev.map((n) => (n.id === id ? { ...n, read: true } : n)));
  }, []);

  const markAllAsRead = useCallback(() => {
    setNotifications((prev) => prev.map((n) => ({ ...n, read: true })));
  }, []);

  const clearRead = useCallback(() => {
    setNotifications((prev) => prev.filter((n) => !n.read));
  }, []);

  const unreadCount = notifications.filter((n) => !n.read).length;

  const getToastTheme = (type: NotificationType) => {
    switch (type) {
      case 'success':
        return { accent: '#15803d', bg: '#f3fbf6', border: '#bbf7d0', titleColor: '#14532d' };
      case 'error':
        return { accent: '#ba1a1a', bg: '#fef5f5', border: '#fecaca', titleColor: '#7f1d1d' };
      case 'warning':
        return { accent: '#b45309', bg: '#fffaf0', border: '#fde68a', titleColor: '#78350f' };
      default:
        return { accent: '#95785c', bg: '#fdfbf7', border: '#e5dccf', titleColor: '#482e24' };
    }
  };

  return (
    <NotificationContext.Provider
      value={{ notify, notifications, unreadCount, markAsRead, markAllAsRead, clearRead }}
    >
      {children}

      {/* Floating Royal Luxury Toast Stack */}
      {hasToasts && createPortal(
      <div
        className="no-print"
        aria-live="polite"
        style={{
          position: 'fixed',
          bottom: '22px',
          right: '24px',
          zIndex: 2000,
          display: 'flex',
          flexDirection: 'column',
          gap: '10px',
          maxWidth: '380px',
          width: 'calc(100vw - 48px)',
          pointerEvents: 'none',
        }}
      >
        {toasts.map((toast) => {
          const theme = getToastTheme(toast.type);
          return (
            <div
              key={toast.id}
              style={{
                pointerEvents: 'auto',
                backgroundColor: theme.bg,
                border: `1px solid ${theme.border}`,
                borderLeft: `4px solid ${theme.accent}`,
                borderRadius: '12px',
                padding: '12px 14px',
                boxShadow: '0 12px 28px rgba(48, 25, 16, 0.16)',
                display: 'flex',
                alignItems: 'flex-start',
                gap: '10px',
                animation: 'hmsToastIn 0.25s cubic-bezier(0.16, 1, 0.3, 1) both',
                position: 'relative',
                overflow: 'hidden',
              }}
            >
              <div
                style={{
                  width: '22px',
                  height: '22px',
                  borderRadius: '50%',
                  backgroundColor: theme.accent,
                  color: '#ffffff',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  fontSize: '12px',
                  fontWeight: 700,
                  flexShrink: 0,
                  marginTop: '1px',
                }}
              >
                {toast.type === 'success' ? '✓' : toast.type === 'error' ? '!' : toast.type === 'warning' ? '!' : 'i'}
              </div>

              <div style={{ flex: 1 }}>
                {toast.title && (
                  <div style={{ fontSize: '13px', fontWeight: 700, color: theme.titleColor, marginBottom: '2px' }}>
                    {toast.title}
                  </div>
                )}
                <div style={{ fontSize: '12.5px', color: '#482e24', lineHeight: 1.45 }}>
                  {toast.message}
                </div>
              </div>

              <button
                type="button"
                onClick={() => dismissToast(toast.id)}
                aria-label="Đóng thông báo"
                style={{
                  background: 'none',
                  border: 'none',
                  color: '#8c7a6b',
                  cursor: 'pointer',
                  fontSize: '16px',
                  lineHeight: 1,
                  padding: '2px 4px',
                }}
              >
                ×
              </button>

              {toast.duration && toast.duration > 0 && (
                <div
                  style={{
                    position: 'absolute',
                    bottom: 0,
                    left: 0,
                    height: '2.5px',
                    backgroundColor: theme.accent,
                    opacity: 0.45,
                    animation: `hmsToastProgress ${toast.duration}ms linear forwards`,
                  }}
                />
              )}
            </div>
          );
        })}
      </div>, toastHost)}
    </NotificationContext.Provider>
  );
};

export const useNotification = (): NotificationContextValue => {
  const ctx = useContext(NotificationContext);
  if (!ctx) {
    throw new Error('useNotification must be used inside NotificationProvider');
  }
  return ctx;
};
