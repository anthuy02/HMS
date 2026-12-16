import React, { useEffect, useId, useRef } from 'react';
import { createPortal } from 'react-dom';

export interface ModalProps {
  isOpen: boolean;
  onClose: () => void;
  title: string;
  subtitle?: string;
  badge?: string;
  maxWidth?: string;
  footer?: React.ReactNode;
  children: React.ReactNode;
  closeOnBackdrop?: boolean;
}

/**
 * Modal dùng chung đồng bộ theo thiết kế Figma (node 9-314 / SCR-RES-02).
 */
export const Modal: React.FC<ModalProps> = ({
  isOpen,
  onClose,
  title,
  subtitle,
  badge,
  maxWidth = '640px',
  footer,
  children,
  closeOnBackdrop = true,
}) => {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const subtitleId = useId();

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!isOpen || !dialog) return;
    const opener = document.activeElement;
    dialog.showModal();
    return () => {
      if (dialog.open) dialog.close();
      if (opener instanceof HTMLElement && opener.isConnected) opener.focus();
    };
  }, [isOpen]);

  if (!isOpen) return null;

  return createPortal(
    <dialog
      ref={dialogRef}
      aria-labelledby={titleId}
      aria-describedby={subtitle ? subtitleId : undefined}
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
      className="hms-modal-backdrop"
      onKeyDown={(event) => {
        if (event.key !== 'Tab' || event.defaultPrevented) return;
        const elements = Array.from(event.currentTarget.querySelectorAll<HTMLElement>(
          'button, a[href], input, select, textarea, [tabindex]',
        )).filter((element) => element.tabIndex >= 0 && !element.matches(':disabled') && element.getClientRects().length > 0);
        const first = elements[0];
        const last = elements[elements.length - 1];
        if (event.shiftKey && document.activeElement === first && last) {
          event.preventDefault();
          last.focus();
        } else if (!event.shiftKey && document.activeElement === last && first) {
          event.preventDefault();
          first.focus();
        }
      }}
      onClick={() => {
        if (closeOnBackdrop) onClose();
      }}
      style={{
        position: 'fixed',
        inset: 0,
        margin: 0,
        border: 0,
        width: '100%',
        height: '100%',
        maxWidth: 'none',
        maxHeight: 'none',
        backgroundColor: 'rgba(48, 25, 16, 0.48)',
        backdropFilter: 'blur(3px)',
        alignItems: 'center',
        justifyContent: 'center',
        zIndex: 1000,
        padding: '18px',
      }}
    >
      <div
        className="hms-modal-panel"
        onClick={(e) => e.stopPropagation()}
        style={{
          backgroundColor: '#fdfbf7',
          borderRadius: '16px',
          width: '100%',
          maxWidth,
          maxHeight: '92vh',
          display: 'flex',
          flexDirection: 'column',
          boxShadow: '0 24px 48px rgba(48, 25, 16, 0.24)',
          border: '1px solid #e5dccf',
          overflow: 'hidden',
        }}
      >
        {/* Header matching Figma 02/Popup Thêm đặt phòng */}
        <div
          style={{
            padding: '20px 24px 16px',
            borderBottom: '1px solid #ede5d8',
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'flex-start',
            gap: '12px',
            backgroundColor: '#fdfbf7',
          }}
        >
          <div>
            <div style={{ display: 'flex', alignItems: 'center', gap: '10px', flexWrap: 'wrap' }}>
              <h3
                id={titleId}
                style={{
                  fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
                  fontSize: '21px',
                  fontWeight: 700,
                  color: '#362118',
                  margin: 0,
                  lineHeight: 1.2,
                }}
              >
                {title}
              </h3>
              {badge && (
                <span
                  style={{
                    fontFamily: '"Inter", "Nimbus Sans", -apple-system, BlinkMacSystemFont, sans-serif',
                    fontSize: '11px',
                    fontWeight: 700,
                    color: '#6d5b52',
                    backgroundColor: '#f1ebe1',
                    border: '1px solid #e3d8c7',
                    padding: '2px 8px',
                    borderRadius: '6px',
                    letterSpacing: '0.3px',
                  }}
                >
                  {badge}
                </span>
              )}
            </div>
            {subtitle && (
              <p
                id={subtitleId}
                style={{
                  fontSize: '12.5px',
                  color: '#786c65',
                  margin: '5px 0 0',
                  lineHeight: 1.4,
                }}
              >
                {subtitle}
              </p>
            )}
          </div>

          <button
            type="button"
            onClick={onClose}
            aria-label="Đóng hộp thoại"
            style={{
              width: '32px',
              height: '32px',
              borderRadius: '8px',
              border: 'none',
              backgroundColor: 'transparent',
              color: '#786c65',
              display: 'inline-flex',
              alignItems: 'center',
              justifyContent: 'center',
              cursor: 'pointer',
              flexShrink: 0,
              transition: 'background-color 0.15s ease, color 0.15s ease',
            }}
            onMouseEnter={(e) => {
              e.currentTarget.style.backgroundColor = '#efe7da';
              e.currentTarget.style.color = '#362118';
            }}
            onMouseLeave={(e) => {
              e.currentTarget.style.backgroundColor = 'transparent';
              e.currentTarget.style.color = '#786c65';
            }}
          >
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round">
              <line x1="18" y1="6" x2="6" y2="18" />
              <line x1="6" y1="6" x2="18" y2="18" />
            </svg>
          </button>
        </div>

        {/* Scrollable Body */}
        <div
          style={{
            padding: '18px 24px 22px',
            overflowY: 'auto',
            flex: 1,
            display: 'flex',
            flexDirection: 'column',
            gap: '14px',
          }}
        >
          {children}
        </div>

        {/* Optional Footer */}
        {footer && (
          <div
            style={{
              padding: '14px 24px',
              borderTop: '1px solid #ede5d8',
              backgroundColor: '#faf6ef',
              display: 'flex',
              justifyContent: 'flex-end',
              flexWrap: 'wrap',
              alignItems: 'center',
              gap: '10px',
            }}
          >
            {footer}
          </div>
        )}
      </div>
    </dialog>,
    document.body
  );
};

interface ModalSectionProps {
  title?: string;
  icon?: React.ReactNode;
  rightLabel?: string;
  children: React.ReactNode;
  style?: React.CSSProperties;
}

/**
 * Khối nhóm nội dung bên trong Modal (theo khung kem ấm #f7f2e9 của Figma node 9-314).
 */
export const ModalSection: React.FC<ModalSectionProps> = ({
  title,
  icon,
  rightLabel,
  children,
  style,
}) => {
  return (
    <div
      style={{
        backgroundColor: '#f7f2e9',
        border: '1px solid #eadfd0',
        borderRadius: '12px',
        padding: '14px 16px',
        ...style,
      }}
    >
      {(title || rightLabel) && (
        <div
          style={{
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
            marginBottom: '12px',
          }}
        >
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: '7px',
              fontSize: '11.5px',
              fontWeight: 700,
              color: '#5c4638',
              letterSpacing: '0.5px',
              textTransform: 'uppercase',
            }}
          >
            {icon}
            <span>{title}</span>
          </div>
          {rightLabel && (
            <span
              style={{
                fontSize: '11.5px',
                fontWeight: 600,
                color: '#8c7a6b',
              }}
            >
              {rightLabel}
            </span>
          )}
        </div>
      )}
      {children}
    </div>
  );
};
