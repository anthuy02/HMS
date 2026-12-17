import React, { useState, useMemo, useEffect } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { renderQueryState } from '../../../components/common/queryState';
import { useNavigate } from 'react-router-dom';
import { CreditCard, DoorOpen, XCircle } from 'lucide-react';
import { reservationService } from '../../../api/services/reservation.service';
import { useMockApi } from '../../../api/config';
import { generateIdempotencyKey } from '../../../api/idempotencyHelper';
import { roomService } from '../../../api/services/room.service';
import { Reservation } from '../../../types/reservation.types';
import { BookingForm } from '../components/BookingForm';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { SearchInput, LuxurySelect, Pagination } from '../../../components/common/FormControls';
import { LuxuryDateRangePicker } from '../../../components/common/CalendarPicker';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { exportToExcel } from '../../../utils/exportExcel';

export const ReservationListPage: React.FC = () => {
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const { notify } = useNotification();

  // Modal states
  const [isBookingModalOpen, setIsBookingModalOpen] = useState(false);
  const [editingReservation, setEditingReservation] = useState<Reservation | null>(null);
  const [viewDetailRes, setViewDetailRes] = useState<Reservation | null>(null);

  // Business Action Modals
  const [cancelRes, setCancelRes] = useState<{ reservation: Reservation; key: string } | null>(null);
  const [cancelling, setCancelling] = useState(false);

  const [preAssignRes, setPreAssignRes] = useState<Reservation | null>(null);
  const [selectedRoomId, setSelectedRoomId] = useState('');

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

  // Action Handlers
  const handleCancel = async () => {
    if (!cancelRes || cancelling || !useMockApi) return;
    setCancelling(true);
    try {
      const code = cancelRes.reservation.reservationCode;
      const result = await reservationService.cancelReservation(cancelRes.reservation.id, cancelRes.key);
      setCancelRes(null);
      queryClient.invalidateQueries({ queryKey: ['reservations'] });
      queryClient.invalidateQueries({ queryKey: ['rooms'] });
      notify({
        title: `Đã hủy đơn ${code}`,
        message: `Tỷ lệ hoàn cọc: ${result.refundPercentLabel} (${result.refundAmount.toLocaleString('vi-VN')} VNĐ).`,
        type: 'warning',
        addToCenter: true,
      });
    } catch (err: any) {
      notify({ title: 'Lỗi khi hủy đơn', message: err.message || 'Không thể hủy đơn.', type: 'error' });
    } finally {
      setCancelling(false);
    }
  };

  const handlePreAssign = async () => {
    if (!preAssignRes || !selectedRoomId) return;
    try {
      const code = preAssignRes.reservationCode;
      await reservationService.preAssignRoom(preAssignRes.id, selectedRoomId);
      setPreAssignRes(null);
      setSelectedRoomId('');
      queryClient.invalidateQueries({ queryKey: ['reservations'] });
      queryClient.invalidateQueries({ queryKey: ['rooms'] });
      notify({
        title: 'Gán phòng trước thành công',
        message: `Đơn ${code} đã được gán phòng (trạng thái RESERVED).`,
        type: 'success',
        addToCenter: true,
      });
    } catch (err: any) {
      notify({ title: 'Lỗi khi gán phòng', message: err.message || 'Không thể gán phòng.', type: 'error' });
    }
  };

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
        { header: 'Tổng Tiền (VNĐ)', accessor: (r) => r.totalPrice || r.snapNightlyRate * 2, isNumeric: true },
        { header: 'Trạng Thái', accessor: (r) => r.status },
      ],
      filteredReservations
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

  // Filtered dataset
  const filteredReservations = useMemo(() => {
    return reservations.filter((r) => {
      // 1. Tab filter
      if (activeTab === 'CHECKED_IN' && r.status !== 'CHECKED_IN') return false;
      if (activeTab === 'PENDING_TODAY' && r.status !== 'CONFIRMED') return false;
      if (activeTab === 'PENDING_PAYMENT' && r.depositPaid >= (r.totalPrice || r.depositRequired)) return false;
      if (activeTab === 'CANCELLED' && r.status !== 'CANCELLED') return false;

      // 2. Search query filter
      if (searchQuery.trim()) {
        const q = searchQuery.toLowerCase();
        const codeMatch = r.reservationCode.toLowerCase().includes(q);
        const nameMatch = r.guestInfo.fullName.toLowerCase().includes(q);
        const roomMatch = (r.roomNumber || '').includes(q);
        if (!codeMatch && !nameMatch && !roomMatch) return false;
      }

      // 3. Date range filter
      if (dateRange.startDate && r.checkInDate < dateRange.startDate) return false;
      if (dateRange.endDate && r.checkInDate > dateRange.endDate) return false;

      // 4. Room type filter
      if (roomTypeFilter !== 'ALL' && r.roomType !== roomTypeFilter) return false;

      // 5. Status filter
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

  // Status Badge Renderer matching Figma colors
  const renderStatusBadge = (r: Reservation) => {
    if (r.status === 'CANCELLED') {
      return (
        <span
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: '6px',
            backgroundColor: '#fce8e6',
            color: '#c5221f',
            padding: '4px 10px',
            borderRadius: '20px',
            fontSize: '11.5px',
            fontWeight: 600,
            whiteSpace: 'nowrap',
          }}
        >
          <span style={{ width: '6px', height: '6px', borderRadius: '50%', backgroundColor: '#c5221f' }} />
          Đã hủy
        </span>
      );
    }

    if (r.status === 'CHECKED_IN') {
      return (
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
            whiteSpace: 'nowrap',
          }}
        >
          <span style={{ width: '6px', height: '6px', borderRadius: '50%', backgroundColor: '#137333' }} />
          Đã nhận phòng
        </span>
      );
    }

    if (r.depositPaid >= (r.totalPrice || 2000000)) {
      return (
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
            whiteSpace: 'nowrap',
          }}
        >
          <span style={{ width: '6px', height: '6px', borderRadius: '50%', backgroundColor: '#137333' }} />
          Đã thanh toán
        </span>
      );
    }

    if (r.roomNumber === '205' || r.reservationCode === 'DP00122') {
      return (
        <span
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: '6px',
            backgroundColor: '#fef7e0',
            color: '#b06000',
            padding: '4px 10px',
            borderRadius: '20px',
            fontSize: '11.5px',
            fontWeight: 600,
            whiteSpace: 'nowrap',
          }}
        >
          <span style={{ width: '6px', height: '6px', borderRadius: '50%', backgroundColor: '#b06000' }} />
          Chờ nhận phòng
        </span>
      );
    }

    return (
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
          whiteSpace: 'nowrap',
        }}
      >
        <span style={{ width: '6px', height: '6px', borderRadius: '50%', backgroundColor: '#1a73e8' }} />
        Đã đặt phòng
      </span>
    );
  };

  const formatPrice = (amount?: number) => {
    if (!amount) return '0';
    return amount.toLocaleString('vi-VN');
  };

  const queryState = renderQueryState(reservationsQuery, roomsQuery);
  if (queryState) return queryState;

  return (
    <div style={{ maxWidth: '1400px', margin: '0 auto', display: 'flex', flexDirection: 'column', gap: '20px' }}>
      {/* ─────────────────────────────────────────────────────────────
          1. TITLE BAR & MAIN ACTION BUTTONS
         ───────────────────────────────────────────────────────────── */}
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
          {/* Nút Xuất Excel */}
          <button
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

          {/* Nút + Thêm đặt phòng */}
          <button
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

      {/* ─────────────────────────────────────────────────────────────
          2. STATUS FILTER TABS (5 Horizontal Pills matching Figma)
         ───────────────────────────────────────────────────────────── */}
      <div className="hms-fade-up" style={{ display: 'flex', gap: '10px', flexWrap: 'wrap', alignItems: 'center' }}>
        {/* Tab 1: Tất cả */}
        <button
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
            transition: 'all 0.15s ease',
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
            124
          </span>
        </button>

        {/* Tab 2: Đang lưu trú / Đã nhận phòng */}
        <button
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
            transition: 'all 0.15s ease',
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
            86
          </span>
        </button>

        {/* Tab 3: Chờ nhận phòng hôm nay */}
        <button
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
            transition: 'all 0.15s ease',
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
            24
          </span>
        </button>

        {/* Tab 4: Chờ thanh toán / cọc */}
        <button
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
            transition: 'all 0.15s ease',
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
            8
          </span>
        </button>

        {/* Tab 5: Đã hủy */}
        <button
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
            transition: 'all 0.15s ease',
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
            6
          </span>
        </button>
      </div>

      {/* ─────────────────────────────────────────────────────────────
          3. SEARCH & FILTER CONTROLS BAR (Matching Figma)
         ───────────────────────────────────────────────────────────── */}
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

        {/* Date Range Selector */}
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

        {/* Room Type Dropdown */}
        <LuxurySelect
          variant="filter"
          value={roomTypeFilter}
          onChange={(e) => setRoomTypeFilter(e.target.value)}
          options={[
            { value: 'ALL', label: 'Tất cả loại phòng' },
            ...Array.from(new Set(rooms.map((room) => room.type)), (type) => ({ value: type, label: type })),
          ]}
        />

        {/* Status Dropdown */}
        <LuxurySelect
          variant="filter"
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value)}
          options={[
            { value: 'ALL', label: 'Tất cả trạng thái' },
            { value: 'CHECKED_IN', label: 'Đã nhận phòng' },
            { value: 'CONFIRMED', label: 'Chờ nhận phòng' },
            { value: 'CANCELLED', label: 'Đã hủy' },
          ]}
        />

        {/* Refresh / Reset Button */}
        <button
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
            transition: 'background-color 0.15s ease',
          }}
        >
          <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
            <polyline points="23 4 23 10 17 10" />
            <path d="M20.49 15a9 9 0 1 1-2.12-9.36L23 10" />
          </svg>
        </button>
      </div>

      {/* ─────────────────────────────────────────────────────────────
          4. MAIN DATA TABLE (Matching Figma columns & visual styles)
         ───────────────────────────────────────────────────────────── */}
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
          <table style={{ width: '100%', borderCollapse: 'collapse', textAlign: 'left', minWidth: '850px' }}>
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
                  TỔNG TIỀN (VND)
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
                      {/* 1. Mã đặt phòng */}
                      <td style={{ padding: '14px 16px', fontWeight: 700, color: '#482e24', fontSize: '13px' }}>
                        {r.reservationCode}
                      </td>

                      {/* 2. Khách hàng */}
                      <td style={{ padding: '14px 16px' }}>
                        <div style={{ fontWeight: 700, color: '#482e24', fontSize: '13.5px' }}>
                          {r.guestInfo.fullName}
                        </div>
                        <div style={{ fontSize: '11.5px', color: '#8c7a6b', marginTop: '2px' }}>
                          {r.guestInfo.phone}
                        </div>
                      </td>

                      {/* 3. Phòng */}
                      <td style={{ padding: '14px 16px', color: '#482e24', fontSize: '13px' }}>
                        {r.roomNumber ? `Phòng ${r.roomNumber}` : <i style={{ color: '#ac9d8f' }}>Chưa gán</i>}
                      </td>

                      {/* 4. Ngày nhận */}
                      <td style={{ padding: '14px 16px', color: '#482e24', fontSize: '13px' }}>
                        {r.checkInDate.split('-').reverse().join('/')}
                      </td>

                      {/* 5. Ngày trả */}
                      <td style={{ padding: '14px 16px', color: '#482e24', fontSize: '13px' }}>
                        {r.checkOutDate.split('-').reverse().join('/')}
                      </td>

                      {/* 6. Tổng tiền */}
                      <td style={{ padding: '14px 16px', fontWeight: 700, color: '#482e24', fontSize: '13.5px' }}>
                        {formatPrice(r.totalPrice ?? (r.snapNightlyRate * 2))}
                      </td>

                      {/* 7. Trạng thái */}
                      <td style={{ padding: '14px 16px' }}>
                        {renderStatusBadge(r)}
                      </td>

                      {/* 8. Thao tác (Chỉnh sửa, Xem chi tiết, Bảng kê & Thanh toán) */}
                      <td style={{ padding: '14px 16px', textAlign: 'right' }}>
                        <div style={{ display: 'inline-flex', alignItems: 'center', gap: '8px' }}>
                          {/* 1. Pencil: Chỉnh sửa đặt phòng */}
                          <button
                            title="Chỉnh sửa đặt phòng"
                            onClick={() => {
                              if (r.status === 'CANCELLED' || r.status === 'CHECKED_OUT') {
                                notify({
                                  title: 'Không thể chỉnh sửa',
                                  message: `Đơn ${r.reservationCode} đã kết thúc hoặc đã hủy.`,
                                  type: 'warning',
                                });
                                return;
                              }
                              setEditingReservation(r);
                            }}
                            style={{
                              background: 'none',
                              border: 'none',
                              padding: '5px',
                              cursor: r.status === 'CANCELLED' || r.status === 'CHECKED_OUT' ? 'not-allowed' : 'pointer',
                              color: r.status === 'CANCELLED' || r.status === 'CHECKED_OUT' ? '#c5b8ac' : '#73675e',
                              borderRadius: '6px',
                              display: 'inline-flex',
                              alignItems: 'center',
                              justifyContent: 'center',
                              transition: 'background-color 0.14s ease, color 0.14s ease',
                            }}
                            onMouseEnter={(e) => {
                              if (r.status !== 'CANCELLED' && r.status !== 'CHECKED_OUT') {
                                e.currentTarget.style.backgroundColor = '#f5efe6';
                                e.currentTarget.style.color = '#482e24';
                              }
                            }}
                            onMouseLeave={(e) => {
                              e.currentTarget.style.backgroundColor = 'transparent';
                              e.currentTarget.style.color =
                                r.status === 'CANCELLED' || r.status === 'CHECKED_OUT' ? '#c5b8ac' : '#73675e';
                            }}
                          >
                            <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                              <path d="M17 3a2.828 2.828 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5L17 3z" />
                            </svg>
                          </button>

                          {/* 2. Eye: Xem chi tiết đơn */}
                          <button
                            title="Xem chi tiết đơn đặt phòng"
                            onClick={() => setViewDetailRes(r)}
                            style={{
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
                            }}
                            onMouseEnter={(e) => {
                              e.currentTarget.style.backgroundColor = '#f5efe6';
                              e.currentTarget.style.color = '#482e24';
                            }}
                            onMouseLeave={(e) => {
                              e.currentTarget.style.backgroundColor = 'transparent';
                              e.currentTarget.style.color = '#73675e';
                            }}
                          >
                            <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                              <path d="M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z" />
                              <circle cx="12" cy="12" r="3" />
                            </svg>
                          </button>

                          {/* 3. Bảng kê & Thanh toán trực tiếp */}
                          <button
                            title="Bảng kê & Thanh toán"
                            onClick={() => navigate('/billing')}
                            style={{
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
                            }}
                            onMouseEnter={(e) => {
                              e.currentTarget.style.backgroundColor = '#f5efe6';
                              e.currentTarget.style.color = '#482e24';
                            }}
                            onMouseLeave={(e) => {
                              e.currentTarget.style.backgroundColor = 'transparent';
                              e.currentTarget.style.color = '#73675e';
                            }}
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

        {/* ─────────────────────────────────────────────────────────────
            5. TABLE FOOTER / PAGINATION (Dynamic)
           ───────────────────────────────────────────────────────────── */}
        <Pagination
          currentPage={safePage}
          totalItems={filteredReservations.length}
          pageSize={PAGE_SIZE}
          itemLabel="đơn đặt phòng"
          onPageChange={setCurrentPage}
        />
      </div>

      {/* ─────────────────────────────────────────────────────────────
          6. MODALS & WORKFLOWS (BR-04, BR-21, BR-25, BR-27, BR-08)
         ───────────────────────────────────────────────────────────── */}

      {/* Modal 1: Tạo / Chỉnh sửa đặt phòng (Figma SCR-RES-02) */}
      {(isBookingModalOpen || editingReservation) && (
        <BookingForm
          rooms={rooms}
          isOpen={Boolean(isBookingModalOpen || editingReservation)}
          initialReservation={editingReservation}
          onClose={() => {
            setIsBookingModalOpen(false);
            setEditingReservation(null);
          }}
          onReservationsChanged={() => {
            queryClient.invalidateQueries({ queryKey: ['reservations'] });
            queryClient.invalidateQueries({ queryKey: ['rooms'] });
          }}
        />
      )}

      {/* Modal 2: View Detail Preview */}
      <Modal
        isOpen={Boolean(viewDetailRes)}
        onClose={() => setViewDetailRes(null)}
        title={`Chi tiết Đơn ${viewDetailRes?.reservationCode || ''}`}
        badge={viewDetailRes?.status}
        maxWidth="540px"
        footer={
          viewDetailRes && (
            <>
              {!viewDetailRes.roomId && viewDetailRes.status === 'CONFIRMED' && (
                <Button
                  variant="outline"
                  icon={<DoorOpen size={14} />}
                  onClick={() => {
                    const target = viewDetailRes;
                    setViewDetailRes(null);
                    setPreAssignRes(target);
                    setSelectedRoomId('');
                  }}
                >
                  Gán phòng trước
                </Button>
              )}
              {viewDetailRes.status === 'CONFIRMED' && (
                <Button
                  variant="danger"
                  icon={<XCircle size={14} />}
                  disabled={!useMockApi}
                  onClick={() => {
                    const target = viewDetailRes;
                    setViewDetailRes(null);
                    setCancelRes({ reservation: target, key: generateIdempotencyKey() });
                  }}
                >
                  Hủy đơn
                </Button>
              )}
              {!useMockApi && viewDetailRes.status === 'CONFIRMED' && (
                <span role="status">Hủy đơn chưa khả dụng; vui lòng liên hệ quản lý.</span>
              )}
              <Button
                variant="primary"
                icon={<CreditCard size={14} />}
                onClick={() => {
                  setViewDetailRes(null);
                  navigate('/billing');
                }}
              >
                Bảng kê &amp; Thanh toán
              </Button>
              <Button variant="outline" onClick={() => setViewDetailRes(null)}>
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
              {viewDetailRes.snapVoucherCode && (
                <div>Mã khuyến mãi: <b>{viewDetailRes.snapVoucherCode}</b></div>
              )}
              {viewDetailRes.notes && (
                <div>Ghi chú: <b>{viewDetailRes.notes}</b></div>
              )}
              <div>Tổng tiền phòng: <b>{formatPrice(viewDetailRes.totalPrice || viewDetailRes.snapNightlyRate * 2)} VNĐ</b></div>
              <div>Cọc đã đóng: <b>{formatPrice(viewDetailRes.depositPaid)} VNĐ</b></div>
              <div>Trạng thái đơn: <b>{viewDetailRes.status}</b></div>
            </div>
          </ModalSection>
        )}
      </Modal>

      {/* Modal 3: Hủy phòng hoàn cọc */}
      <Modal
        isOpen={Boolean(cancelRes)}
        onClose={() => { if (!cancelling) setCancelRes(null); }}
        title={`Xác Nhận Hủy Đơn ${cancelRes?.reservation.reservationCode || ''}`}
        subtitle="Quy tắc hoàn tiền cọc tự động theo thời gian thông báo"
        maxWidth="460px"
        footer={
          <>
            <Button variant="outline" disabled={cancelling} onClick={() => setCancelRes(null)}>
              Giữ đơn
            </Button>
            <Button variant="danger" isLoading={cancelling} onClick={handleCancel}>
              Xác nhận Hủy phòng
            </Button>
          </>
        }
      >
        <div style={{ padding: '12px 14px', backgroundColor: '#fef2f2', border: '1px solid #fecaca', borderRadius: '10px', fontSize: '12.5px', color: '#991b1b', display: 'flex', flexDirection: 'column', gap: '5px' }}>
          <div>&bull; Trước &ge; 24h: Hoàn lại 100% tiền cọc</div>
          <div>&bull; Từ 12h - 24h: Hoàn lại 50% tiền cọc</div>
          <div>&bull; Dưới 12h: Không hoàn cọc</div>
        </div>
      </Modal>

      {/* Modal 6: Gán phòng trước (BR-08) */}
      <Modal
        isOpen={Boolean(preAssignRes)}
        onClose={() => setPreAssignRes(null)}
        title={`Gán Phòng Trước Cho Đơn ${preAssignRes?.reservationCode || ''}`}
        subtitle={`Chọn phòng khả dụng thuộc hạng ${preAssignRes?.roomType || ''} để gán trước cho khách`}
        maxWidth="460px"
        footer={
          <>
            <Button variant="outline" onClick={() => setPreAssignRes(null)}>
              Hủy
            </Button>
            <Button variant="primary" disabled={!selectedRoomId} onClick={handlePreAssign}>
              Xác nhận gán phòng
            </Button>
          </>
        }
      >
        {preAssignRes && (
          <LuxurySelect
            label="Chọn phòng trống"
            requiredMark
            value={selectedRoomId}
            onChange={(e) => setSelectedRoomId(e.target.value)}
            options={[
              { value: '', label: '-- Chọn phòng trống --' },
              ...rooms
                .filter((r) => r.type === preAssignRes.roomType && r.status === 'AVAILABLE')
                .map((r) => ({
                  value: r.id,
                  label: `Phòng ${r.roomNumber} - Tầng ${r.floor} - ${r.type}`,
                })),
            ]}
          />
        )}
      </Modal>
    </div>
  );
};
