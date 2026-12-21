import React, { useState, useMemo, useEffect, useRef } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { renderQueryState } from '../../../components/common/queryState';
import { useNavigate } from 'react-router-dom';
import { CalendarClock, CreditCard, DoorClosed, DoorOpen, Eye, Pencil, XCircle } from 'lucide-react';
import { reservationService } from '../../../api/services/reservation.service';
import { generateIdempotencyKey } from '../../../api/idempotencyHelper';
import { roomService } from '../../../api/services/room.service';
import { Reservation, ReservationStatus } from '../../../types/reservation.types';
import { BookingForm } from '../components/BookingForm';
import { EditGuestModal } from '../components/EditGuestModal';
import { RescheduleModal } from '../components/RescheduleModal';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { SearchInput, LuxurySelect, Pagination } from '../../../components/common/FormControls';
import { LuxuryDateRangePicker } from '../../../components/common/CalendarPicker';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { useAuth } from '../../../app/providers/AuthProvider';
import { exportToExcel } from '../../../utils/exportExcel';
import { classifyActionFailure, describeKeptFailure } from '../reservationActionOutcome';
import {
  isPendingReservationActionExpired,
  pendingReservationActionStorage,
  StoredReservationActionAttempt,
} from '../pendingReservationActionStorage';

function formatVnd(amount?: number): string {
  if (typeof amount !== 'number' || !Number.isFinite(amount)) return '—';
  return `${amount.toLocaleString('vi-VN')} đ`;
}

function extractApiError(err: unknown, fallback: string): { status?: number; code?: string; message: string } {
  if (typeof err === 'object' && err !== null) {
    const rec = err as {
      status?: unknown;
      code?: unknown;
      message?: unknown;
      response?: { status?: unknown; data?: { code?: unknown; message?: unknown } };
    };
    const status =
      typeof rec.response?.status === 'number'
        ? rec.response.status
        : typeof rec.status === 'number'
          ? rec.status
          : undefined;
    const code =
      typeof rec.response?.data?.code === 'string'
        ? rec.response.data.code
        : typeof rec.code === 'string'
          ? rec.code
          : undefined;
    const apiMessage = rec.response?.data?.message;
    if (typeof apiMessage === 'string' && apiMessage.trim()) {
      return { status, code, message: apiMessage };
    }
    if (typeof rec.message === 'string' && rec.message.trim()) {
      return { status, code, message: rec.message };
    }
    return { status, code, message: fallback };
  }
  return { message: fallback };
}

function getStatusLabel(status: ReservationStatus): string {
  switch (status) {
    case 'CONFIRMED':
      return 'Đã xác nhận';
    case 'CHECKED_IN':
      return 'Đã nhận phòng';
    case 'CHECKED_OUT':
      return 'Đã trả phòng';
    case 'CANCELLED':
      return 'Đã hủy';
    case 'NO_SHOW':
      return 'Không đến';
    default:
      return status;
  }
}

function isRoomAssigned(r: Reservation): boolean {
  return Boolean(r.assignedRoomId || r.roomId);
}

