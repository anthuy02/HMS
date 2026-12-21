import React, { useState, useRef, useEffect, useId } from 'react';
import { createPortal } from 'react-dom';

export const fieldLabelStyle: React.CSSProperties = {
  display: 'block',
  fontSize: '12px',
  fontWeight: 600,
  color: '#482e24',
  marginBottom: '5px',
};

export const baseInputStyle: React.CSSProperties = {
  width: '100%',
  padding: '9px 12px',
  borderRadius: '8px',
  border: '1px solid #dfd5c5',
  backgroundColor: '#ffffff',
  fontSize: '13.5px',
  color: '#362118',
  outline: 'none',
  boxSizing: 'border-box',
  transition: 'border-color 0.15s ease, box-shadow 0.15s ease',
};

interface LuxuryInputProps extends React.InputHTMLAttributes<HTMLInputElement> {
  label?: string;
  requiredMark?: boolean;
  containerStyle?: React.CSSProperties;
}

export const LuxuryInput: React.FC<LuxuryInputProps> = ({
  label,
  requiredMark,
  containerStyle,
  style,
  onFocus,
  onBlur,
  ...rest
}) => {
  return (
    <div style={containerStyle}>
      {label && (
        <label htmlFor={rest.id} style={fieldLabelStyle}>
          {label} {requiredMark && <span style={{ color: '#ba1a1a' }}>*</span>}
        </label>
      )}
      <input
        {...rest}
        style={{
          ...baseInputStyle,
          ...style,
        }}
        onFocus={(e) => {
          e.currentTarget.style.borderColor = '#95785c';
          e.currentTarget.style.boxShadow = '0 0 0 3px rgba(149, 120, 92, 0.14)';
          onFocus?.(e);
        }}
        onBlur={(e) => {
          e.currentTarget.style.borderColor = '#dfd5c5';
          e.currentTarget.style.boxShadow = 'none';
          onBlur?.(e);
        }}
      />
    </div>
  );
};

export interface SelectOption {
  value: string;
  label: string;
}

interface LuxurySelectProps extends React.SelectHTMLAttributes<HTMLSelectElement> {
  label?: string;
  placeholder?: string;
  requiredMark?: boolean;
  options?: SelectOption[];
  variant?: 'default' | 'filter';
  containerStyle?: React.CSSProperties;
}

/**
 * Combobox / Select tùy biến đồng bộ chuẩn Royal Luxury (không dùng menu mặc định của trình duyệt).
 */
