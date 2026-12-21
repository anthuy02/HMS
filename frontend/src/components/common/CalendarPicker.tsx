import React, { useEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { Calendar as CalendarIcon, ChevronLeft, ChevronRight } from 'lucide-react';
import { fieldLabelStyle } from './FormControls';
import { businessDateISO } from '../../utils/businessDate';

// ─────────────────────────────────────────────────────────────
// Safe Local Date Helpers (ISO YYYY-MM-DD <-> dd/mm/yyyy)
// ─────────────────────────────────────────────────────────────

const WEEKDAYS_VN = ['T2', 'T3', 'T4', 'T5', 'T6', 'T7', 'CN'];
const MONTHS_VN = [
  'Tháng 1',
  'Tháng 2',
  'Tháng 3',
  'Tháng 4',
  'Tháng 5',
  'Tháng 6',
  'Tháng 7',
  'Tháng 8',
  'Tháng 9',
  'Tháng 10',
  'Tháng 11',
  'Tháng 12',
];

function parseIsoDate(iso?: string): { year: number; month: number; day: number } | null {
  if (!iso || !/^\d{4}-\d{2}-\d{2}$/.test(iso)) return null;
  const [y, m, d] = iso.split('-').map(Number);
  if (!y || m < 1 || m > 12 || d < 1 || d > 31) return null;
  return { year: y, month: m, day: d };
}

function toIsoDate(year: number, month: number, day: number): string {
  const mm = String(month).padStart(2, '0');
  const dd = String(day).padStart(2, '0');
  return `${year}-${mm}-${dd}`;
}

export function formatIsoToDisplayVN(iso?: string): string {
  const parsed = parseIsoDate(iso);
  if (!parsed) return '';
  return `${String(parsed.day).padStart(2, '0')}/${String(parsed.month).padStart(2, '0')}/${parsed.year}`;
}

function getDaysInMonth(year: number, month: number): number {
  return new Date(year, month, 0).getDate();
}

// Monday = 0 ... Sunday = 6
function getFirstDayOffsetMonday(year: number, month: number): number {
  const jsDay = new Date(year, month - 1, 1).getDay();
  return (jsDay + 6) % 7;
}

interface DayCell {
  iso: string;
  day: number;
  inCurrentMonth: boolean;
  disabled: boolean;
}

function buildCalendarGrid(
  viewYear: number,
  viewMonth: number,
  min?: string,
  max?: string
): DayCell[] {
  const daysInCurr = getDaysInMonth(viewYear, viewMonth);
  const offset = getFirstDayOffsetMonday(viewYear, viewMonth);

  const prevMonth = viewMonth === 1 ? 12 : viewMonth - 1;
  const prevYear = viewMonth === 1 ? viewYear - 1 : viewYear;
  const daysInPrev = getDaysInMonth(prevYear, prevMonth);

  const nextMonth = viewMonth === 12 ? 1 : viewMonth + 1;
  const nextYear = viewMonth === 12 ? viewYear + 1 : viewYear;

  const cells: DayCell[] = [];

  for (let i = offset - 1; i >= 0; i--) {
    const day = daysInPrev - i;
    const iso = toIsoDate(prevYear, prevMonth, day);
    cells.push({
      iso,
      day,
      inCurrentMonth: false,
      disabled: Boolean((min && iso < min) || (max && iso > max)),
    });
  }

  for (let d = 1; d <= daysInCurr; d++) {
    const iso = toIsoDate(viewYear, viewMonth, d);
    cells.push({
      iso,
      day: d,
      inCurrentMonth: true,
      disabled: Boolean((min && iso < min) || (max && iso > max)),
    });
  }

  const remaining = cells.length <= 35 ? 35 - cells.length : 42 - cells.length;
  for (let d = 1; d <= remaining; d++) {
    const iso = toIsoDate(nextYear, nextMonth, d);
    cells.push({
      iso,
      day: d,
      inCurrentMonth: false,
      disabled: Boolean((min && iso < min) || (max && iso > max)),
    });
  }

  return cells;
}

// ─────────────────────────────────────────────────────────────
// Shared Royal Luxury Calendar Panel (used by Date & Range)
// ─────────────────────────────────────────────────────────────

interface RangePreset {
  label: string;
  startDate: string;
  endDate: string;
}

interface CalendarPanelProps {
  mode: 'single' | 'range';
  todayDate?: string;
  selectedDate?: string;
  rangeStart?: string;
  rangeEnd?: string;
  min?: string;
  max?: string;
  allowClear?: boolean;
  presets?: RangePreset[];
  onSelectSingle?: (iso: string) => void;
  onSelectRange?: (start: string, end: string) => void;
  onClear?: () => void;
  onClose: () => void;
}

const CalendarPanel: React.FC<CalendarPanelProps> = ({
  mode,
  todayDate,
  selectedDate,
  rangeStart,
  rangeEnd,
  min,
  max,
  allowClear = false,
  presets,
  onSelectSingle,
  onSelectRange,
  onClear,
  onClose,
}) => {
  const todayIso = useMemo(() => todayDate ?? businessDateISO(), [todayDate]);
  const initialRefIso = selectedDate || rangeStart || todayIso;
  const initialParsed = parseIsoDate(initialRefIso) || parseIsoDate(todayIso)!;

  const [viewYear, setViewYear] = useState(initialParsed.year);
  const [viewMonth, setViewMonth] = useState(initialParsed.month);
  const [viewMode, setViewMode] = useState<'days' | 'months'>('days');

  // For range selection: first click sets draftStart, second click finishes
  const [draftStart, setDraftStart] = useState<string>(rangeStart || '');
  const [draftEnd, setDraftEnd] = useState<string>(rangeEnd || '');
  const [hoverIso, setHoverIso] = useState<string>('');
  const [pickingEnd, setPickingEnd] = useState<boolean>(false);

  useEffect(() => {
    setDraftStart(rangeStart || '');
    setDraftEnd(rangeEnd || '');
    setPickingEnd(false);
  }, [rangeStart, rangeEnd]);

  const todayDisabled = Boolean((min && todayIso < min) || (max && todayIso > max));

  const cells = useMemo(
    () => buildCalendarGrid(viewYear, viewMonth, min, max),
    [viewYear, viewMonth, min, max]
  );

  const goPrevMonth = () => {
    if (viewMode === 'months') {
      setViewYear((y) => y - 1);
      return;
    }
    if (viewMonth === 1) {
      setViewMonth(12);
      setViewYear((y) => y - 1);
    } else {
      setViewMonth((m) => m - 1);
    }
  };

  const goNextMonth = () => {
    if (viewMode === 'months') {
      setViewYear((y) => y + 1);
      return;
    }
    if (viewMonth === 12) {
      setViewMonth(1);
      setViewYear((y) => y + 1);
    } else {
      setViewMonth((m) => m + 1);
    }
  };

  const handleDayClick = (iso: string) => {
    if (mode === 'single') {
      onSelectSingle?.(iso);
      onClose();
      return;
    }

    // Range mode
    if (!pickingEnd) {
      setDraftStart(iso);
      setDraftEnd('');
      setPickingEnd(true);
    } else {
      const finalStart = iso < draftStart ? iso : draftStart;
      const finalEnd = iso < draftStart ? draftStart : iso;
      setDraftStart(finalStart);
      setDraftEnd(finalEnd);
      setPickingEnd(false);
      onSelectRange?.(finalStart, finalEnd);
      onClose();
    }
  };

  const previewEnd = pickingEnd && hoverIso ? hoverIso : draftEnd;
  const normalizedStart =
    draftStart && previewEnd && previewEnd < draftStart ? previewEnd : draftStart;
  const normalizedEnd =
    draftStart && previewEnd && previewEnd < draftStart ? draftStart : previewEnd;

  return (
    <div style={{ width: '296px', maxWidth: '100%', userSelect: 'none' }}>
      {/* Optional quick presets in range mode */}
      {mode === 'range' && presets && presets.length > 0 && (
        <div
          style={{
            display: 'flex',
            flexWrap: 'wrap',
            gap: '6px',
            paddingBottom: '10px',
            marginBottom: '10px',
            borderBottom: '1px solid #efe7da',
          }}
        >
          {presets.map((p) => {
            const active = rangeStart === p.startDate && rangeEnd === p.endDate;
            return (
              <button
                key={p.label}
                type="button"
                onClick={() => {
                  onSelectRange?.(p.startDate, p.endDate);
                  onClose();
                }}
                style={{
                  padding: '4px 10px',
                  borderRadius: '999px',
                  border: active ? '1px solid #482e24' : '1px solid #e4dac9',
                  backgroundColor: active ? '#482e24' : '#faf7f2',
                  color: active ? '#faf7f2' : '#5c4638',
                  fontSize: '11.5px',
                  fontWeight: 600,
                  cursor: 'pointer',
                  transition: 'all 0.14s ease',
                }}
              >
                {p.label}
              </button>
            );
          })}
        </div>
      )}

      {/* Calendar Header: Prev / Month-Year / Next */}
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          marginBottom: '10px',
        }}
      >
        <button
          type="button"
          onClick={goPrevMonth}
          aria-label="Tháng trước"
          style={{
            width: '30px',
            height: '30px',
            borderRadius: '8px',
            border: '1px solid #ebe2d4',
            backgroundColor: '#faf7f2',
            color: '#482e24',
            display: 'inline-flex',
            alignItems: 'center',
            justifyContent: 'center',
            cursor: 'pointer',
            transition: 'background-color 0.15s ease',
          }}
          onMouseEnter={(e) => {
            e.currentTarget.style.backgroundColor = '#efe7da';
          }}
          onMouseLeave={(e) => {
            e.currentTarget.style.backgroundColor = '#faf7f2';
          }}
        >
          <ChevronLeft size={15} />
        </button>

        <button
          type="button"
          onClick={() => setViewMode((v) => (v === 'days' ? 'months' : 'days'))}
          style={{
            padding: '4px 12px',
            borderRadius: '8px',
            border: 'none',
            backgroundColor: viewMode === 'months' ? '#f5efe6' : 'transparent',
            color: '#362118',
            fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
            fontSize: '15.5px',
            fontWeight: 700,
            cursor: 'pointer',
            transition: 'background-color 0.15s ease',
          }}
          onMouseEnter={(e) => {
            e.currentTarget.style.backgroundColor = '#f5efe6';
          }}
          onMouseLeave={(e) => {
            if (viewMode === 'days') e.currentTarget.style.backgroundColor = 'transparent';
          }}
        >
          {viewMode === 'days' ? `${MONTHS_VN[viewMonth - 1]}, ${viewYear}` : `Năm ${viewYear}`}
        </button>

        <button
          type="button"
          onClick={goNextMonth}
          aria-label="Tháng sau"
          style={{
            width: '30px',
            height: '30px',
            borderRadius: '8px',
            border: '1px solid #ebe2d4',
            backgroundColor: '#faf7f2',
            color: '#482e24',
            display: 'inline-flex',
            alignItems: 'center',
            justifyContent: 'center',
            cursor: 'pointer',
            transition: 'background-color 0.15s ease',
          }}
          onMouseEnter={(e) => {
            e.currentTarget.style.backgroundColor = '#efe7da';
          }}
          onMouseLeave={(e) => {
            e.currentTarget.style.backgroundColor = '#faf7f2';
          }}
        >
          <ChevronRight size={15} />
        </button>
      </div>

      {viewMode === 'months' ? (
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(3, 1fr)',
            gap: '8px',
            padding: '4px 0 8px',
          }}
        >
          {MONTHS_VN.map((mLabel, idx) => {
            const mNum = idx + 1;
            const isCurrent = mNum === viewMonth;
            return (
              <button
                key={mLabel}
                type="button"
                onClick={() => {
                  setViewMonth(mNum);
                  setViewMode('days');
                }}
                style={{
                  padding: '9px 6px',
                  borderRadius: '8px',
                  border: isCurrent ? '1px solid #482e24' : '1px solid #eee6da',
                  backgroundColor: isCurrent ? '#482e24' : '#faf7f2',
                  color: isCurrent ? '#faf7f2' : '#362118',
                  fontSize: '12.5px',
                  fontWeight: isCurrent ? 700 : 500,
                  cursor: 'pointer',
                }}
              >
                {mLabel}
              </button>
            );
          })}
        </div>
      ) : (
        <>
          {/* Weekdays */}
          <div
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(7, 1fr)',
              gap: '2px',
              marginBottom: '6px',
              textAlign: 'center',
            }}
          >
            {WEEKDAYS_VN.map((wd, idx) => (
              <div
                key={wd}
                style={{
                  fontSize: '11px',
                  fontWeight: 700,
                  color: idx === 6 ? '#95785c' : '#8c7a6b',
                  padding: '4px 0',
                }}
              >
                {wd}
              </div>
            ))}
          </div>

          {/* Days Grid */}
          <div
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(7, 1fr)',
              rowGap: '3px',
              columnGap: mode === 'range' ? '0px' : '2px',
            }}
          >
            {cells.map((cell) => {
              const isToday = cell.iso === todayIso;
              const isSelectedSingle = mode === 'single' && cell.iso === selectedDate;
              const isRangeStart = mode === 'range' && Boolean(normalizedStart) && cell.iso === normalizedStart;
              const isRangeEnd = mode === 'range' && Boolean(normalizedEnd) && cell.iso === normalizedEnd;
              const isInRange =
                mode === 'range' &&
                Boolean(normalizedStart && normalizedEnd) &&
                cell.iso > normalizedStart &&
                cell.iso < normalizedEnd;

              const isSolidSelected = isSelectedSingle || isRangeStart || isRangeEnd;

              let bg = 'transparent';
              if (isSolidSelected) bg = '#482e24';
              else if (isInRange) bg = '#f3ebe0';

              let textColor = cell.inCurrentMonth ? '#362118' : '#c6bbb0';
              if (cell.disabled) textColor = '#d3c9be';
              if (isSolidSelected) textColor = '#faf7f2';

              let borderRadius = '8px';
              if (mode === 'range' && normalizedStart && normalizedEnd && normalizedStart !== normalizedEnd) {
                if (isRangeStart) borderRadius = '8px 0 0 8px';
                else if (isRangeEnd) borderRadius = '0 8px 8px 0';
                else if (isInRange) borderRadius = '0px';
              }

              return (
                <button
                  key={cell.iso}
                  type="button"
                  disabled={cell.disabled}
                  data-calendar-day
                  aria-pressed={isSolidSelected}
                  aria-current={isToday ? 'date' : undefined}
                  onMouseEnter={(e) => {
                    if (mode === 'range' && pickingEnd && !cell.disabled) {
                      setHoverIso(cell.iso);
                    }
                    if (!cell.disabled && !isSolidSelected && !isInRange) {
                      e.currentTarget.style.backgroundColor = '#f5efe6';
                    }
                  }}
                  onMouseLeave={(e) => {
                    if (!cell.disabled && !isSolidSelected && !isInRange) {
                      e.currentTarget.style.backgroundColor = 'transparent';
                    }
                  }}
                  onClick={() => !cell.disabled && handleDayClick(cell.iso)}
                  style={{
                    height: '34px',
                    borderRadius,
                    border: isToday && !isSolidSelected ? '1px solid #95785c' : '1px solid transparent',
                    backgroundColor: bg,
                    color: textColor,
                    fontSize: '12.5px',
                    fontWeight: isSolidSelected || isToday ? 700 : cell.inCurrentMonth ? 500 : 400,
                    cursor: cell.disabled ? 'not-allowed' : 'pointer',
                    display: 'inline-flex',
                    flexDirection: 'column',
                    alignItems: 'center',
                    justifyContent: 'center',
                    position: 'relative',
                    transition: 'background-color 0.12s ease, color 0.12s ease',
                  }}
                >
                  <span>{cell.day}</span>
                </button>
              );
            })}
          </div>
        </>
      )}

      {/* Footer Actions */}
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          marginTop: '10px',
          paddingTop: '10px',
          borderTop: '1px solid #efe7da',
        }}
      >
        {allowClear ? (
          <button
            type="button"
            onClick={() => {
              onClear?.();
              onClose();
            }}
            style={{
              padding: '4px 10px',
              borderRadius: '6px',
              border: 'none',
              backgroundColor: 'transparent',
              color: '#8c7a6b',
              fontSize: '12px',
              fontWeight: 600,
              cursor: 'pointer',
            }}
            onMouseEnter={(e) => {
              e.currentTarget.style.backgroundColor = '#faf7f2';
              e.currentTarget.style.color = '#482e24';
            }}
            onMouseLeave={(e) => {
              e.currentTarget.style.backgroundColor = 'transparent';
              e.currentTarget.style.color = '#8c7a6b';
            }}
          >
            {mode === 'range' ? 'Tất cả thời gian' : 'Xóa ngày'}
          </button>
        ) : (
          <span style={{ fontSize: '11.5px', color: '#8c7a6b' }}>
            {mode === 'range' && pickingEnd ? 'Chọn ngày kết thúc' : 'Chọn ngày'}
          </span>
        )}

        <button
          type="button"
          disabled={todayDisabled}
          onClick={() => {
            const parsedToday = parseIsoDate(todayIso);
            if (parsedToday) {
              setViewYear(parsedToday.year);
              setViewMonth(parsedToday.month);
            }
            if (mode === 'single') {
              onSelectSingle?.(todayIso);
              onClose();
            } else {
              onSelectRange?.(todayIso, todayIso);
              onClose();
            }
          }}
          style={{
            padding: '5px 12px',
            borderRadius: '6px',
            border: '1px solid #e2d7c6',
            backgroundColor: todayDisabled ? '#f5f2ed' : '#faf7f2',
            color: todayDisabled ? '#bfb4a8' : '#482e24',
            fontSize: '12px',
            fontWeight: 600,
            cursor: todayDisabled ? 'not-allowed' : 'pointer',
            transition: 'all 0.14s ease',
          }}
          onMouseEnter={(e) => {
            if (!todayDisabled) e.currentTarget.style.backgroundColor = '#efe7da';
          }}
          onMouseLeave={(e) => {
            if (!todayDisabled) e.currentTarget.style.backgroundColor = '#faf7f2';
          }}
        >
          Hôm nay
        </button>
      </div>
    </div>
  );
};