export const ReservationListPage: React.FC = () => {
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const { notify } = useNotification();
  const { user } = useAuth();
  const currentUserId = user?.id;

  // Modal states
  const [isBookingModalOpen, setIsBookingModalOpen] = useState(false);
  const [viewDetailRes, setViewDetailRes] = useState<Reservation | null>(null);

  // Pending idempotent actions persisted in sessionStorage (BR-90, BR-91, PR #37 R2/R3)
  const [pendingActions, setPendingActions] = useState<StoredReservationActionAttempt[]>(() =>
    pendingReservationActionStorage.load(currentUserId),
  );

  // Business Action Modals (G6, G7)
  const [editGuestRes, setEditGuestRes] = useState<Reservation | null>(null);
  const [rescheduleRes, setRescheduleRes] = useState<Reservation | null>(null);

  const [cancelRes, setCancelRes] = useState<Reservation | null>(null);
  const [cancelError, setCancelError] = useState<string | null>(null);
  const [cancelling, setCancelling] = useState(false);
  const [cancelHasUncertain, setCancelHasUncertain] = useState(false);
  // Review PR #37 vòng 4: lần gửi đầu nhận 401 là "chờ đăng nhập", không phải lần gửi chưa rõ kết quả.
  const [cancelAwaitingAuth, setCancelAwaitingAuth] = useState(false);
  const [cancelRetryMode, setCancelRetryMode] = useState<'none' | 'retry' | 'in_progress'>('none');
  const cancelAttemptRef = useRef<{ reservationId: string; key: string; savedAt?: number } | null>(null);
  const cancelInFlightRef = useRef(false);

  const [preAssignRes, setPreAssignRes] = useState<Reservation | null>(null);
  const [selectedRoomId, setSelectedRoomId] = useState('');
  const [preAssignError, setPreAssignError] = useState<string | null>(null);
  const [preAssigning, setPreAssigning] = useState(false);
  const preAssignInFlightRef = useRef(false);

  const [unassignRes, setUnassignRes] = useState<Reservation | null>(null);
  const [unassigning, setUnassigning] = useState(false);
  const unassignInFlightRef = useRef(false);

  // Filter & Search states
  const [activeTab, setActiveTab] = useState<'ALL' | 'CHECKED_IN' | 'PENDING_TODAY' | 'PENDING_PAYMENT' | 'CANCELLED'>('ALL');
  const [searchQuery, setSearchQuery] = useState('');
  const [dateRange, setDateRange] = useState<{ startDate: string; endDate: string }>({ startDate: '', endDate: '' });
  const [roomTypeFilter, setRoomTypeFilter] = useState('ALL');
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [currentPage, setCurrentPage] = useState(1);

  // Queries
  const reservationsQuery = useQuery({
    queryKey: ['reservations'],
    queryFn: reservationService.getReservations,
  });
  const { data: reservations = [] } = reservationsQuery;

  const roomsQuery = useQuery({
    queryKey: ['rooms'],
    queryFn: roomService.getRooms,
  });
  const { data: rooms = [] } = roomsQuery;

  useEffect(() => {
    setPendingActions(pendingReservationActionStorage.load(currentUserId));
  }, [currentUserId]);

  const rememberPendingAction = (
    attempt: Omit<StoredReservationActionAttempt, 'savedAt'> & { savedAt?: number },
  ): boolean => {
    const { items, persisted } = pendingReservationActionStorage.save(currentUserId, attempt);
    if (persisted) {
      setPendingActions(items);
    }
    return persisted;
  };

  const clearPendingAction = (reservationId: string) => {
    setPendingActions(pendingReservationActionStorage.remove(currentUserId, reservationId));
  };

  // Open helpers
  const openCancelModal = (reservation: Reservation) => {
    const latestPending = pendingReservationActionStorage.load(currentUserId);
    setPendingActions(latestPending);
    const matching = latestPending.find((item) => item.reservationId === reservation.id);

    setCancelError(null);
    if (matching && matching.action === 'cancel') {
      cancelAttemptRef.current = {
        reservationId: reservation.id,
        key: matching.key,
        savedAt: matching.savedAt,
      };
      setCancelHasUncertain(true);
      setCancelAwaitingAuth(matching.awaitingAuth === true);
      setCancelRetryMode('retry');
    } else {
      cancelAttemptRef.current = {
        reservationId: reservation.id,
        key: generateIdempotencyKey(),
      };
      setCancelHasUncertain(false);
      setCancelAwaitingAuth(false);
      setCancelRetryMode('none');
    }
    setCancelRes(reservation);
  };

  const openRescheduleModal = (reservation: Reservation) => {
    const latestPending = pendingReservationActionStorage.load(currentUserId);
    setPendingActions(latestPending);
    setRescheduleRes(reservation);
  };

  const closeCancelModal = () => {
    if (cancelling) return;
    cancelAttemptRef.current = null;
    setCancelRes(null);
    setCancelError(null);
    setCancelHasUncertain(false);
    setCancelAwaitingAuth(false);
    setCancelRetryMode('none');
  };

  const openPreAssignModal = (reservation: Reservation) => {
    setPreAssignError(null);
    setSelectedRoomId('');
    setPreAssignRes(reservation);
  };

  const cancelPendingRecord = cancelRes
    ? pendingActions.find((item) => item.reservationId === cancelRes.id)
    : undefined;
  const cancelBlockedByReschedule = Boolean(
    cancelPendingRecord && cancelPendingRecord.action === 'reschedule',
  );

  // Action Handlers
  const handleCancel = async () => {
    if (!cancelRes || cancelInFlightRef.current || cancelBlockedByReschedule) return;
    if (!cancelAttemptRef.current) {
      cancelAttemptRef.current = {
        reservationId: cancelRes.id,
        key: generateIdempotencyKey(),
      };
    }

    const attempt = cancelAttemptRef.current;
    // Bản ghi "chờ đăng nhập" (401 ở lần gửi đầu) được gửi lại cùng key, cùng body nhưng phân loại như lần gửi đầu.
    const wasUncertain = cancelHasUncertain && !cancelAwaitingAuth;

    // BR-90: Kiểm tra hạn 24 giờ ngay trước khi thử lại
    if (typeof attempt.savedAt === 'number' && isPendingReservationActionExpired(attempt.savedAt)) {
      clearPendingAction(cancelRes.id);
      cancelAttemptRef.current = {
        reservationId: cancelRes.id,
        key: generateIdempotencyKey(),
      };
      setCancelHasUncertain(false);
      setCancelAwaitingAuth(false);
      setCancelRetryMode('none');
      setCancelError(
        'Lần thao tác trước đã quá 24 giờ nên khóa không còn hiệu lực. Đã tải lại danh sách đơn.',
      );
      void queryClient.invalidateQueries({ queryKey: ['reservations'] });
      void queryClient.invalidateQueries({ queryKey: ['rooms'] });
      return;
    }

    if (typeof attempt.savedAt !== 'number') {
      attempt.savedAt = Date.now();
    }

    const attemptSnapshot: StoredReservationActionAttempt = {
      reservationId: cancelRes.id,
      action: 'cancel',
      key: attempt.key,
      body: null,
      savedAt: attempt.savedAt,
    };

    // Write-ahead vào sessionStorage trước khi gửi (BR-90, BR-91)
    const persisted = rememberPendingAction(attemptSnapshot);
    if (!persisted && !wasUncertain) {
      attempt.savedAt = undefined;
      setCancelError(
        'Không lưu được thông tin lần thao tác trên trình duyệt (sessionStorage bị chặn hoặc đầy). Chưa gửi yêu cầu để tránh mất khóa thanh toán.',
      );
      return;
    }

    cancelInFlightRef.current = true;
    setCancelling(true);
    setCancelError(null);
    try {
      const code = cancelRes.reservationCode;
      const result = await reservationService.cancelReservation(cancelRes.id, attempt.key);
      clearPendingAction(cancelRes.id);
      cancelAttemptRef.current = null;
      setCancelHasUncertain(false);
      setCancelAwaitingAuth(false);
      setCancelRetryMode('none');
      setCancelRes(null);
      setCancelError(null);
      await queryClient.invalidateQueries({ queryKey: ['reservations'] });
      await queryClient.invalidateQueries({ queryKey: ['rooms'] });
      const detailMessage = result.depositForfeited
        ? `Đã hoàn ${formatVnd(result.refundAmount)}. Cọc mất ${formatVnd(result.depositPaid)}.`
        : `Đã hoàn ${formatVnd(result.refundAmount)}.`;
      notify({
        title: `Đã hủy đơn ${code}`,
        message: detailMessage,
        type: 'warning',
        addToCenter: true,
      });
    } catch (err: unknown) {
      const { status, code, message } = extractApiError(err, 'Không thể hủy đơn đặt phòng.');
      // Quy tắc chốt ở PR #37: chỉ xóa lần gửi khi có 2xx, hết 24 giờ, hoặc lần gửi đầu gặp lỗi chắc chắn xảy ra
      // trước bước tiền (xem reservationActionOutcome.ts).
      const decision = classifyActionFailure({ status, code, wasUncertain });

      if (decision.keep) {
        // 401 khi chưa có gì mơ hồ: lưu là "chờ đăng nhập". Mọi trường hợp giữ khác: lần gửi chưa rõ kết quả.
        const awaitingAuthNow = decision.reason === 'auth' && !wasUncertain;
        rememberPendingAction(awaitingAuthNow ? { ...attemptSnapshot, awaitingAuth: true } : attemptSnapshot);
        setCancelAwaitingAuth(awaitingAuthNow);
        setCancelHasUncertain(true);
        setCancelRetryMode(decision.retryMode);
        const keptMessage = describeKeptFailure(decision, status, message, 'hủy');
        setCancelError(keptMessage);
        if (decision.reason !== 'in_progress') {
          notify({ title: 'Lỗi khi hủy đơn', message: keptMessage, type: 'error' });
        }
      } else if (status === 409) {
        // Lần gửi đầu nhận 409 xảy ra trước bước tiền (INVALID_OPERATION_STATE, ROOM_NOT_AVAILABLE)
        clearPendingAction(cancelRes.id);
        cancelAttemptRef.current = null;
        setCancelHasUncertain(false);
        setCancelAwaitingAuth(false);
        setCancelRetryMode('none');
        notify({ title: 'Lỗi khi hủy đơn', message, type: 'error' });
        queryClient.invalidateQueries({ queryKey: ['reservations'] });
        queryClient.invalidateQueries({ queryKey: ['rooms'] });
        setCancelRes(null);
        setCancelError(null);
      } else {
        // Lần gửi đầu nhận 400, 403, 404, 422 kiểm dữ liệu (trước bước tiền) -> xóa bản ghi, sinh key mới
        clearPendingAction(cancelRes.id);
        cancelAttemptRef.current = {
          reservationId: cancelRes.id,
          key: generateIdempotencyKey(),
        };
        setCancelHasUncertain(false);
        setCancelAwaitingAuth(false);
        setCancelRetryMode('none');
        setCancelError(message);
        notify({ title: 'Lỗi khi hủy đơn', message, type: 'error' });
      }
    } finally {
      cancelInFlightRef.current = false;
      setCancelling(false);
    }
  };

  const handlePreAssign = async () => {
    if (!preAssignRes || !selectedRoomId || preAssignInFlightRef.current) return;
    preAssignInFlightRef.current = true;
    setPreAssigning(true);
    setPreAssignError(null);
    try {
      const code = preAssignRes.reservationCode;
      const updated = await reservationService.preAssignRoom(preAssignRes.id, selectedRoomId);
      setPreAssignRes(null);
      setSelectedRoomId('');
      await queryClient.invalidateQueries({ queryKey: ['reservations'] });
      await queryClient.invalidateQueries({ queryKey: ['rooms'] });
      notify({
        title: 'Gán phòng trước thành công',
        message: `Đơn ${code} đã được gán Phòng ${updated.roomNumber || ''}.`,
        type: 'success',
        addToCenter: true,
      });
    } catch (err: unknown) {
      const { status, message } = extractApiError(err, 'Không thể gán phòng.');
      notify({ title: 'Lỗi khi gán phòng', message, type: 'error' });
      if (status === 409) {
        queryClient.invalidateQueries({ queryKey: ['reservations'] });
        queryClient.invalidateQueries({ queryKey: ['rooms'] });
        setPreAssignRes(null);
        setSelectedRoomId('');
      } else {
        setPreAssignError(message);
      }
    } finally {
      preAssignInFlightRef.current = false;
      setPreAssigning(false);
    }
  };

  const handleUnassign = async () => {
    if (!unassignRes || unassignInFlightRef.current) return;
    unassignInFlightRef.current = true;
    setUnassigning(true);
    try {
      const code = unassignRes.reservationCode;
      const oldRoomNumber = unassignRes.roomNumber;
      await reservationService.unassignRoom(unassignRes.id);
      setUnassignRes(null);
      await queryClient.invalidateQueries({ queryKey: ['reservations'] });
      await queryClient.invalidateQueries({ queryKey: ['rooms'] });
      notify({
        title: 'Đã bỏ gán phòng',
        message: `Đã bỏ gán ${oldRoomNumber ? `Phòng ${oldRoomNumber}` : 'phòng'} khỏi đơn ${code}.`,
        type: 'success',
        addToCenter: true,
      });
    } catch (err: unknown) {
      const { status, message } = extractApiError(err, 'Không thể bỏ gán phòng.');
      notify({ title: 'Lỗi khi bỏ gán phòng', message, type: 'error' });
      if (status === 409) {
        queryClient.invalidateQueries({ queryKey: ['reservations'] });
        queryClient.invalidateQueries({ queryKey: ['rooms'] });
        setUnassignRes(null);
      }
    } finally {
      unassignInFlightRef.current = false;
      setUnassigning(false);
    }
  };

  const eligiblePreAssignRooms = useMemo(() => {
    if (!preAssignRes || !preAssignRes.roomTypeId) return [];
    return rooms.filter(
      (r) => r.status === 'AVAILABLE' && r.roomTypeId === preAssignRes.roomTypeId,
    );
  }, [rooms, preAssignRes]);

  const handleExportExcel = () => {
    if (filteredReservations.length === 0) {
      notify({ title: 'Không có dữ liệu', message: 'Không có đơn đặt phòng phù hợp để xuất Excel.', type: 'warning' });
      return;
    }
    exportToExcel(
      'danh-sach-dat-phong',
      'Danh sách Đặt phòng HMS',
      [
        { header: 'Mã Đặt Phòng', accessor: (r) => r.reservationCode },
        { header: 'Khách Hàng', accessor: (r) => r.guestInfo.fullName },
        { header: 'Số Điện Thoại', accessor: (r) => r.guestInfo.phone },
        { header: 'Phòng', accessor: (r) => (r.roomNumber ? `Phòng ${r.roomNumber}` : 'Chưa gán') },
        { header: 'Hạng Phòng', accessor: (r) => r.roomType },
        { header: 'Ngày Nhận', accessor: (r) => r.checkInDate },
        { header: 'Ngày Trả', accessor: (r) => r.checkOutDate },
        { header: 'Tổng Tiền (VNĐ)', accessor: (r) => r.totalPrice ?? 0, isNumeric: true },
        { header: 'Trạng Thái', accessor: (r) => getStatusLabel(r.status) },
      ],
      filteredReservations,
    );
    notify({
      title: 'Xuất Excel thành công',
      message: `Đã xuất ${filteredReservations.length} đơn đặt phòng sang tệp bảng tính (.xls).`,
      type: 'success',
    });
  };

  const handleResetFilters = () => {
    setActiveTab('ALL');
    setSearchQuery('');
    setDateRange({ startDate: '', endDate: '' });
    setRoomTypeFilter('ALL');
    setStatusFilter('ALL');
    setCurrentPage(1);
  };

  // Tab counts
  const tabCounts = useMemo(() => ({
    ALL: reservations.length,
    CHECKED_IN: reservations.filter((r) => r.status === 'CHECKED_IN').length,
    PENDING_TODAY: reservations.filter((r) => r.status === 'CONFIRMED').length,
    PENDING_PAYMENT: reservations.filter((r) => r.depositPaid < (r.totalPrice ?? r.depositRequired)).length,
    CANCELLED: reservations.filter((r) => r.status === 'CANCELLED').length,
  }), [reservations]);

  // Filtered dataset
  const filteredReservations = useMemo(() => {
    return reservations.filter((r) => {
      if (activeTab === 'CHECKED_IN' && r.status !== 'CHECKED_IN') return false;
      if (activeTab === 'PENDING_TODAY' && r.status !== 'CONFIRMED') return false;
      if (activeTab === 'PENDING_PAYMENT' && r.depositPaid >= (r.totalPrice ?? r.depositRequired)) return false;
      if (activeTab === 'CANCELLED' && r.status !== 'CANCELLED') return false;

      if (searchQuery.trim()) {
        const q = searchQuery.toLowerCase();
        const codeMatch = r.reservationCode.toLowerCase().includes(q);
        const nameMatch = r.guestInfo.fullName.toLowerCase().includes(q);
        const roomMatch = (r.roomNumber || '').includes(q);
        if (!codeMatch && !nameMatch && !roomMatch) return false;
      }

      if (dateRange.startDate && r.checkInDate < dateRange.startDate) return false;
      if (dateRange.endDate && r.checkInDate > dateRange.endDate) return false;

      if (roomTypeFilter !== 'ALL' && r.roomType !== roomTypeFilter) return false;

      if (statusFilter !== 'ALL' && r.status !== statusFilter) return false;

      return true;
    });
  }, [reservations, activeTab, searchQuery, dateRange, roomTypeFilter, statusFilter]);

  const PAGE_SIZE = 8;
  useEffect(() => {
    setCurrentPage(1);
  }, [activeTab, searchQuery, dateRange, roomTypeFilter, statusFilter]);

  const totalPages = Math.max(1, Math.ceil(filteredReservations.length / PAGE_SIZE));
  const safePage = Math.min(currentPage, totalPages);
  const paginatedReservations = useMemo(() => {
    const start = (safePage - 1) * PAGE_SIZE;
    return filteredReservations.slice(start, start + PAGE_SIZE);
  }, [filteredReservations, safePage]);

  // Status Badge Renderer (BR-24: NO_SHOW has distinct label "Không đến" & color from "Đã hủy")
  const renderStatusBadge = (r: Reservation) => {
    const stylesByStatus: Record<ReservationStatus, { bg: string; color: string; label: string }> = {
      CANCELLED: { bg: '#fce8e6', color: '#c5221f', label: 'Đã hủy' },
      NO_SHOW: { bg: '#f3e8ff', color: '#6b21a8', label: 'Không đến' },
      CHECKED_IN: { bg: '#e6f4ea', color: '#137333', label: 'Đã nhận phòng' },
      CHECKED_OUT: { bg: '#f1f5f9', color: '#475569', label: 'Đã trả phòng' },
      CONFIRMED: { bg: '#e8f0fe', color: '#1a73e8', label: 'Đã xác nhận' },
    };
    const cfg = stylesByStatus[r.status] || stylesByStatus.CONFIRMED;
    return (
      <span
        data-status={r.status}
        style={{
          display: 'inline-flex',
          alignItems: 'center',
          gap: '6px',
          backgroundColor: cfg.bg,
          color: cfg.color,
          padding: '4px 10px',
          borderRadius: '20px',
          fontSize: '11.5px',
          fontWeight: 600,
          whiteSpace: 'nowrap',
        }}
      >
        <span style={{ width: '6px', height: '6px', borderRadius: '50%', backgroundColor: cfg.color }} />
        {cfg.label}
      </span>
    );
  };

  const queryState = renderQueryState(reservationsQuery, roomsQuery);
  if (queryState) return queryState;

  const iconButtonStyle: React.CSSProperties = {
    background: 'none',
    border: 'none',
    padding: '5px',
    cursor: 'pointer',
    color: '#73675e',
    borderRadius: '6px',
    display: 'inline-flex',
    alignItems: 'center',
    justifyContent: 'center',
    transition: 'background-color 0.14s ease, color 0.14s ease',
  };

  return (
    <div style={{ maxWidth: '1400px', margin: '0 auto', display: 'flex', flexDirection: 'column', gap: '20px' }}>
      {/* 1. TITLE BAR & MAIN ACTION BUTTONS */}
      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: '16px' }}>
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
            Quản lý đặt phòng
          </h1>
          <p
            style={{
              fontFamily: '"Inter", "Nimbus Sans", -apple-system, BlinkMacSystemFont, sans-serif',
              fontSize: '13.5px',
              color: '#73675e',
              margin: 0,
            }}
          >
            Theo dõi trạng thái đơn đặt phòng theo ngày, theo giờ và lịch biểu lưu trú.
          </p>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: '12px' }}>
          <button
            type="button"
            onClick={handleExportExcel}
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: '6px',
              padding: '9px 18px',
              backgroundColor: '#ffffff',
              border: '1px solid #d9d5cc',
              borderRadius: '8px',
              color: '#482e24',
              fontSize: '13px',
              fontWeight: 600,
              cursor: 'pointer',
              boxShadow: '0 1px 4px rgba(72, 46, 36, 0.04)',
              transition: 'background-color 0.15s ease',
            }}
          >
            <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
              <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" />
              <polyline points="7 10 12 15 17 10" />
              <line x1="12" y1="15" x2="12" y2="3" />
            </svg>
            Xuất Excel
          </button>

          <button
            type="button"
            onClick={() => setIsBookingModalOpen(true)}
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: '6px',
              padding: '9px 20px',
              backgroundColor: '#482e24',
              border: 'none',
              borderRadius: '8px',
              color: '#f8f5ec',
              fontSize: '13.5px',
              fontWeight: 600,
              cursor: 'pointer',
              boxShadow: '0 2px 8px rgba(72, 46, 36, 0.25)',
              transition: 'background-color 0.15s ease',
            }}
          >
            + Thêm đặt phòng
          </button>
        </div>
      </div>

      {/* 2. STATUS FILTER TABS */}
      <div className="hms-fade-up" style={{ display: 'flex', gap: '10px', flexWrap: 'wrap', alignItems: 'center' }}>
        <button
          type="button"
          onClick={() => setActiveTab('ALL')}
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: '8px',
            padding: '7px 16px',
            borderRadius: '24px',
            fontSize: '13px',
            fontWeight: 600,
            cursor: 'pointer',
            border: activeTab === 'ALL' ? 'none' : '1px solid #ede8de',
            backgroundColor: activeTab === 'ALL' ? '#301910' : '#ffffff',
            color: activeTab === 'ALL' ? '#ffffff' : '#482e24',
            boxShadow: '0 1px 4px rgba(72, 46, 36, 0.04)',
          }}
        >
          <span>Tất cả</span>
          <span
            style={{
              fontSize: '11px',
              fontWeight: 700,
              padding: '1px 7px',
              borderRadius: '12px',
              backgroundColor: activeTab === 'ALL' ? 'rgba(255, 255, 255, 0.2)' : '#f5efe6',
              color: activeTab === 'ALL' ? '#ffffff' : '#8c7a6b',
            }}
          >
            {tabCounts.ALL}
          </span>
        </button>

        <button
          type="button"
          onClick={() => setActiveTab('CHECKED_IN')}
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: '8px',
            padding: '7px 16px',
            borderRadius: '24px',
            fontSize: '13px',
            fontWeight: 600,
            cursor: 'pointer',
            border: activeTab === 'CHECKED_IN' ? 'none' : '1px solid #ede8de',
            backgroundColor: activeTab === 'CHECKED_IN' ? '#301910' : '#ffffff',
            color: activeTab === 'CHECKED_IN' ? '#ffffff' : '#482e24',
            boxShadow: '0 1px 4px rgba(72, 46, 36, 0.04)',
          }}
        >
          <span>Đang lưu trú / Đã nhận phòng</span>
          <span
            style={{
              fontSize: '11px',
              fontWeight: 700,
              padding: '1px 7px',
              borderRadius: '12px',
              backgroundColor: '#e6f4ea',
              color: '#137333',
            }}
          >
            {tabCounts.CHECKED_IN}
          </span>
        </button>

        <button
          type="button"
          onClick={() => setActiveTab('PENDING_TODAY')}
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: '8px',
            padding: '7px 16px',
            borderRadius: '24px',
            fontSize: '13px',
            fontWeight: 600,
            cursor: 'pointer',
            border: activeTab === 'PENDING_TODAY' ? 'none' : '1px solid #ede8de',
            backgroundColor: activeTab === 'PENDING_TODAY' ? '#301910' : '#ffffff',
            color: activeTab === 'PENDING_TODAY' ? '#ffffff' : '#482e24',
            boxShadow: '0 1px 4px rgba(72, 46, 36, 0.04)',
          }}
        >
          <span>Chờ nhận phòng hôm nay</span>
          <span
            style={{
              fontSize: '11px',
              fontWeight: 700,
              padding: '1px 7px',
              borderRadius: '12px',
              backgroundColor: '#fef7e0',
              color: '#b06000',
            }}
          >
            {tabCounts.PENDING_TODAY}
          </span>
        </button>

        <button
          type="button"
          onClick={() => setActiveTab('PENDING_PAYMENT')}
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: '8px',
            padding: '7px 16px',
            borderRadius: '24px',
            fontSize: '13px',
            fontWeight: 600,
            cursor: 'pointer',
            border: activeTab === 'PENDING_PAYMENT' ? 'none' : '1px solid #ede8de',
            backgroundColor: activeTab === 'PENDING_PAYMENT' ? '#301910' : '#ffffff',
            color: activeTab === 'PENDING_PAYMENT' ? '#ffffff' : '#482e24',
            boxShadow: '0 1px 4px rgba(72, 46, 36, 0.04)',
          }}
        >
          <span>Chờ thanh toán / cọc</span>
          <span
            style={{
              fontSize: '11px',
              fontWeight: 700,
              padding: '1px 7px',
              borderRadius: '12px',
              backgroundColor: '#e8f0fe',
              color: '#1a73e8',
            }}
          >
            {tabCounts.PENDING_PAYMENT}
          </span>
        </button>

        <button
          type="button"
          onClick={() => setActiveTab('CANCELLED')}
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: '8px',
            padding: '7px 16px',
            borderRadius: '24px',
            fontSize: '13px',
            fontWeight: 600,
            cursor: 'pointer',
            border: activeTab === 'CANCELLED' ? 'none' : '1px solid #ede8de',
            backgroundColor: activeTab === 'CANCELLED' ? '#301910' : '#ffffff',
            color: activeTab === 'CANCELLED' ? '#ffffff' : '#482e24',
            boxShadow: '0 1px 4px rgba(72, 46, 36, 0.04)',
          }}
        >
          <span>Đã hủy</span>
          <span
            style={{
              fontSize: '11px',
              fontWeight: 700,
              padding: '1px 7px',
              borderRadius: '12px',
              backgroundColor: '#fce8e6',
              color: '#c5221f',
            }}
          >
            {tabCounts.CANCELLED}
          </span>
        </button>
      </div>

      {/* 3. SEARCH & FILTER CONTROLS BAR */}
      <div
        className="hms-fade-up"
        style={{
          animationDelay: '80ms',
          display: 'flex',
          gap: '12px',
          alignItems: 'center',
          flexWrap: 'wrap',
        }}
      >
        <SearchInput
          value={searchQuery}
          onChange={setSearchQuery}
          placeholder="Tìm kiếm mã, khách hàng..."
        />

        <LuxuryDateRangePicker
          variant="filter"
          startDate={dateRange.startDate}
          endDate={dateRange.endDate}
          onChange={setDateRange}
          placeholder="Tất cả thời gian"
          presets={[
            { label: 'Tháng 10/2026', startDate: '2026-10-01', endDate: '2026-10-31' },
            { label: 'Tháng 11/2026', startDate: '2026-11-01', endDate: '2026-11-30' },
          ]}
          containerStyle={{ minWidth: '220px' }}
        />

        <LuxurySelect
          variant="filter"
          value={roomTypeFilter}
          onChange={(e) => setRoomTypeFilter(e.target.value)}
          options={[
            { value: 'ALL', label: 'Tất cả loại phòng' },
            ...Array.from(new Set(rooms.map((room) => room.type)), (type) => ({ value: type, label: type })),
          ]}
        />

        <LuxurySelect
          variant="filter"
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value)}
          options={[
            { value: 'ALL', label: 'Tất cả trạng thái' },
            { value: 'CONFIRMED', label: 'Đã xác nhận' },
            { value: 'CHECKED_IN', label: 'Đã nhận phòng' },
            { value: 'CHECKED_OUT', label: 'Đã trả phòng' },
            { value: 'CANCELLED', label: 'Đã hủy' },
            { value: 'NO_SHOW', label: 'Không đến' },
          ]}
        />

        <button
          type="button"
          onClick={handleResetFilters}
          title="Tải lại / Xóa bộ lọc"
          style={{
            width: '38px',
            height: '38px',
            borderRadius: '8px',
            border: '1px solid #ede8de',
            backgroundColor: '#faf7f2',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            color: '#482e24',
            cursor: 'pointer',
          }}
        >
          <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
            <polyline points="23 4 23 10 17 10" />
            <path d="M20.49 15a9 9 0 1 1-2.12-9.36L23 10" />
          </svg>
        </button>
      </div>

      {/* 4. MAIN DATA TABLE */}
      <div
        className="hms-fade-up"
        style={{
          animationDelay: '150ms',
          backgroundColor: '#ffffff',
          borderRadius: '12px',
          border: '1px solid #ede8de',
          boxShadow: '0 2px 8px rgba(72, 46, 36, 0.03)',
          overflow: 'hidden',
        }}
      >
        <div className="hms-table-scroll">
          <table style={{ width: '100%', borderCollapse: 'collapse', textAlign: 'left', minWidth: '920px' }}>
            <thead>
              <tr style={{ backgroundColor: '#f5efe6', borderBottom: '1px solid #ede8de' }}>
                <th style={{ padding: '12px 16px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                  MÃ ĐẶT PHÒNG
                </th>
                <th style={{ padding: '12px 16px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                  KHÁCH HÀNG
                </th>
                <th style={{ padding: '12px 16px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                  PHÒNG
                </th>
                <th style={{ padding: '12px 16px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                  NGÀY NHẬN
                </th>
                <th style={{ padding: '12px 16px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                  NGÀY TRẢ
                </th>
                <th style={{ padding: '12px 16px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                  TỔNG TIỀN
                </th>
                <th style={{ padding: '12px 16px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px' }}>
                  TRẠNG THÁI
                </th>
                <th style={{ padding: '12px 16px', fontSize: '11px', fontWeight: 700, color: '#8c7a6b', textTransform: 'uppercase', letterSpacing: '0.6px', textAlign: 'right' }}>
                  THAO TÁC
                </th>
              </tr>
            </thead>
            <tbody>
              {paginatedReservations.length === 0 ? (
                <tr>
                  <td colSpan={8} style={{ padding: '40px', textAlign: 'center', color: '#8c7a6b', fontSize: '13px' }}>
                    {reservations.length ? 'Không tìm thấy đơn đặt phòng nào phù hợp với bộ lọc.' : 'Chưa có đơn đặt phòng.'}
                  </td>
                </tr>
              ) : (
                paginatedReservations.map((r, rowIdx) => {
                  const assigned = isRoomAssigned(r);
                  const canCancel = r.status === 'CONFIRMED';
                  // Review PR #37 vòng 2: đơn đã CANCELLED nhưng còn lần hủy chưa xác nhận (phản hồi bị mất) thì cho gửi lại
                  // bằng key đã lưu để lấy kết quả hoàn cọc (BR-90 trả lại kết quả cũ).
                  const canCheckCancelResult =
                    r.status === 'CANCELLED' &&
                    pendingActions.some((item) => item.reservationId === r.id && item.action === 'cancel');
                  const canReschedule = r.status === 'CONFIRMED' && r.bookingType === 'NIGHTLY';
                  const canEditGuest = r.status === 'CONFIRMED' || r.status === 'CHECKED_IN';
                  const canPreAssign = r.status === 'CONFIRMED' && !assigned;
                  const canUnassign = r.status === 'CONFIRMED' && assigned;

                  return (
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
                      <td style={{ padding: '14px 16px', fontWeight: 700, color: '#482e24', fontSize: '13px' }}>
                        {r.reservationCode}
                      </td>

                      <td style={{ padding: '14px 16px' }}>
                        <div style={{ fontWeight: 700, color: '#482e24', fontSize: '13.5px' }}>
                          {r.guestInfo.fullName}
                        </div>
                        <div style={{ fontSize: '11.5px', color: '#8c7a6b', marginTop: '2px' }}>
                          {r.guestInfo.phone}
                        </div>
                      </td>

                      <td style={{ padding: '14px 16px', color: '#482e24', fontSize: '13px' }}>
                        {r.roomNumber ? `Phòng ${r.roomNumber}` : <i style={{ color: '#ac9d8f' }}>Chưa gán</i>}
                      </td>

                      <td style={{ padding: '14px 16px', color: '#482e24', fontSize: '13px' }}>
                        {r.checkInDate.split('-').reverse().join('/')}
                      </td>

                      <td style={{ padding: '14px 16px', color: '#482e24', fontSize: '13px' }}>
                        {r.checkOutDate.split('-').reverse().join('/')}
                      </td>

                      <td style={{ padding: '14px 16px', fontWeight: 700, color: '#482e24', fontSize: '13.5px' }}>
                        {formatVnd(r.totalPrice)}
                      </td>

                      <td style={{ padding: '14px 16px' }}>
                        {renderStatusBadge(r)}
                      </td>

                      <td style={{ padding: '14px 16px', textAlign: 'right' }}>
                        <div style={{ display: 'inline-flex', alignItems: 'center', gap: '4px' }}>
                          {canEditGuest && (
                            <button
                              type="button"
                              title="Sửa khách"
                              aria-label="Sửa khách"
                              onClick={() => setEditGuestRes(r)}
                              style={iconButtonStyle}
                            >
                              <Pencil size={15} />
                            </button>
                          )}

                          {canReschedule && (
                            <button
                              type="button"
                              title="Đổi lịch"
                              aria-label="Đổi lịch"
                              onClick={() => openRescheduleModal(r)}
                              style={iconButtonStyle}
                            >
                              <CalendarClock size={15} />
                            </button>
                          )}

                          {canPreAssign && (
                            <button
                              type="button"
                              title="Gán phòng trước"
                              aria-label="Gán phòng trước"
                              onClick={() => openPreAssignModal(r)}
                              style={iconButtonStyle}
                            >
                              <DoorOpen size={15} />
                            </button>
                          )}

                          {canUnassign && (
                            <button
                              type="button"
                              title="Bỏ gán phòng"
                              aria-label="Bỏ gán phòng"
                              onClick={() => setUnassignRes(r)}
                              style={iconButtonStyle}
                            >
                              <DoorClosed size={15} />
                            </button>
                          )}

                          {canCancel && (
                            <button
                              type="button"
                              title="Hủy đơn"
                              aria-label="Hủy đơn"
                              onClick={() => openCancelModal(r)}
                              style={{ ...iconButtonStyle, color: '#ba1a1a' }}
                            >
                              <XCircle size={15} />
                            </button>
                          )}

                          {canCheckCancelResult && (
                            <button
                              type="button"
                              title="Kiểm tra kết quả hủy"
                              aria-label="Kiểm tra kết quả hủy"
                              onClick={() => openCancelModal(r)}
                              style={{ ...iconButtonStyle, color: '#92400e' }}
                            >
                              <XCircle size={15} />
                            </button>
                          )}

                          <button
                            type="button"
                            title="Xem chi tiết đơn đặt phòng"
                            aria-label="Xem chi tiết đơn đặt phòng"
                            onClick={() => setViewDetailRes(r)}
                            style={iconButtonStyle}
                          >
                            <Eye size={16} />
                          </button>

                          <button
                            type="button"
                            title="Bảng kê & Thanh toán"
                            aria-label="Bảng kê & Thanh toán"
                            onClick={() => navigate('/billing')}
                            style={iconButtonStyle}
                          >
                            <CreditCard size={16} />
                          </button>
                        </div>
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>

        <Pagination
          currentPage={safePage}
          totalItems={filteredReservations.length}
          pageSize={PAGE_SIZE}
          itemLabel="đơn đặt phòng"
          onPageChange={setCurrentPage}
        />
      </div>

      {/* Modal 1: Tạo đặt phòng mới (FE-03 BookingForm — giữ nguyên hợp đồng) */}
      {isBookingModalOpen && (
        <BookingForm
          rooms={rooms}
          isOpen={isBookingModalOpen}
          initialReservation={null}
          onClose={() => setIsBookingModalOpen(false)}
          onReservationsChanged={() => {
            queryClient.invalidateQueries({ queryKey: ['reservations'] });
            queryClient.invalidateQueries({ queryKey: ['rooms'] });
          }}
        />
      )}

      {/* Modal 2: Xem chi tiết đơn */}
      <Modal
        isOpen={Boolean(viewDetailRes)}
        onClose={() => setViewDetailRes(null)}
        title={`Chi tiết Đơn ${viewDetailRes?.reservationCode || ''}`}
        badge={viewDetailRes ? getStatusLabel(viewDetailRes.status) : undefined}
        maxWidth="560px"
        footer={
          viewDetailRes && (
            <>
              {(viewDetailRes.status === 'CONFIRMED' || viewDetailRes.status === 'CHECKED_IN') && (
                <Button
                  type="button"
                  variant="outline"
                  icon={<Pencil size={14} />}
                  onClick={() => {
                    const target = viewDetailRes;
                    setViewDetailRes(null);
                    setEditGuestRes(target);
                  }}
                >
                  Sửa khách
                </Button>
              )}
              {viewDetailRes.status === 'CONFIRMED' && viewDetailRes.bookingType === 'NIGHTLY' && (
                <Button
                  type="button"
                  variant="outline"
                  icon={<CalendarClock size={14} />}
                  onClick={() => {
                    const target = viewDetailRes;
                    setViewDetailRes(null);
                    openRescheduleModal(target);
                  }}
                >
                  Đổi lịch
                </Button>
              )}
              {viewDetailRes.status === 'CONFIRMED' && !isRoomAssigned(viewDetailRes) && (
                <Button
                  type="button"
                  variant="outline"
                  icon={<DoorOpen size={14} />}
                  onClick={() => {
                    const target = viewDetailRes;
                    setViewDetailRes(null);
                    openPreAssignModal(target);
                  }}
                >
                  Gán phòng trước
                </Button>
              )}
              {viewDetailRes.status === 'CONFIRMED' && isRoomAssigned(viewDetailRes) && (
                <Button
                  type="button"
                  variant="outline"
                  icon={<DoorClosed size={14} />}
                  onClick={() => {
                    const target = viewDetailRes;
                    setViewDetailRes(null);
                    setUnassignRes(target);
                  }}
                >
                  Bỏ gán phòng
                </Button>
              )}
              {viewDetailRes.status === 'CONFIRMED' && (
                <Button
                  type="button"
                  variant="danger"
                  icon={<XCircle size={14} />}
                  onClick={() => {
                    const target = viewDetailRes;
                    setViewDetailRes(null);
                    openCancelModal(target);
                  }}
                >
                  Hủy đơn
                </Button>
              )}
              <Button
                type="button"
                variant="primary"
                icon={<CreditCard size={14} />}
                onClick={() => {
                  setViewDetailRes(null);
                  navigate('/billing');
                }}
              >
                Bảng kê &amp; Thanh toán
              </Button>
              <Button type="button" variant="outline" onClick={() => setViewDetailRes(null)}>
                Đóng
              </Button>
            </>
          )
        }
      >
        {viewDetailRes && (
          <ModalSection title="Thông tin đặt phòng">
            <div style={{ display: 'flex', flexDirection: 'column', gap: '8px', fontSize: '13px', color: '#362118' }}>
              <div>Khách hàng: <b>{viewDetailRes.guestInfo.fullName}</b> {viewDetailRes.vipGuest ? ' - VIP' : ''}</div>
              <div>Số điện thoại: <b>{viewDetailRes.guestInfo.phone}</b></div>
              <div>Email: <b>{viewDetailRes.guestInfo.email || 'Không có'}</b></div>
              <div>Loại hình: <b>{viewDetailRes.bookingType === 'HOURLY' ? 'Theo giờ' : 'Theo đêm'}</b></div>
              <div>Phòng gán: <b>{viewDetailRes.roomNumber ? `Phòng ${viewDetailRes.roomNumber} - ${viewDetailRes.roomType}` : `Chưa gán - ${viewDetailRes.roomType}`}</b></div>
              <div>
                Thời gian:{' '}
                <b>
                  {viewDetailRes.checkInDate.split('-').reverse().join('/')} &rarr;{' '}
                  {viewDetailRes.checkOutDate.split('-').reverse().join('/')}
                  {viewDetailRes.bookingType === 'HOURLY' && viewDetailRes.hourlyStartTime
                    ? ` • ${viewDetailRes.hourlyStartTime} - ${viewDetailRes.hourlyDurationHours || 2} giờ`
                    : ''}
                </b>
              </div>
              <div>
                Số khách: <b>{viewDetailRes.adultCount} người lớn, {viewDetailRes.child6to11Count} trẻ em 6-11t, {viewDetailRes.childUnder6Count} trẻ em &lt;6t</b>
              </div>
              <div>Mã khuyến mãi: <b>{viewDetailRes.snapVoucherCode || 'Không có'}</b></div>
              {viewDetailRes.notes && (
                <div>Ghi chú: <b>{viewDetailRes.notes}</b></div>
              )}
              <div>Tổng tiền phòng: <b>{formatVnd(viewDetailRes.totalPrice)}</b></div>
              <div>Cọc yêu cầu: <b>{formatVnd(viewDetailRes.depositRequired)}</b></div>
              <div>Cọc đã đóng: <b>{formatVnd(viewDetailRes.depositPaid)}</b></div>
              {/* GET /reservations không trả depositForfeited. Theo OPEN-32, cọc mất của đơn NO_SHOW (BR-24) hoặc
                  CANCELLED chính là depositPaid còn lại sau khi hoàn, nên không dựa vào cờ để hiển thị. */}
              {(viewDetailRes.status === 'NO_SHOW' ||
                (viewDetailRes.status === 'CANCELLED' && (viewDetailRes.depositForfeited || viewDetailRes.depositPaid > 0))) && (
                <div style={{ color: '#991b1b' }}>
                  Cọc mất: <b>{formatVnd(viewDetailRes.depositPaid)}</b>
                </div>
              )}
              <div>Trạng thái đơn: <b>{getStatusLabel(viewDetailRes.status)}</b></div>
            </div>
          </ModalSection>
        )}
      </Modal>

      {/* Modal 3: Hủy đơn đặt phòng (BR-21, BR-22, BR-23, BR-90) */}
      <Modal
        isOpen={Boolean(cancelRes)}
        onClose={closeCancelModal}
        title={`Xác Nhận Hủy Đơn ${cancelRes?.reservationCode || ''}`}
        subtitle="Chính sách hoàn tiền cọc áp dụng tự động theo thời điểm hủy"
        maxWidth="480px"
        footer={
          <>
            <Button
              type="button"
              variant="outline"
              disabled={cancelling}
              onClick={closeCancelModal}
            >
              Giữ đơn
            </Button>
            {cancelBlockedByReschedule && cancelRes ? (
              <Button
                type="button"
                variant="primary"
                onClick={() => {
                  const target = cancelRes;
                  closeCancelModal();
                  openRescheduleModal(target);
                }}
              >
                Mở lại đổi lịch
              </Button>
            ) : (
              <Button
                type="button"
                variant={cancelRetryMode !== 'none' ? 'primary' : 'danger'}
                isLoading={cancelling}
                onClick={handleCancel}
              >
                {cancelRetryMode === 'in_progress'
                  ? 'Kiểm tra lại'
                  : cancelRetryMode === 'retry'
                    ? 'Thử lại'
                    : 'Xác nhận Hủy phòng'}
              </Button>
            )}
          </>
        }
      >
        {cancelBlockedByReschedule && (
          <div
            role="alert"
            style={{
              padding: '10px 14px',
              borderRadius: '8px',
              backgroundColor: '#fef3c7',
              border: '1px solid #fde68a',
              color: '#92400e',
              fontSize: '13px',
              fontWeight: 500,
            }}
          >
            Đơn đang có lần đổi lịch chưa rõ kết quả, hãy thử lại thao tác đó trước.
          </div>
        )}
        {cancelHasUncertain && cancelAwaitingAuth && !cancelBlockedByReschedule && (
          <div
            role="status"
            style={{
              padding: '10px 14px',
              borderRadius: '8px',
              backgroundColor: '#fef3c7',
              border: '1px solid #fde68a',
              color: '#92400e',
              fontSize: '13px',
              fontWeight: 500,
            }}
          >
            Lần hủy trước bị từ chối vì phiên đăng nhập đã hết nên chưa được xử lý. Bấm &quot;Thử lại&quot; để gửi lại đúng yêu cầu cũ.
          </div>
        )}
        {cancelHasUncertain && !cancelAwaitingAuth && !cancelBlockedByReschedule && (
          <div
            role="status"
            style={{
              padding: '10px 14px',
              borderRadius: '8px',
              backgroundColor: '#fef3c7',
              border: '1px solid #fde68a',
              color: '#92400e',
              fontSize: '13px',
              fontWeight: 500,
            }}
          >
            Lần hủy trước chưa có kết quả xác nhận. Bấm &quot;{cancelRetryMode === 'in_progress' ? 'Kiểm tra lại' : 'Thử lại'}&quot; để gửi lại đúng khóa cũ.
          </div>
        )}
        {cancelError && (
          <div
            role="alert"
            style={{
              padding: '10px 12px',
              borderRadius: '8px',
              backgroundColor: '#fef2f2',
              border: '1px solid #fecaca',
              color: '#991b1b',
              fontSize: '13px',
            }}
          >
            {cancelError}
          </div>
        )}
        <div
          style={{
            padding: '12px 14px',
            backgroundColor: '#fef2f2',
            border: '1px solid #fecaca',
            borderRadius: '10px',
            fontSize: '13px',
            color: '#991b1b',
            lineHeight: 1.5,
          }}
        >
          ≥ 24 giờ trước 14:00 ngày nhận phòng hoàn 100%; 12–24 giờ hoàn 50%; dưới 12 giờ hoặc sau giờ nhận phòng không hoàn.
        </div>
      </Modal>

      {/* Modal 4: Sửa thông tin khách (BR-27, BR-09) */}
      <EditGuestModal
        reservation={editGuestRes}
        onClose={() => setEditGuestRes(null)}
      />

      {/* Modal 5: Đổi lịch đặt phòng (BR-25, BR-90) */}
      <RescheduleModal
        reservation={rescheduleRes}
        pendingAction={
          rescheduleRes
            ? pendingActions.find((item) => item.reservationId === rescheduleRes.id)
            : undefined
        }
        onPendingAction={rememberPendingAction}
        onPendingActionResolved={clearPendingAction}
        onSwitchToCancel={(target) => {
          setRescheduleRes(null);
          openCancelModal(target);
        }}
        onClose={() => setRescheduleRes(null)}
      />

      {/* Modal 6: Gán phòng trước (BR-08) */}
      <Modal
        isOpen={Boolean(preAssignRes)}
        onClose={() => {
          if (!preAssigning) {
            setPreAssignRes(null);
            setPreAssignError(null);
          }
        }}
        title={`Gán Phòng Trước Cho Đơn ${preAssignRes?.reservationCode || ''}`}
        subtitle={`Chọn phòng khả dụng thuộc hạng ${preAssignRes?.roomType || ''} để gán trước cho khách`}
        maxWidth="460px"
        footer={
          <>
            <Button
              type="button"
              variant="outline"
              disabled={preAssigning}
              onClick={() => {
                setPreAssignRes(null);
                setPreAssignError(null);
              }}
            >
              Hủy
            </Button>
            <Button
              type="button"
              variant="primary"
              disabled={!selectedRoomId || preAssigning}
              isLoading={preAssigning}
              onClick={handlePreAssign}
            >
              Xác nhận gán phòng
            </Button>
          </>
        }
      >
        {preAssignError && (
          <div
            role="alert"
            style={{
              padding: '10px 12px',
              borderRadius: '8px',
              backgroundColor: '#fef2f2',
              border: '1px solid #fecaca',
              color: '#991b1b',
              fontSize: '13px',
            }}
          >
            {preAssignError}
          </div>
        )}
        {preAssignRes && (
          <LuxurySelect
            label="Chọn phòng trống"
            requiredMark
            value={selectedRoomId}
            disabled={preAssigning}
            onChange={(e) => setSelectedRoomId(e.target.value)}
            options={[
              { value: '', label: '-- Chọn phòng trống --' },
              ...eligiblePreAssignRooms.map((r) => ({
                value: r.id,
                label: `Phòng ${r.roomNumber} - Tầng ${r.floor} - ${r.type}`,
              })),
            ]}
          />
        )}
      </Modal>

      {/* Modal 7: Xác nhận bỏ gán phòng (BR-08) */}
      <Modal
        isOpen={Boolean(unassignRes)}
        onClose={() => {
          if (!unassigning) setUnassignRes(null);
        }}
        title={`Bỏ gán phòng - ${unassignRes?.reservationCode || ''}`}
        subtitle="Phòng sẽ được trả về trạng thái Trống (AVAILABLE)."
        maxWidth="440px"
        footer={
          <>
            <Button type="button" variant="outline" disabled={unassigning} onClick={() => setUnassignRes(null)}>
              Hủy
            </Button>
            <Button type="button" variant="danger" isLoading={unassigning} onClick={handleUnassign}>
              Xác nhận bỏ gán
            </Button>
          </>
        }
      >
        {unassignRes && (
          <p style={{ margin: 0, fontSize: '13.5px', color: '#362118', lineHeight: 1.5 }}>
            Bạn có chắc chắn muốn bỏ gán <b>{unassignRes.roomNumber ? `Phòng ${unassignRes.roomNumber}` : 'phòng hiện tại'}</b> khỏi đơn{' '}
            <b>{unassignRes.reservationCode}</b>?
          </p>
        )}
      </Modal>
    </div>
  );
};