export const LuxurySelect: React.FC<LuxurySelectProps> = ({
  label,
  requiredMark,
  options,
  variant = 'default',
  containerStyle,
  style,
  children,
  value,
  defaultValue,
  onChange,
  disabled,
  name,
  id,
  placeholder,
}) => {
  const isFilter = variant === 'filter';
  const [open, setOpen] = useState(false);
  const listboxId = useId();
  const [menuPos, setMenuPos] = useState({
    top: 0,
    left: 0,
    width: 200,
    maxHeight: 230,
    openUp: false,
  });
  const containerRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);

  // Support both `options` prop and `<option>` children cleanly
  const resolvedOptions: SelectOption[] = React.useMemo(() => {
    if (options && options.length > 0) return options;
    const list: SelectOption[] = [];
    React.Children.forEach(children, (child) => {
      if (React.isValidElement(child) && child.type === 'option') {
        const optVal = child.props.value !== undefined ? String(child.props.value) : String(child.props.children ?? '');
        const optLabel = typeof child.props.children === 'string'
          ? child.props.children
          : Array.isArray(child.props.children)
          ? child.props.children.join('')
          : String(child.props.children ?? optVal);
        list.push({ value: optVal, label: optLabel });
      }
    });
    return list;
  }, [options, children]);

  const currentVal = value !== undefined ? String(value) : defaultValue !== undefined ? String(defaultValue) : resolvedOptions[0]?.value || '';
  const selectedOption = resolvedOptions.find((o) => o.value === currentVal)
    ?? (placeholder ? undefined : resolvedOptions[0]);

  const updateMenuPosition = () => {
    if (!triggerRef.current) return;
    const rect = triggerRef.current.getBoundingClientRect();
    const gutter = 8;
    const width = Math.min(Math.max(rect.width, 160), window.innerWidth - gutter * 2);
    const spaceBelow = window.innerHeight - rect.bottom;
    const estimatedHeight = Math.min(240, resolvedOptions.length * 38 + 12);
    const openUp = spaceBelow < estimatedHeight && rect.top > spaceBelow;
    setMenuPos({
      top: openUp ? rect.top - 6 : rect.bottom + 6,
      left: Math.max(gutter, Math.min(rect.left, window.innerWidth - width - gutter)),
      width,
      maxHeight: Math.min(230, Math.max(0, (openUp ? rect.top : spaceBelow) - 6 - gutter)),
      openUp,
    });
  };

  useEffect(() => {
    if (!open) return;
    updateMenuPosition();
    const initialOption = menuRef.current?.querySelector<HTMLButtonElement>('[aria-selected="true"]')
      ?? menuRef.current?.querySelector<HTMLButtonElement>('[role="option"]');
    initialOption?.focus();

    const handleOutsideClick = (e: MouseEvent) => {
      const target = e.target as Node;
      if (
        containerRef.current &&
        !containerRef.current.contains(target) &&
        (!menuRef.current || !menuRef.current.contains(target))
      ) {
        setOpen(false);
      }
    };
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        setOpen(false);
        triggerRef.current?.focus();
      }
    };
    const handleScrollOrResize = () => updateMenuPosition();

    document.addEventListener('mousedown', handleOutsideClick);
    window.addEventListener('keydown', handleKey);
    window.addEventListener('resize', handleScrollOrResize);
    window.addEventListener('scroll', handleScrollOrResize, true);
    return () => {
      document.removeEventListener('mousedown', handleOutsideClick);
      window.removeEventListener('keydown', handleKey);
      window.removeEventListener('resize', handleScrollOrResize);
      window.removeEventListener('scroll', handleScrollOrResize, true);
    };
  }, [open, resolvedOptions.length]);

  const handleSelectOption = (nextValue: string) => {
    setOpen(false);
    triggerRef.current?.focus();
    if (onChange) {
      const syntheticEvent = {
        target: { value: nextValue, name: name || '' },
        currentTarget: { value: nextValue, name: name || '' },
      } as React.ChangeEvent<HTMLSelectElement>;
      onChange(syntheticEvent);
    }
  };

  const handleOptionKeyDown = (event: React.KeyboardEvent<HTMLDivElement>) => {
    if (event.key === 'Tab') {
      setOpen(false);
      triggerRef.current?.focus();
      return;
    }
    const options = Array.from(event.currentTarget.querySelectorAll<HTMLButtonElement>('[role="option"]'));
    const index = options.findIndex((option) => option === document.activeElement);
    let next: number;
    switch (event.key) {
      case 'ArrowDown':
        next = (index + 1) % options.length;
        break;
      case 'ArrowUp':
        next = (index + options.length - 1) % options.length;
        break;
      case 'Home':
        next = 0;
        break;
      case 'End':
        next = options.length - 1;
        break;
      default:
        return;
    }
    event.preventDefault();
    options[next]?.focus();
  };

  return (
    <div ref={containerRef} style={{ position: 'relative', ...containerStyle }}>
      {label && (
        <label htmlFor={id} style={fieldLabelStyle}>
          {label} {requiredMark && <span style={{ color: '#ba1a1a' }}>*</span>}
        </label>
      )}
      <button
        ref={triggerRef}
        id={id}
        type="button"
        disabled={disabled}
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-controls={open ? listboxId : undefined}
        onKeyDown={(event) => {
          if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return;
          event.preventDefault();
          if (!open) {
            updateMenuPosition();
            setOpen(true);
          }
        }}
        onClick={() => {
          if (!disabled) {
            if (!open) updateMenuPosition();
            setOpen((prev) => !prev);
          }
        }}
        style={{
          width: '100%',
          padding: isFilter ? '9px 34px 9px 14px' : '9px 34px 9px 12px',
          borderRadius: '8px',
          border: open
            ? '1px solid #95785c'
            : isFilter
            ? '1px solid #e6dfd3'
            : '1px solid #dfd5c5',
          backgroundColor: disabled ? '#f3eee8' : isFilter ? '#faf7f2' : '#ffffff',
          boxShadow: open ? '0 0 0 3px rgba(149, 120, 92, 0.14)' : 'none',
          fontSize: '13.5px',
          fontWeight: isFilter ? 500 : 400,
          color: disabled ? '#8c7a6b' : '#362118',
          textAlign: 'left',
          cursor: disabled ? 'not-allowed' : 'pointer',
          boxSizing: 'border-box',
          position: 'relative',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          whiteSpace: 'nowrap',
          overflow: 'hidden',
          textOverflow: 'ellipsis',
          transition: 'border-color 0.15s ease, box-shadow 0.15s ease',
          ...style,
        }}
      >
        <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap', display: 'block', width: '100%' }}>
          {selectedOption?.label || placeholder || '-- Chọn --'}
        </span>
        <svg
          width="14"
          height="14"
          viewBox="0 0 24 24"
          fill="none"
          stroke="#73675e"
          strokeWidth="2.2"
          strokeLinecap="round"
          strokeLinejoin="round"
          style={{
            position: 'absolute',
            right: '11px',
            top: '50%',
            transform: `translateY(-50%) rotate(${open ? '180deg' : '0deg'})`,
            transition: 'transform 0.18s ease',
            pointerEvents: 'none',
          }}
        >
          <polyline points="6 9 12 15 18 9" />
        </svg>
      </button>

      {open &&
        createPortal(
          <div
            ref={menuRef}
            id={listboxId}
            role="listbox"
            aria-label={label || placeholder || 'Danh sách lựa chọn'}
            onKeyDown={handleOptionKeyDown}
            className="hms-fade-in"
            style={{
              position: 'fixed',
              top: `${menuPos.top}px`,
              left: `${menuPos.left}px`,
              width: `${menuPos.width}px`,
              transform: menuPos.openUp ? 'translateY(-100%)' : 'none',
              backgroundColor: '#ffffff',
              border: '1px solid #e2d7c6',
              borderRadius: '10px',
              boxShadow: '0 14px 32px rgba(48, 25, 16, 0.15)',
              padding: '5px',
              zIndex: 2500,
              maxHeight: `${menuPos.maxHeight}px`,
              overflowY: 'auto',
            }}
          >
            {resolvedOptions.map((opt) => {
              const isSelected = opt.value === currentVal;
              return (
                <button
                  key={opt.value}
                  type="button"
                  role="option"
                  tabIndex={-1}
                  aria-selected={isSelected}
                  onClick={() => handleSelectOption(opt.value)}
                  style={{
                    width: '100%',
                    padding: '8px 10px',
                    border: 'none',
                    borderRadius: '7px',
                    backgroundColor: isSelected ? '#f5efe6' : 'transparent',
                    color: isSelected ? '#482e24' : '#362118',
                    fontSize: '13px',
                    fontWeight: isSelected ? 600 : 400,
                    textAlign: 'left',
                    cursor: 'pointer',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    gap: '8px',
                    transition: 'background-color 0.12s ease',
                  }}
                  onMouseEnter={(e) => {
                    if (!isSelected) e.currentTarget.style.backgroundColor = '#faf7f2';
                  }}
                  onMouseLeave={(e) => {
                    if (!isSelected) e.currentTarget.style.backgroundColor = 'transparent';
                  }}
                >
                  <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                    {opt.label}
                  </span>
                  {isSelected && (
                    <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="#482e24" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" style={{ flexShrink: 0 }}>
                      <polyline points="20 6 9 17 4 12" />
                    </svg>
                  )}
                </button>
              );
            })}
          </div>,
          triggerRef.current?.closest('dialog[open]') ?? document.body
        )}
    </div>
  );
};