// ─────────────────────────────────────────────────────────────
// Shared Portal Popover Hook
// ─────────────────────────────────────────────────────────────

function useCalendarPopover() {
  const [open, setOpen] = useState(false);
  const [pos, setPos] = useState({
    top: 0,
    left: 0,
    maxHeight: 365,
    openUp: false,
  });

  const containerRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const popoverRef = useRef<HTMLDivElement>(null);

  const updatePosition = () => {
    if (!triggerRef.current) return;
    const rect = triggerRef.current.getBoundingClientRect();
    const popoverWidth = 324;
    const estimatedHeight = 365;
    const spaceBelow = window.innerHeight - rect.bottom;
    const openUp = spaceBelow < estimatedHeight && rect.top > spaceBelow;
    const maxLeft = Math.max(12, window.innerWidth - popoverWidth - 12);
    const left = Math.min(Math.max(12, rect.left), maxLeft);

    setPos({
      top: openUp ? rect.top - 6 : rect.bottom + 6,
      left,
      maxHeight: Math.max(0, (openUp ? rect.top : spaceBelow) - 18),
      openUp,
    });
  };

  useEffect(() => {
    if (!open) return;
    updatePosition();
    const firstControl = popoverRef.current?.querySelector<HTMLButtonElement>('[data-calendar-day][aria-pressed="true"]:enabled')
      ?? popoverRef.current?.querySelector<HTMLButtonElement>('[data-calendar-day][aria-current="date"]:enabled')
      ?? popoverRef.current?.querySelector<HTMLButtonElement>('button:enabled');
    firstControl?.focus();

    const handleOutside = (e: MouseEvent) => {
      const target = e.target as Node;
      if (
        containerRef.current &&
        !containerRef.current.contains(target) &&
        (!popoverRef.current || !popoverRef.current.contains(target))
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
    const handleReposition = () => updatePosition();

    document.addEventListener('mousedown', handleOutside);
    window.addEventListener('keydown', handleKey);
    window.addEventListener('resize', handleReposition);
    window.addEventListener('scroll', handleReposition, true);
    return () => {
      document.removeEventListener('mousedown', handleOutside);
      window.removeEventListener('keydown', handleKey);
      window.removeEventListener('resize', handleReposition);
      window.removeEventListener('scroll', handleReposition, true);
    };
  }, [open]);

  return {
    open,
    setOpen,
    pos,
    containerRef,
    triggerRef,
    popoverRef,
    updatePosition,
    closePopover: () => {
      setOpen(false);
      triggerRef.current?.focus();
    },
  };
}

// ─────────────────────────────────────────────────────────────
// 1. LuxuryDatePicker (Single Date Form Input / Filter Pill)
// ─────────────────────────────────────────────────────────────

export interface LuxuryDatePickerProps {
  label?: string;
  requiredMark?: boolean;
  value: string; // YYYY-MM-DD or ''
  onChange: (value: string) => void;
  min?: string;
  max?: string;
  placeholder?: string;
  displayText?: string;
  variant?: 'default' | 'filter';
  allowClear?: boolean;
  disabled?: boolean;
  containerStyle?: React.CSSProperties;
  style?: React.CSSProperties;
}

export const LuxuryDatePicker: React.FC<LuxuryDatePickerProps> = ({
  label,
  requiredMark,
  value,
  onChange,
  min,
  max,
  placeholder = 'Chọn ngày',
  displayText,
  variant = 'default',
  allowClear = false,
  disabled = false,
  containerStyle,
  style,
}) => {
  const { open, setOpen, pos, containerRef, triggerRef, popoverRef, updatePosition, closePopover } =
    useCalendarPopover();
  const isFilter = variant === 'filter';
  const formatted = displayText || formatIsoToDisplayVN(value);

  return (
    <div ref={containerRef} style={{ position: 'relative', ...containerStyle }}>
      {label && (
        <label style={fieldLabelStyle}>
          {label} {requiredMark && <span style={{ color: '#ba1a1a' }}>*</span>}
        </label>
      )}
      <button
        ref={triggerRef}
        type="button"
        disabled={disabled}
        aria-haspopup="dialog"
        aria-expanded={open}
        onClick={() => {
          if (!disabled) {
            if (!open) updatePosition();
            setOpen((prev) => !prev);
          }
        }}
        style={{
          width: '100%',
          padding: isFilter ? '9px 14px' : '9px 12px',
          borderRadius: '8px',
          border: open
            ? '1px solid #95785c'
            : isFilter
            ? '1px solid #ede8de'
            : '1px solid #dfd5c5',
          backgroundColor: disabled ? '#f3eee8' : isFilter ? '#faf7f2' : '#ffffff',
          boxShadow: open ? '0 0 0 3px rgba(149, 120, 92, 0.14)' : 'none',
          fontSize: isFilter ? '13px' : '13.5px',
          fontWeight: isFilter ? 500 : 400,
          color: formatted ? '#362118' : '#8c7a6b',
          cursor: disabled ? 'not-allowed' : 'pointer',
          boxSizing: 'border-box',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: '10px',
          transition: 'border-color 0.15s ease, box-shadow 0.15s ease',
          ...style,
        }}
      >
        <span style={{ whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
          {formatted || placeholder}
        </span>
        <CalendarIcon size={15} color="#95785c" style={{ flexShrink: 0 }} />
      </button>

      {open &&
        createPortal(
          <div
            ref={popoverRef}
            role="dialog"
            aria-label="Chọn ngày"
            className="hms-fade-in"
            style={{
              position: 'fixed',
              top: `${pos.top}px`,
              left: `${pos.left}px`,
              transform: pos.openUp ? 'translateY(-100%)' : 'none',
              width: 'min(324px, calc(100vw - 24px))',
              maxHeight: `${pos.maxHeight}px`,
              overflowY: 'auto',
              backgroundColor: '#ffffff',
              border: '1px solid #e2d7c6',
              borderRadius: '14px',
              boxShadow: '0 18px 42px rgba(48, 25, 16, 0.16)',
              padding: '14px',
              zIndex: 2600,
            }}
          >
            <CalendarPanel
              mode="single"
              selectedDate={value}
              min={min}
              max={max}
              allowClear={allowClear}
              onSelectSingle={onChange}
              onClear={() => onChange('')}
              onClose={closePopover}
            />
          </div>,
          triggerRef.current?.closest('dialog[open]') ?? document.body
        )}
    </div>
  );
};

// ─────────────────────────────────────────────────────────────
// 2. LuxuryDateRangePicker (Toolbar Date Range Filter)
// ─────────────────────────────────────────────────────────────

export interface LuxuryDateRangePickerProps {
  label?: string;
  todayDate?: string;
  startDate: string;
  endDate: string;
  onChange: (range: { startDate: string; endDate: string }) => void;
  min?: string;
  max?: string;
  placeholder?: string;
  displayText?: string;
  variant?: 'default' | 'filter';
  allowClear?: boolean;
  presets?: RangePreset[];
  containerStyle?: React.CSSProperties;
  style?: React.CSSProperties;
}

export const LuxuryDateRangePicker: React.FC<LuxuryDateRangePickerProps> = ({
  label,
  todayDate,
  startDate,
  endDate,
  onChange,
  min,
  max,
  placeholder = 'Tất cả thời gian',
  displayText,
  variant = 'filter',
  allowClear = true,
  presets,
  containerStyle,
  style,
}) => {
  const { open, setOpen, pos, containerRef, triggerRef, popoverRef, updatePosition, closePopover } =
    useCalendarPopover();
  const isFilter = variant === 'filter';

  const formattedLabel = useMemo(() => {
    if (displayText) return displayText;
    if (startDate && endDate) {
      return `${formatIsoToDisplayVN(startDate)} - ${formatIsoToDisplayVN(endDate)}`;
    }
    if (startDate) return `Từ ${formatIsoToDisplayVN(startDate)}`;
    return '';
  }, [displayText, startDate, endDate]);

  return (
    <div ref={containerRef} style={{ position: 'relative', ...containerStyle }}>
      {label && <label style={fieldLabelStyle}>{label}</label>}
      <button
        ref={triggerRef}
        type="button"
        aria-haspopup="dialog"
        aria-expanded={open}
        onClick={() => {
          if (!open) updatePosition();
          setOpen((prev) => !prev);
        }}
        style={{
          width: '100%',
          padding: '9px 14px',
          borderRadius: '8px',
          border: open
            ? '1px solid #95785c'
            : isFilter
            ? '1px solid #ede8de'
            : '1px solid #dfd5c5',
          backgroundColor: isFilter ? '#faf7f2' : '#ffffff',
          boxShadow: open ? '0 0 0 3px rgba(149, 120, 92, 0.14)' : 'none',
          fontSize: '13px',
          fontWeight: 500,
          color: formattedLabel ? '#482e24' : '#8c7a6b',
          cursor: 'pointer',
          boxSizing: 'border-box',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: '8px',
          transition: 'border-color 0.15s ease, box-shadow 0.15s ease',
          ...style,
        }}
      >
        <span style={{ display: 'inline-flex', alignItems: 'center', gap: '8px', minWidth: 0 }}>
          <CalendarIcon size={15} color="#95785c" style={{ flexShrink: 0 }} />
          <span style={{ whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
            {formattedLabel || placeholder}
          </span>
        </span>
        <svg
          width="12"
          height="12"
          viewBox="0 0 24 24"
          fill="none"
          stroke="#8c7a6b"
          strokeWidth="2"
          style={{
            flexShrink: 0,
            transform: `rotate(${open ? '180deg' : '0deg'})`,
            transition: 'transform 0.18s ease',
          }}
        >
          <polyline points="6 9 12 15 18 9" />
        </svg>
      </button>

      {open &&
        createPortal(
          <div
            ref={popoverRef}
            role="dialog"
            aria-label="Chọn khoảng ngày"
            className="hms-fade-in"
            style={{
              position: 'fixed',
              top: `${pos.top}px`,
              left: `${pos.left}px`,
              transform: pos.openUp ? 'translateY(-100%)' : 'none',
              width: 'min(324px, calc(100vw - 24px))',
              maxHeight: `${pos.maxHeight}px`,
              overflowY: 'auto',
              backgroundColor: '#ffffff',
              border: '1px solid #e2d7c6',
              borderRadius: '14px',
              boxShadow: '0 18px 42px rgba(48, 25, 16, 0.16)',
              padding: '14px',
              zIndex: 2600,
            }}
          >
            <CalendarPanel
              mode="range"
              todayDate={todayDate}
              rangeStart={startDate}
              rangeEnd={endDate}
              min={min}
              max={max}
              allowClear={allowClear}
              presets={presets}
              onSelectRange={(start, end) => onChange({ startDate: start, endDate: end })}
              onClear={() => onChange({ startDate: '', endDate: '' })}
              onClose={closePopover}
            />
          </div>,
          triggerRef.current?.closest('dialog[open]') ?? document.body
        )}
    </div>
  );
};
