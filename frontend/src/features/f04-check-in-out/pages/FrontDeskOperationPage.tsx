import { useMockApi } from '../../../api/config';
import React, { useState, useMemo, useEffect, useRef } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { renderQueryState } from '../../../components/common/queryState';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { Coffee, AlertTriangle, ExternalLink, RefreshCw } from 'lucide-react';
import { reservationService } from '../../../api/services/reservation.service';
import { serviceCatalogQueryKey, serviceHkService } from '../../../api/services/serviceHk.service';
import { Reservation } from '../../../types/reservation.types';
import { CheckInModal } from '../components/CheckInModal';
import { isCheckInAttemptExpired, pendingCheckInStorage, type CheckInAttempt } from '../pendingCheckInStorage';
import { CheckOutModal, type CheckOutAttempt } from '../components/CheckOutModal';
import { pendingCheckOutStorage } from '../pendingCheckOutStorage';
import { useAuth } from '../../../app/providers/AuthProvider';
import { InterimBalanceModal } from '../components/InterimBalanceModal';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { SearchInput, LuxurySelect, LuxuryInput, QuantityStepper, Pagination } from '../../../components/common/FormControls';
import { LuxuryDatePicker } from '../../../components/common/CalendarPicker';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';

interface CheckInRow {
  id: string;
  reservationCode: string;
  customerName: string;
  roomNumber: string;
  time: string;
  hasPendingAttempt: boolean;
  rawRes: Reservation;
}

interface CheckOutRow {
  id: string;
  reservationCode: string;
  customerName: string;
  roomNumber: string;
  scheduledTime: string;
  timeSubtitle?: string;
  stayStatus: 'STAYING' | 'CHECKED_OUT';
  stayStatusLabel: string;
  rawRes: Reservation;
}

function getHourlyCheckoutTime(reservation: Reservation): string {
  if (!reservation.hourlyStartTime || !reservation.hourlyDurationHours) return '—';
  const [hours, minutes] = reservation.hourlyStartTime.split(':');
  return `${String(Number(hours) + reservation.hourlyDurationHours).padStart(2, '0')}:${minutes}`;
}