interface SearchInputProps {
  value: string;
  onChange: (val: string) => void;
  placeholder?: string;
  style?: React.CSSProperties;
}

export const SearchInput: React.FC<SearchInputProps> = ({
  value,
  onChange,
  placeholder = 'Tìm kiếm...',
  style,
}) => {
  return (
    <div style={{ position: 'relative', flex: '1 1 260px', minWidth: '220px', ...style }}>
      <svg
        width="16"
        height="16"
        viewBox="0 0 24 24"
        fill="none"
        stroke="#95785c"
        strokeWidth="2"
        strokeLinecap="round"
        strokeLinejoin="round"
        style={{
          position: 'absolute',
          left: '13px',
          top: '50%',
          transform: 'translateY(-50%)',
          pointerEvents: 'none',
        }}
      >
        <circle cx="11" cy="11" r="8" />
        <line x1="21" y1="21" x2="16.65" y2="16.65" />
      </svg>
      <input
        type="text"
        value={value}
        onChange={(e) => onChange(e.target.value)}
        placeholder={placeholder}
        style={{
          width: '100%',
          padding: '9.5px 34px 9.5px 38px',
          backgroundColor: '#faf7f2',
          border: '1px solid #e6dfd3',
          borderRadius: '8px',
          fontSize: '13.5px',
          color: '#362118',
          outline: 'none',
          boxSizing: 'border-box',
          transition: 'border-color 0.15s ease, box-shadow 0.15s ease, background-color 0.15s ease',
        }}
        onFocus={(e) => {
          e.currentTarget.style.borderColor = '#95785c';
          e.currentTarget.style.backgroundColor = '#ffffff';
          e.currentTarget.style.boxShadow = '0 0 0 3px rgba(149, 120, 92, 0.12)';
        }}
        onBlur={(e) => {
          e.currentTarget.style.borderColor = '#e6dfd3';
          e.currentTarget.style.backgroundColor = '#faf7f2';
          e.currentTarget.style.boxShadow = 'none';
        }}
      />
      {value && (
        <button
          type="button"
          onClick={() => onChange('')}
          aria-label="Xóa từ khóa tìm kiếm"
          style={{
            position: 'absolute',
            right: '10px',
            top: '50%',
            transform: 'translateY(-50%)',
            background: '#e8dfd2',
            border: 'none',
            borderRadius: '50%',
            width: '18px',
            height: '18px',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            fontSize: '11px',
            color: '#482e24',
            cursor: 'pointer',
          }}
        >
          ×
        </button>
      )}
    </div>
  );
};