export const FrontDeskOperationPage: React.FC = () => {
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const { notify } = useNotification();
  const { user } = useAuth();
  const currentUserId = user?.id;

  // Active Tab: CHECK_IN (default) vs CHECK_OUT
  const activeTab = searchParams.get('tab') === 'CHECK_OUT' ? 'CHECK_OUT' : 'CHECK_IN';

  // Search, Filter & Pagination state
  const searchQuery = searchParams.get('q') ?? '';
  const selectedDate = searchParams.get('date') ?? (useMockApi
    ? '2026-10-28'
    : new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Ho_Chi_Minh' }).format(new Date()));
  const updateFilter = (key: 'q' | 'date', value: string) => {
    const params = new URLSearchParams(searchParams);
    if (key === 'date' || value) params.set(key, value);
    else params.delete(key);
    setSearchParams(params, { replace: true });
  };
  const [checkInPage, setCheckInPage] = useState(1);
  const [checkOutPage, setCheckOutPage] = useState(1);
  const PAGE_SIZE = 6;

  // Modals
  const [selectedCheckInRes, setSelectedCheckInRes] = useState<Reservation | null>(null);
  const [pendingCheckIns, setPendingCheckIns] = useState(() => pendingCheckInStorage.load(currentUserId));
  const [selectedCheckOutRes, setSelectedCheckOutRes] = useState<Reservation | null>(null);
  const [pendingCheckOuts, setPendingCheckOuts] = useState<CheckOutAttempt[]>(() =>
    pendingCheckOutStorage.load(currentUserId),
  );
  const [balanceTarget, setBalanceTarget] = useState<CheckOutRow | null>(null);
  const [serviceTargetRow, setServiceTargetRow] = useState<CheckOutRow | null>(null);
  const [serviceMode, setServiceMode] = useState<'CATALOG' | 'DAMAGE'>('CATALOG');
  const [serviceCode, setServiceCode] = useState('MB01');
  const [serviceQty, setServiceQty] = useState(1);
  const [damageAmount, setDamageAmount] = useState(200000);
  const [damageNote, setDamageNote] = useState('');
  const [serviceSubmitting, setServiceSubmitting] = useState(false);
  const serviceSubmittingRef = useRef(false);

  // TanStack Queries
  const reservationsQuery = useQuery({
    queryKey: ['reservations'],
    queryFn: reservationService.getReservations,
  });
  const { data: reservations = [] } = reservationsQuery;

  const catalogItemsQuery = useQuery({
    queryKey: serviceCatalogQueryKey,
    queryFn: serviceHkService.getCatalogItems,
    select: (items) => items.filter((item) => item.active),
  });
  const { data: catalogItems = [] } = catalogItemsQuery;

  useEffect(() => {
    setCheckInPage(1);
    setCheckOutPage(1);
  }, [searchQuery, selectedDate]);

  useEffect(() => {
    setPendingCheckIns(pendingCheckInStorage.load(currentUserId));
    setPendingCheckOuts(pendingCheckOutStorage.load(currentUserId));
  }, [currentUserId]);

  // Handle Tab Switch
  const handleTabChange = (tab: 'CHECK_IN' | 'CHECK_OUT') => {
    const params = new URLSearchParams(searchParams);
    params.set('tab', tab);
    setSearchParams(params);
  };

  const getBillingLink = (id: string, lookup: 'invoice' | 'reservation') => {
    const params = new URLSearchParams({ returnTab: activeTab });
    if (lookup === 'reservation') params.set('lookup', lookup);
    if (searchParams.has('date')) params.set('returnDate', selectedDate);
    if (searchQuery) params.set('returnSearch', searchQuery);
    return `/billing/${encodeURIComponent(id)}?${params}`;
  };

  const openBilling = (link: string) => navigate(link, { state: { fromFrontDesk: true } });

  const updateCheckInAttempt = (attempt: CheckInAttempt, keep: boolean) => {
    const persisted = pendingCheckInStorage.update(currentUserId, attempt, keep);
    if (!persisted && keep) return false;
    setPendingCheckIns((pending) => {
      const others = pending.filter(({ reservationId }) => reservationId !== attempt.reservationId);
      return keep ? [attempt, ...others] : others;
    });
    return persisted;
  };

  // Trả về false khi không ghi được sessionStorage để CheckOutModal chặn lần gửi mới (review PR #33).
  // Chỉ đưa lần gửi vào pendingCheckOuts khi đã lưu được: nếu không, modal sẽ coi một lần gửi chưa từng đi
  // là "chưa rõ kết quả" và lần bấm sau đi qua nhánh thử lại, bỏ qua điều kiện chặn (review PR #33 vòng 4).
  // Lần gửi đang dở thì đã được lưu ở bước write-ahead trước đó, nên state giữ nguyên vẫn còn nó.
  const rememberUncertainCheckOut = (attempt: CheckOutAttempt): boolean => {
    const { items, persisted } = pendingCheckOutStorage.save(currentUserId, attempt);
    if (persisted) {
      setPendingCheckOuts(items);
    }
    return persisted;
  };

  const clearPendingCheckOut = (reservationId: string) => {
    setPendingCheckOuts(pendingCheckOutStorage.remove(currentUserId, reservationId));
  };

  const handleOpenQuickService = (row: CheckOutRow) => {
    setServiceTargetRow(row);
    setServiceCode(catalogItems[0]?.code ?? '');
    setServiceMode('CATALOG');
    setServiceQty(1);
    setDamageAmount(200000);
    setDamageNote('');
  };

  const handleQuickServiceSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!serviceTargetRow || serviceSubmittingRef.current) return;
    serviceSubmittingRef.current = true;
    setServiceSubmitting(true);
    try {
      if (serviceMode === 'CATALOG') {
        const picked = catalogItems.find((c) => c.code === serviceCode);
        if (!picked) throw new Error('Vui lòng chọn dịch vụ đang hoạt động.');
        await serviceHkService.orderService(serviceTargetRow, serviceCode, serviceQty);
        notify({
          title: 'Đã gửi yêu cầu dịch vụ',
          message: `Phòng ${serviceTargetRow.roomNumber} • ${serviceQty}× ${picked.name}.`,
          type: 'success',
          addToCenter: true,
        });
      } else {
        if (!damageNote.trim()) throw new Error('Vui lòng nhập ghi chú hư hao.');
        await serviceHkService.recordDamage(serviceTargetRow, damageAmount, damageNote.trim());
        notify({
          title: 'Đã gửi thông tin bồi thường',
          message: `Phòng ${serviceTargetRow.roomNumber} • ${damageAmount.toLocaleString('vi-VN')}đ.`,
          type: 'warning',
          addToCenter: true,
        });
      }
      queryClient.invalidateQueries({ queryKey: ['invoices'] });
      queryClient.invalidateQueries({ queryKey: ['interim-balance', serviceTargetRow.id] });
      setServiceTargetRow(null);
    } catch (err: any) {
      notify({ title: 'Không thể ghi nhận', message: err?.message || 'Vui lòng kiểm tra trạng thái phòng OCCUPIED.', type: 'error' });
    } finally {
      serviceSubmittingRef.current = false;
      setServiceSubmitting(false);
    }
  };

  // Filtered check-in items
  const filteredCheckInRows = useMemo(() => {
    const waiting = new Set(pendingCheckIns.filter((attempt) => !isCheckInAttemptExpired(attempt))
      .map((attempt) => attempt.reservationId));
    const baseRows: CheckInRow[] = reservations
        .filter((r) => waiting.has(r.id) || ((!selectedDate || r.checkInDate === selectedDate) && r.status === 'CONFIRMED'))
        .map((r) => ({
          id: r.id,
          reservationCode: r.reservationCode,
          customerName: r.guestInfo.fullName,
          roomNumber: r.roomNumber || 'Chờ gán',
          time: r.bookingType === 'HOURLY' ? r.hourlyStartTime?.slice(0, 5) || '—' : '14:00',
          hasPendingAttempt: waiting.has(r.id),
          rawRes: r,
        }));
    if (!searchQuery.trim()) return baseRows;
    const q = searchQuery.trim().toLowerCase();
    return baseRows.filter(
      (r) =>
        r.reservationCode.toLowerCase().includes(q) ||
        r.customerName.toLowerCase().includes(q) ||
        r.roomNumber.includes(q)
    );
  }, [searchQuery, selectedDate, reservations, pendingCheckIns]);

  // Filtered check-out items
  const filteredCheckOutRows = useMemo(() => {
    const baseRows: CheckOutRow[] = reservations
        .filter((r) => (!selectedDate || r.checkOutDate === selectedDate) && (r.status === 'CHECKED_IN' || r.status === 'CHECKED_OUT'))
        .map((r) => ({
          id: r.id,
          reservationCode: r.reservationCode,
          customerName: r.guestInfo.fullName,
          roomNumber: r.roomNumber || '---',
          scheduledTime: r.bookingType === 'HOURLY' ? getHourlyCheckoutTime(r) : '12:00',
          timeSubtitle: r.checkOutDate.split('-').reverse().join('/'),
          stayStatus: r.status === 'CHECKED_OUT' ? 'CHECKED_OUT' : 'STAYING',
          stayStatusLabel: r.status === 'CHECKED_OUT' ? 'Đã check-out' : 'Đang ở',
          rawRes: r,
        }));
    if (!searchQuery.trim()) return baseRows;
    const q = searchQuery.trim().toLowerCase();
    return baseRows.filter(
      (r) =>
        r.reservationCode.toLowerCase().includes(q) ||
        r.customerName.toLowerCase().includes(q) ||
        r.roomNumber.includes(q)
    );
  }, [searchQuery, selectedDate, reservations]);

  const visibleCheckInPage = Math.min(checkInPage, Math.max(1, Math.ceil(filteredCheckInRows.length / PAGE_SIZE)));
  const visibleCheckOutPage = Math.min(checkOutPage, Math.max(1, Math.ceil(filteredCheckOutRows.length / PAGE_SIZE)));
  const queryState = reservationsQuery.data ? null : renderQueryState(reservationsQuery);
  if (queryState) return queryState;

  return (
    <div style={{ maxWidth: '1400px', margin: '0 auto', display: 'flex', flexDirection: 'column', gap: '20px' }}>
      {/* ─────────────────────────────────────────────────────────────
          1. PAGE TITLE BAR
         ───────────────────────────────────────────────────────────── */}
      <div style={{ marginBottom: '16px' }}>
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
          Check-in / Check-out
        </h1>
        <p
          style={{
            fontFamily: '"Inter", "Nimbus Sans", -apple-system, BlinkMacSystemFont, sans-serif',
            fontSize: '13.5px',
            color: '#73675e',
            margin: 0,
          }}
        >
          Vận hành nghiệp vụ nhận phòng, trả phòng và quyết toán chi phí tại quầy lễ tân.
        </p>
      </div>

      {/* ─────────────────────────────────────────────────────────────
          2. TAB SWITCHER (Check-in vs Check-out buttons)
         ───────────────────────────────────────────────────────────── */}
      <div style={{ display: 'flex', gap: '8px', alignItems: 'center' }}>
        {/* Tab 1: Check-in */}
        <button
          onClick={() => handleTabChange('CHECK_IN')}
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: '8px',
            padding: '8px 20px',
            borderRadius: '8px',
            fontSize: '13.5px',
            fontWeight: 600,
            cursor: 'pointer',
            border: 'none',
            backgroundColor: activeTab === 'CHECK_IN' ? '#301910' : '#f5efe6',
            color: activeTab === 'CHECK_IN' ? '#ffffff' : '#482e24',
            boxShadow: activeTab === 'CHECK_IN' ? '0 2px 6px rgba(48, 25, 16, 0.25)' : 'none',
            transition: 'all 0.15s ease',
          }}
        >
          <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
            <path d="M15 3h4a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-4" />
            <polyline points="10 17 15 12 10 7" />
            <line x1="15" y1="12" x2="3" y2="12" />
          </svg>
          Check-in
        </button>

        {/* Tab 2: Check-out */}
        <button
          onClick={() => handleTabChange('CHECK_OUT')}
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: '8px',
            padding: '8px 20px',
            borderRadius: '8px',
            fontSize: '13.5px',
            fontWeight: 600,
            cursor: 'pointer',
            border: 'none',
            backgroundColor: activeTab === 'CHECK_OUT' ? '#301910' : '#f5efe6',
            color: activeTab === 'CHECK_OUT' ? '#ffffff' : '#482e24',
            boxShadow: activeTab === 'CHECK_OUT' ? '0 2px 6px rgba(48, 25, 16, 0.25)' : 'none',
            transition: 'all 0.15s ease',
          }}
        >
          <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
            <path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4" />
            <polyline points="16 17 21 12 16 7" />
            <line x1="21" y1="12" x2="9" y2="12" />
          </svg>
          Check-out
        </button>
      </div>

      {/* ─────────────────────────────────────────────────────────────
          3. SEARCH & DATE FILTER BAR (Matching Figma)
         ───────────────────────────────────────────────────────────── */}
      <div className="hms-fade-up" style={{ animationDelay: '60ms', display: 'flex', gap: '12px', alignItems: 'center', flexWrap: 'wrap' }}>
        <SearchInput
          value={searchQuery}
          onChange={(value) => updateFilter('q', value)}
          placeholder="Tìm kiếm mã đặt phòng, khách hàng..."
        />

        {/* Date Selector */}
        <LuxuryDatePicker
          variant="filter"
          value={selectedDate}
          onChange={(value) => updateFilter('date', value)}
          allowClear
          placeholder="Tất cả ngày"
          containerStyle={{ minWidth: '165px' }}
        />

        {/* Reload / Reset Button */}
        <button
          type="button"
          onClick={() => {
            setSearchParams({ tab: activeTab }, { replace: true });
            setCheckInPage(1);
            setCheckOutPage(1);
            queryClient.invalidateQueries({ queryKey: ['reservations'] });
          }}
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: '6px',
            padding: '9px 18px',
            backgroundColor: '#482e24',
            border: 'none',
            borderRadius: '8px',
            color: '#f8f5ec',
            fontSize: '13px',
            fontWeight: 600,
            cursor: 'pointer',
            boxShadow: '0 2px 6px rgba(72, 46, 36, 0.2)',
            transition: 'background-color 0.15s ease',
          }}
          onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = '#362118')}
          onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = '#482e24')}
        >
          <RefreshCw size={14} />
          Tải lại
        </button>
      </div>

      {/* ─────────────────────────────────────────────────────────────
          4. TAB 1 CONTENT: CHECK-IN TABLE (Matching Figma Image 1)
         ───────────────────────────────────────────────────────────── */}
      {activeTab === 'CHECK_IN' && (
        <div
          className="hms-fade-up"
          style={{
            animationDelay: '120ms',
            backgroundColor: '#ffffff',
            borderRadius: '12px',
            border: '1px solid #ede8de',
            boxShadow: '0 2px 8px rgba(72, 46, 36, 0.03)',
            overflow: 'hidden',
          }}
        >
          <div className="hms-table-scroll">
            <table style={{ width: '100%', borderCollapse: 'collapse', textAlign: 'left', minWidth: '750px' }}>
              <thead>
                <tr style={{ backgroundColor: '#f5efe6', borderBottom: '1px solid #ede8de' }}>
                  <th style={{ padding: '12px 18px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                    MÃ ĐẶT PHÒNG
                  </th>
                  <th style={{ padding: '12px 18px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                    KHÁCH HÀNG
                  </th>
                  <th style={{ padding: '12px 18px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                    PHÒNG
                  </th>
                  <th style={{ padding: '12px 18px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                    THỜI GIAN
                  </th>
                  <th style={{ padding: '12px 18px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px', textAlign: 'right' }}>
                    THAO TÁC
                  </th>
                </tr>
              </thead>
              <tbody>
                {filteredCheckInRows.length === 0 && (
                  <tr><td colSpan={5} style={{ textAlign: 'center', padding: '24px' }}>
                    {searchQuery.trim() ? 'Không tìm thấy kết quả phù hợp.' : 'Chưa có lượt nhận phòng trong ngày.'}
                  </td></tr>
                )}
                {filteredCheckInRows
                  .slice((visibleCheckInPage - 1) * PAGE_SIZE, visibleCheckInPage * PAGE_SIZE)
                  .map((r, rowIdx) => (
                  <tr
                    key={r.id}
                    className="hms-row-animate"
                    style={{
                      animationDelay: `${rowIdx * 40}ms`,
                      borderBottom: '1px solid #f6f2ec',
                      transition: 'background-color 0.12s ease',
                    }}
                    onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = '#fdfbf7')}
                    onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = 'transparent')}
                  >
                    {/* Mã đặt phòng */}
                    <td style={{ padding: '14px 18px', fontWeight: 700, color: '#482e24', fontSize: '13.5px' }}>
                      {r.reservationCode}
                    </td>

                    {/* Khách hàng */}
                    <td style={{ padding: '14px 18px', color: '#482e24', fontWeight: 500, fontSize: '13.5px' }}>
                      {r.customerName}
                    </td>

                    {/* Phòng */}
                    <td style={{ padding: '14px 18px', color: '#482e24', fontSize: '13.5px' }}>
                      {r.roomNumber}
                    </td>

                    {/* Thời gian */}
                    <td style={{ padding: '14px 18px', color: '#482e24', fontSize: '13.5px' }}>
                      {r.time}
                    </td>

                    {/* Thao tác Check-in */}
                    <td style={{ padding: '14px 18px', textAlign: 'right' }}>
                      <button
                        onClick={() => setSelectedCheckInRes(r.rawRes)}
                        style={{
                          display: 'inline-flex',
                          alignItems: 'center',
                          gap: '6px',
                          padding: '6px 16px',
                          backgroundColor: '#ffffff',
                          border: '1px solid #d9d5cc',
                          borderRadius: '8px',
                          color: '#482e24',
                          fontSize: '12.5px',
                          fontWeight: 600,
                          cursor: 'pointer',
                          boxShadow: '0 1px 3px rgba(0,0,0,0.03)',
                          transition: 'all 0.15s ease',
                        }}
                      >
                        <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
                          <polyline points="20 6 9 17 4 12" />
                        </svg>
                        {r.hasPendingAttempt && r.rawRes.status !== 'CONFIRMED' ? 'Kiểm tra kết quả check-in' : 'Check-in'}
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {/* Synchronized Pagination Footer for Check-in table */}
          <Pagination
            currentPage={visibleCheckInPage}
            totalItems={filteredCheckInRows.length}
            pageSize={PAGE_SIZE}
            itemLabel="phòng nhận trong ngày"
            onPageChange={setCheckInPage}
          />
        </div>
      )}

      {/* ─────────────────────────────────────────────────────────────
          5. TAB 2 CONTENT: CHECK-OUT TABLE (Matching Figma Image 2)
         ───────────────────────────────────────────────────────────── */}
      {activeTab === 'CHECK_OUT' && (
        <div
          style={{
            backgroundColor: '#ffffff',
            borderRadius: '12px',
            border: '1px solid #ede8de',
            boxShadow: '0 2px 8px rgba(72, 46, 36, 0.03)',
            overflow: 'hidden',
          }}
        >
          <div className="hms-table-scroll">
            <table style={{ width: '100%', borderCollapse: 'collapse', textAlign: 'left', minWidth: '900px' }}>
              <thead>
                <tr style={{ backgroundColor: '#f5efe6', borderBottom: '1px solid #ede8de' }}>
                  <th style={{ padding: '12px 18px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                    MÃ ĐẶT PHÒNG
                  </th>
                  <th style={{ padding: '12px 18px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                    KHÁCH HÀNG
                  </th>
                  <th style={{ padding: '12px 18px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                    PHÒNG
                  </th>
                  <th style={{ padding: '12px 18px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                    THỜI GIAN TRẢ
                  </th>
                  <th style={{ padding: '12px 18px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                    TRẠNG THÁI LƯU TRÚ
                  </th>
                  <th style={{ padding: '12px 18px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px', textAlign: 'right' }}>
                    THAO TÁC
                  </th>
                </tr>
              </thead>
              <tbody>
                {filteredCheckOutRows.length === 0 && (
                  <tr><td colSpan={6} style={{ textAlign: 'center', padding: '24px' }}>
                    {searchQuery.trim() ? 'Không tìm thấy kết quả phù hợp.' : 'Chưa có lượt trả phòng trong ngày.'}
                  </td></tr>
                )}
                {filteredCheckOutRows.slice((visibleCheckOutPage - 1) * PAGE_SIZE, visibleCheckOutPage * PAGE_SIZE).map((r) => (
                  <tr
                    key={r.id}
                    style={{
                      borderBottom: '1px solid #f6f2ec',
                      transition: 'background-color 0.12s ease',
                    }}
                    onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = '#fdfbf7')}
                    onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = 'transparent')}
                  >
                    {/* Mã đặt phòng */}
                    <td style={{ padding: '14px 18px', fontWeight: 700, color: '#482e24', fontSize: '13.5px' }}>
                      {r.reservationCode}
                    </td>

                    {/* Khách hàng */}
                    <td style={{ padding: '14px 18px', color: '#482e24', fontWeight: 500, fontSize: '13.5px' }}>
                      {r.customerName}
                    </td>

                    {/* Phòng */}
                    <td style={{ padding: '14px 18px', color: '#482e24', fontSize: '13.5px' }}>
                      {r.roomNumber}
                    </td>

                    {/* Thời gian trả */}
                    <td style={{ padding: '14px 18px', fontSize: '13px' }}>
                      <div style={{ fontWeight: 700, color: '#482e24' }}>{r.scheduledTime}</div>
                      {r.timeSubtitle && (
                        <div style={{ fontSize: '11.5px', color: '#73675e', marginTop: '2px' }}>
                          {r.timeSubtitle}
                        </div>
                      )}
                    </td>

                    {/* Trạng thái lưu trú */}
                    <td style={{ padding: '14px 18px' }}>
                      {r.stayStatus === 'STAYING' && (
                        <span
                          style={{
                            display: 'inline-flex',
                            alignItems: 'center',
                            gap: '6px',
                            backgroundColor: '#e8f0fe',
                            color: '#1a73e8',
                            padding: '4px 10px',
                            borderRadius: '20px',
                            fontSize: '11.5px',
                            fontWeight: 600,
                          }}
                        >
                          <span style={{ width: '6px', height: '6px', borderRadius: '50%', backgroundColor: '#1a73e8' }} />
                          {r.stayStatusLabel}
                        </span>
                      )}

                      {r.stayStatus === 'CHECKED_OUT' && (
                        <span
                          style={{
                            display: 'inline-flex',
                            alignItems: 'center',
                            gap: '6px',
                            backgroundColor: '#e6f4ea',
                            color: '#137333',
                            padding: '4px 10px',
                            borderRadius: '20px',
                            fontSize: '11.5px',
                            fontWeight: 600,
                          }}
                        >
                          <span style={{ width: '6px', height: '6px', borderRadius: '50%', backgroundColor: '#137333' }} />
                          {r.stayStatusLabel}
                        </span>
                      )}
                    </td>

                    {/* Thao tác Check-out */}
                    <td style={{ padding: '14px 18px', textAlign: 'right' }}>
                      {r.stayStatus === 'STAYING' && (
                        <div style={{ display: 'inline-flex', gap: '8px' }}>
                          <Button variant="outline" size="sm" onClick={() => setBalanceTarget(r)}>
                            Số dư tạm
                          </Button>
                          <button
                            onClick={() => handleOpenQuickService(r)}
                            style={{
                              padding: '6px 14px',
                              backgroundColor: '#f5efe6',
                              border: 'none',
                              borderRadius: '8px',
                              color: '#482e24',
                              fontSize: '12px',
                              fontWeight: 600,
                              cursor: 'pointer',
                              transition: 'background-color 0.15s ease',
                            }}
                          >
                            + Dịch vụ
                          </button>
                          <button
                            onClick={() => setSelectedCheckOutRes(r.rawRes)}
                            style={{
                              display: 'inline-flex',
                              alignItems: 'center',
                              gap: '4px',
                              padding: '6px 16px',
                              backgroundColor: '#482e24',
                              border: 'none',
                              borderRadius: '8px',
                              color: '#ffffff',
                              fontSize: '12px',
                              fontWeight: 600,
                              cursor: 'pointer',
                              boxShadow: '0 2px 6px rgba(72, 46, 36, 0.2)',
                              transition: 'background-color 0.15s ease',
                            }}
                          >
                            <span>&rarr;</span>
                            <span>Check-out</span>
                          </button>
                        </div>
                      )}

                      {r.stayStatus === 'CHECKED_OUT' && (
                        <button
                          onClick={() => openBilling(getBillingLink(r.id, 'reservation'))}
                          style={{
                            display: 'inline-flex',
                            alignItems: 'center',
                            gap: '6px',
                            padding: '6px 14px',
                            backgroundColor: '#f5efe6',
                            border: 'none',
                            borderRadius: '8px',
                            color: '#482e24',
                            fontSize: '12px',
                            fontWeight: 600,
                            cursor: 'pointer',
                          }}
                        >
                          <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                            <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z" />
                            <polyline points="14 2 14 8 20 8" />
                            <line x1="16" y1="13" x2="8" y2="13" />
                            <line x1="16" y1="17" x2="8" y2="17" />
                          </svg>
                          Hóa đơn
                        </button>
                      )}

                      {/* Review PR #38: máy chủ đã check-out nhưng phản hồi bị mất (ví dụ thử lại nhận 401, đăng nhập lại
                          thấy đơn CHECKED_OUT). Còn lần gửi chưa xác nhận thì cho gửi lại đúng key và payload đã lưu để
                          lấy kết quả cũ (BR-90) và xóa bản ghi khi nhận 2xx. */}
                      {r.stayStatus === 'CHECKED_OUT' &&
                        pendingCheckOuts.some((attempt) => attempt.reservationId === r.id) && (
                        <button
                          type="button"
                          onClick={() => setSelectedCheckOutRes(r.rawRes)}
                          style={{
                            display: 'inline-flex',
                            alignItems: 'center',
                            gap: '6px',
                            marginLeft: '8px',
                            padding: '6px 14px',
                            backgroundColor: '#fef3c7',
                            border: '1px solid #fde68a',
                            borderRadius: '8px',
                            color: '#92400e',
                            fontSize: '12px',
                            fontWeight: 600,
                            cursor: 'pointer',
                          }}
                        >
                          Kiểm tra kết quả check-out
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {/* Synchronized Pagination Footer for Check-out table */}
          <Pagination
            currentPage={visibleCheckOutPage}
            totalItems={filteredCheckOutRows.length}
            pageSize={PAGE_SIZE}
            itemLabel="phòng trả trong ngày"
            onPageChange={setCheckOutPage}
          />
        </div>
      )}

      {/* ─────────────────────────────────────────────────────────────
          6. MODALS
         ───────────────────────────────────────────────────────────── */}
      {selectedCheckInRes && (
        <CheckInModal
          key={selectedCheckInRes.id}
          isOpen
          reservation={selectedCheckInRes}
          pendingAttempts={pendingCheckIns}
          onAttemptChange={updateCheckInAttempt}
          onClose={() => setSelectedCheckInRes(null)}
          onSuccess={({ roomNumber }) => {
            setSelectedCheckInRes(null);
            queryClient.invalidateQueries({ queryKey: ['reservations'] });
            queryClient.invalidateQueries({ queryKey: ['rooms'] });
            notify({
              title: 'Check-in thành công',
              message: `Phòng ${roomNumber} đã hoàn tất nhận phòng.`,
              type: 'success',
              addToCenter: true,
            });
          }}
        />
      )}

      {balanceTarget && (
        <InterimBalanceModal
          reservationId={balanceTarget.id}
          roomNumber={balanceTarget.roomNumber}
          onClose={() => setBalanceTarget(null)}
        />
      )}

      {selectedCheckOutRes && (
        <CheckOutModal
          key={selectedCheckOutRes.id}
          isOpen={!!selectedCheckOutRes}
          reservation={selectedCheckOutRes}
          pendingAttempt={pendingCheckOuts.find((attempt) => attempt.reservationId === selectedCheckOutRes.id)}
          onUncertainAttempt={rememberUncertainCheckOut}
          onAttemptResolved={clearPendingCheckOut}
          onClose={() => setSelectedCheckOutRes(null)}
          onSuccess={({ invoiceId, invoiceNumber }) => {
            const billingLink = invoiceId
              ? getBillingLink(invoiceId, 'invoice')
              : getBillingLink(selectedCheckOutRes.id, 'reservation');
            setSelectedCheckOutRes(null);
            queryClient.invalidateQueries({ queryKey: ['reservations'] });
            queryClient.invalidateQueries({ queryKey: ['rooms'] });
            queryClient.invalidateQueries({ queryKey: ['cleaning-tasks'] });
            queryClient.invalidateQueries({ queryKey: ['invoices'] });
            queryClient.invalidateQueries({ queryKey: ['invoice-by-reservation', selectedCheckOutRes.id] });
            if (invoiceId) queryClient.invalidateQueries({ queryKey: ['invoice', invoiceId] });
            notify({
              title: 'Check-out thành công',
              message: `Đã lập hóa đơn ${invoiceNumber} và tạo nhiệm vụ dọn phòng.`,
              type: 'success',
              addToCenter: true,
              link: billingLink,
            });
            openBilling(billingLink);
          }}
        />
      )}

      {/* Quick Add Service & Damage Modal */}
      <Modal
        isOpen={Boolean(serviceTargetRow)}
        onClose={() => { if (!serviceSubmittingRef.current) setServiceTargetRow(null); }}
        title={`Thêm Dịch vụ • Phòng ${serviceTargetRow?.roomNumber || ''}`}
        subtitle={`Khách hàng: ${serviceTargetRow?.customerName || ''} • ${serviceTargetRow?.reservationCode || ''}`}
        badge="BR-34 • BR-36"
        maxWidth="540px"
        footer={
          <>
            <Button
              type="button"
              variant="ghost"
              size="sm"
              disabled={serviceSubmitting}
              icon={<ExternalLink size={14} />}
              onClick={() => {
                setServiceTargetRow(null);
                navigate(`/service-orders?reservationId=${encodeURIComponent(serviceTargetRow?.id ?? '')}`);
              }}
            >
              Mở trang Dịch vụ
            </Button>
            <div style={{ flex: 1 }} />
            <Button type="button" variant="outline" disabled={serviceSubmitting} onClick={() => setServiceTargetRow(null)}>
              Hủy
            </Button>
            <Button type="submit" form="fd-quick-service-form" variant="primary" isLoading={serviceSubmitting} disabled={serviceMode === 'CATALOG' && !catalogItems.length}>
              {serviceMode === 'CATALOG' ? 'Thêm vào hóa đơn' : 'Ghi nhận hư hao'}
            </Button>
          </>
        }
      >
        <form id="fd-quick-service-form" onSubmit={handleQuickServiceSubmit} style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}>
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '10px' }}>
            <button
              type="button"
              onClick={() => setServiceMode('CATALOG')}
              style={{
                padding: '10px 12px',
                borderRadius: '10px',
                border: serviceMode === 'CATALOG' ? '1.5px solid #482e24' : '1px solid #e3d8c7',
                backgroundColor: serviceMode === 'CATALOG' ? '#482e24' : '#ffffff',
                color: serviceMode === 'CATALOG' ? '#f8f5ec' : '#482e24',
                fontWeight: 700,
                fontSize: '12.5px',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                gap: '6px',
                cursor: 'pointer',
              }}
            >
              <Coffee size={15} /> Minibar &amp; Giặt ủi
            </button>
            <button
              type="button"
              onClick={() => setServiceMode('DAMAGE')}
              style={{
                padding: '10px 12px',
                borderRadius: '10px',
                border: serviceMode === 'DAMAGE' ? '1.5px solid #ba1a1a' : '1px solid #e3d8c7',
                backgroundColor: serviceMode === 'DAMAGE' ? '#ba1a1a' : '#ffffff',
                color: serviceMode === 'DAMAGE' ? '#ffffff' : '#ba1a1a',
                fontWeight: 700,
                fontSize: '12.5px',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                gap: '6px',
                cursor: 'pointer',
              }}
            >
              <AlertTriangle size={15} /> Bồi thường hư hao
            </button>
          </div>

          {serviceMode === 'CATALOG' ? (
            <ModalSection title="Chọn món dịch vụ">
              {renderQueryState(catalogItemsQuery) ?? <div style={{ display: 'grid', gridTemplateColumns: '1.6fr 1fr', gap: '12px', alignItems: 'end' }}>
                <LuxurySelect
                  label="Mặt hàng dịch vụ"
                  value={serviceCode}
                  onChange={(e) => setServiceCode(e.target.value)}
                  options={catalogItems.map((item) => ({
                    value: item.code,
                    label: `[${item.code}] ${item.name} — ${item.unitPrice.toLocaleString('vi-VN')}đ`,
                  }))}
                />
                <QuantityStepper label="Số lượng" value={serviceQty} min={1} max={99} onChange={setServiceQty} />
              </div>}
            </ModalSection>
          ) : (
            <ModalSection title="Ghi nhận hư hại tài sản">
              <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
                <LuxuryInput
                  label="Tiền bồi thường"
                  requiredMark
                  type="number"
                  min={10000}
                  step={10000}
                  required
                  value={damageAmount}
                  onChange={(e) => setDamageAmount(Number(e.target.value))}
                />
                <LuxuryInput
                  label="Mô tả hư hại"
                  requiredMark
                  required
                  maxLength={200}
                  placeholder="Ví dụ: Vỡ ly thủy tinh, hỏng điều khiển TV..."
                  value={damageNote}
                  onChange={(e) => setDamageNote(e.target.value)}
                />
              </div>
            </ModalSection>
          )}
        </form>
      </Modal>

    </div>
  );
};