interface QuantityStepperProps {
  label: string;
  value: number;
  min?: number;
  max?: number;
  requiredMark?: boolean;
  onChange: (val: number) => void;
}

/**
 * Bộ chọn số lượng `- [ value ] +` theo thiết kế Figma CreateReservationModal.
 */
export const QuantityStepper: React.FC<QuantityStepperProps> = ({
  label,
  value,
  min = 0,
  max = 99,
  requiredMark,
  onChange,
}) => {
  return (
    <div>
      <label style={{ ...fieldLabelStyle, fontSize: '11.5px', color: '#6d5b52' }}>
        {label} {requiredMark && <span style={{ color: '#ba1a1a' }}>*</span>}
      </label>
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          backgroundColor: '#ffffff',
          border: '1px solid #dfd5c5',
          borderRadius: '8px',
          height: '38px',
          overflow: 'hidden',
        }}
      >
        <button
          type="button"
          onClick={() => onChange(Math.max(min, value - 1))}
          disabled={value <= min}
          style={{
            width: '34px',
            height: '100%',
            border: 'none',
            backgroundColor: value <= min ? '#faf7f2' : '#f5efe6',
            color: value <= min ? '#c2b6a9' : '#482e24',
            fontWeight: 700,
            fontSize: '15px',
            cursor: value <= min ? 'not-allowed' : 'pointer',
            transition: 'background-color 0.12s ease',
          }}
        >
          -
        </button>
        <span
          style={{
            fontSize: '13.5px',
            fontWeight: 700,
            color: '#362118',
            minWidth: '28px',
            textAlign: 'center',
          }}
        >
          {value}
        </span>
        <button
          type="button"
          onClick={() => onChange(Math.min(max, value + 1))}
          disabled={value >= max}
          style={{
            width: '34px',
            height: '100%',
            border: 'none',
            backgroundColor: value >= max ? '#faf7f2' : '#f5efe6',
            color: value >= max ? '#c2b6a9' : '#482e24',
            fontWeight: 700,
            fontSize: '15px',
            cursor: value >= max ? 'not-allowed' : 'pointer',
            transition: 'background-color 0.12s ease',
          }}
        >
          +
        </button>
      </div>
    </div>
  );
};

interface PaginationProps {
  currentPage: number;
  totalItems: number;
  pageSize: number;
  itemLabel?: string;
  onPageChange: (page: number) => void;
}

/**
 * Thanh phân trang thống nhất cho mọi bảng dữ liệu.
 */
export const Pagination: React.FC<PaginationProps> = ({
  currentPage,
  totalItems,
  pageSize,
  itemLabel = 'bản ghi',
  onPageChange,
}) => {
  const totalPages = Math.max(1, Math.ceil(totalItems / pageSize));
  const safePage = Math.min(Math.max(1, currentPage), totalPages);
  const startItem = totalItems === 0 ? 0 : (safePage - 1) * pageSize + 1;
  const endItem = Math.min(safePage * pageSize, totalItems);

  return (
    <div
      style={{
        padding: '14px 20px',
        backgroundColor: '#ffffff',
        borderTop: '1px solid #ede8de',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'space-between',
        flexWrap: 'wrap',
        gap: '12px',
      }}
    >
      <span style={{ fontSize: '12.5px', color: '#73675e' }}>
        Hiển thị <b>{startItem} - {endItem}</b> trong <b>{totalItems}</b> {itemLabel}
      </span>

      <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
        <button
          type="button"
          onClick={() => onPageChange(Math.max(1, safePage - 1))}
          disabled={safePage === 1}
          style={{
            padding: '0 10px',
            height: '32px',
            borderRadius: '6px',
            border: '1px solid #e6dfd3',
            backgroundColor: '#faf7f2',
            color: '#482e24',
            fontSize: '12.5px',
            fontWeight: 600,
            cursor: safePage === 1 ? 'not-allowed' : 'pointer',
            opacity: safePage === 1 ? 0.45 : 1,
          }}
        >
          &lt;
        </button>

        {Array.from({ length: totalPages }, (_, i) => i + 1).map((pageNum) => {
          const isActive = safePage === pageNum;
          return (
            <button
              key={pageNum}
              type="button"
              onClick={() => onPageChange(pageNum)}
              style={{
                width: '32px',
                height: '32px',
                borderRadius: '6px',
                border: isActive ? 'none' : '1px solid #e6dfd3',
                backgroundColor: isActive ? '#482e24' : '#faf7f2',
                color: isActive ? '#ffffff' : '#482e24',
                fontSize: '12.5px',
                fontWeight: isActive ? 700 : 500,
                cursor: 'pointer',
                transition: 'all 0.15s ease',
              }}
            >
              {pageNum}
            </button>
          );
        })}

        <button
          type="button"
          onClick={() => onPageChange(Math.min(totalPages, safePage + 1))}
          disabled={safePage === totalPages}
          style={{
            padding: '0 10px',
            height: '32px',
            borderRadius: '6px',
            border: '1px solid #e6dfd3',
            backgroundColor: '#faf7f2',
            color: '#482e24',
            fontSize: '12.5px',
            fontWeight: 600,
            cursor: safePage === totalPages ? 'not-allowed' : 'pointer',
            opacity: safePage === totalPages ? 0.45 : 1,
          }}
        >
          &gt;
        </button>
      </div>
    </div>
  );
};
