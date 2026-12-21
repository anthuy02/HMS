import React, { useState, useMemo, useEffect, useRef } from 'react';
import { createPortal } from 'react-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { roomService } from '../../../api/services/room.service';
import { Room } from '../../../types/room.types';
import { RoomFormModal } from '../components/RoomFormModal';
import { RoomDiagramGrid } from '../components/RoomDiagramGrid';
import { RoomTypePanel } from '../components/RoomTypePanel';
import { RoomStatusBadge } from '../components/RoomStatusBadge';
import { useAuth } from '../../../app/providers/AuthProvider';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { ConfirmModal } from '../../../components/common/ConfirmModal';
import { SearchInput, LuxurySelect, Pagination } from '../../../components/common/FormControls';
import { SegmentedControl } from '../../../components/common/SegmentedControl';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';
import {
  canDeleteRoom,
  canReturnToService,
  canSetOutOfService,
  formatRoomTypeLabel,
  getErrorMessage,
  getHttpStatus,
  getRoomPermissions,
  hasRoomRowMenuActions,
  MAINTENANCE_REASON_MAX_LENGTH,
} from '../roomPermissions';

type SectionTab = 'rooms' | 'room-types';
type RoomViewMode = 'list' | 'diagram';

export const RoomCatalogPage: React.FC = () => {
  const queryClient = useQueryClient();
  const { user } = useAuth();
  const { notify } = useNotification();
  const currentRole = user?.role ?? 'RECEPTIONIST';
  const permissions = getRoomPermissions(currentRole);

  // Active section & view mode
  const [activeTab, setActiveTab] = useState<SectionTab>('rooms');
  const [viewMode, setViewMode] = useState<RoomViewMode>('list');

  // Filters & Search
  const [searchTerm, setSearchTerm] = useState('');
  const [selectedType, setSelectedType] = useState<string>('ALL');
  const [selectedStatus, setSelectedStatus] = useState<string>('ALL');
  const [currentPage, setCurrentPage] = useState(1);

  // Modals & Menu state
  const [isFormModalOpen, setIsFormModalOpen] = useState(false);
  const [editingRoom, setEditingRoom] = useState<Room | null>(null);
  const [activeMenuRoomId, setActiveMenuRoomId] = useState<string | null>(null);
  const [menuPos, setMenuPos] = useState<{ top: number; left: number; openUp: boolean }>({
    top: 0,
    left: 0,
    openUp: false,
  });
  const menuPopoverRef = useRef<HTMLDivElement>(null);
  const activeMenuTriggerRef = useRef<HTMLButtonElement | null>(null);

  // Maintenance modal state
  const [maintenanceRoom, setMaintenanceRoom] = useState<Room | null>(null);
  const [maintenanceReason, setMaintenanceReason] = useState('');
  const [maintenanceError, setMaintenanceError] = useState('');
  const [maintenanceSubmitting, setMaintenanceSubmitting] = useState(false);

  // Return to service confirm state
  const [returnTargetRoom, setReturnTargetRoom] = useState<Room | null>(null);
  const [returnError, setReturnError] = useState('');
  const [returning, setReturning] = useState(false);

  // Delete room confirm state
  const [deleteTargetRoom, setDeleteTargetRoom] = useState<Room | null>(null);
  const [deleteError, setDeleteError] = useState('');
  const [deleting, setDeleting] = useState(false);

  // Reset tab if role switches to one that cannot view room types
  useEffect(() => {
    if (!permissions.canViewRoomTypes && activeTab === 'room-types') {
      setActiveTab('rooms');
    }
  }, [permissions.canViewRoomTypes, activeTab]);

  useEffect(() => {
    if (!activeMenuRoomId) return;
    const closeMenu = () => {
      activeMenuTriggerRef.current = null;
      setActiveMenuRoomId(null);
    };
    const handleOutside = (e: MouseEvent) => {
      const target = e.target as Node;
      if (
        menuPopoverRef.current &&
        !menuPopoverRef.current.contains(target) &&
        (!activeMenuTriggerRef.current || !activeMenuTriggerRef.current.contains(target))
      ) {
        closeMenu();
      }
    };
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') closeMenu();
    };
    const handleScroll = () => {
      const trigger = activeMenuTriggerRef.current;
      if (!trigger || !trigger.isConnected) {
        closeMenu();
        return;
      }
      const rect = trigger.getBoundingClientRect();
      if (rect.bottom < 0 || rect.top > window.innerHeight) {
        closeMenu();
        return;
      }
      const spaceBelow = window.innerHeight - rect.bottom;
      const openUp = spaceBelow < 160 && rect.top > 160;
      setMenuPos({
        top: openUp ? rect.top - 6 : rect.bottom + 6,
        left: Math.min(rect.right, window.innerWidth - 12),
        openUp,
      });
    };
    document.addEventListener('mousedown', handleOutside);
    window.addEventListener('keydown', handleKey);
    window.addEventListener('scroll', handleScroll, true);
    window.addEventListener('resize', closeMenu);
    return () => {
      document.removeEventListener('mousedown', handleOutside);
      window.removeEventListener('keydown', handleKey);
      window.removeEventListener('scroll', handleScroll, true);
      window.removeEventListener('resize', closeMenu);
    };
  }, [activeMenuRoomId]);

  const { data: dbRooms = [], isLoading, isError, error, refetch } = useQuery({
    queryKey: ['rooms'],
    queryFn: roomService.getRooms,
  });

  const allRooms = dbRooms;
  const roomTypes = useMemo(() => Array.from(new Set(allRooms.map((room) => room.type))), [allRooms]);

  // Filtered rooms
  const filteredRooms = useMemo(() => {
    return allRooms.filter((r) => {
      const matchSearch =
        !searchTerm.trim() ||
        r.roomNumber.toLowerCase().includes(searchTerm.toLowerCase().trim()) ||
        r.type.toLowerCase().includes(searchTerm.toLowerCase().trim());

      const matchType = selectedType === 'ALL' || r.type === selectedType;
      const matchStatus = selectedStatus === 'ALL' || r.status === selectedStatus;

      return matchSearch && matchType && matchStatus;
    });
  }, [allRooms, searchTerm, selectedType, selectedStatus]);

  // Pagination (9 items per page)
  const pageSize = 9;
  const totalPages = Math.ceil(filteredRooms.length / pageSize) || 1;
  // Khi số phòng giảm (xóa, lọc), trang đang xem có thể vượt quá số trang: dùng trang cuối còn dữ liệu.
  const safePage = Math.min(currentPage, totalPages);
  useEffect(() => {
    if (currentPage !== safePage) setCurrentPage(safePage);
  }, [currentPage, safePage]);
  const pagedRooms = useMemo(() => {
    const start = (safePage - 1) * pageSize;
    return filteredRooms.slice(start, start + pageSize);
  }, [filteredRooms, safePage]);

  const tableColSpan =
    3 + (permissions.canViewPrices ? 1 : 0) + (permissions.canManageRooms ? 1 : 0);

  const handleOpenCreateModal = () => {
    setEditingRoom(null);
    setIsFormModalOpen(true);
  };

  const handleOpenEditModal = (room: Room) => {
    setEditingRoom(room);
    setIsFormModalOpen(true);
    setActiveMenuRoomId(null);
  };

  const handleOpenMaintenanceModal = (room: Room) => {
    setMaintenanceRoom(room);
    setMaintenanceReason('');
    setMaintenanceError('');
    setActiveMenuRoomId(null);
  };

  const handleOpenReturnModal = (room: Room) => {
    setActiveMenuRoomId(null);
    setReturnError('');
    setReturnTargetRoom(room);
  };

  const handleOpenDeleteModal = (room: Room) => {
    setActiveMenuRoomId(null);
    setDeleteError('');
    setDeleteTargetRoom(room);
  };

  const trimmedMaintenanceReason = maintenanceReason.trim();
  const trimmedMaintenanceLength = trimmedMaintenanceReason.length;

  const handleSetOutOfService = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!maintenanceRoom || maintenanceSubmitting) return;
    setMaintenanceError('');

    if (trimmedMaintenanceLength === 0) {
      setMaintenanceError('Vui lòng nhập lý do bảo trì (không được để trống hoặc chỉ chứa khoảng trắng).');
      return;
    }
    if (trimmedMaintenanceLength > MAINTENANCE_REASON_MAX_LENGTH) {
      setMaintenanceError(
        `Lý do bảo trì không được vượt quá ${MAINTENANCE_REASON_MAX_LENGTH} ký tự (hiện tại: ${trimmedMaintenanceLength} ký tự).`
      );
      return;
    }

    setMaintenanceSubmitting(true);
    try {
      const rn = maintenanceRoom.roomNumber;
      await roomService.setOutOfService(maintenanceRoom.id, trimmedMaintenanceReason, currentRole);
      setMaintenanceRoom(null);
      setMaintenanceReason('');
      setMaintenanceError('');
      setActiveMenuRoomId(null);
      void queryClient.invalidateQueries({ queryKey: ['rooms'] });
      notify({
        title: 'Đã chuyển sang bảo trì',
        message: `Phòng ${rn} đã tạm ngưng phục vụ (OUT_OF_SERVICE).`,
        type: 'warning',
        addToCenter: true,
      });
    } catch (err: unknown) {
      const msg = getErrorMessage(err, 'Không thể khóa bảo trì phòng.');
      setMaintenanceError(msg);
      notify({ title: 'Lỗi khi đặt bảo trì', message: msg, type: 'error' });
      if (getHttpStatus(err) === 409) {
        void queryClient.invalidateQueries({ queryKey: ['rooms'] });
      }
    } finally {
      setMaintenanceSubmitting(false);
    }
  };

  const handleConfirmReturnToService = async () => {
    if (!returnTargetRoom || returning) return;
    setReturning(true);
    setReturnError('');
    try {
      const rn = returnTargetRoom.roomNumber;
      await roomService.returnToService(returnTargetRoom.id, currentRole);
      setReturnTargetRoom(null);
      void queryClient.invalidateQueries({ queryKey: ['rooms'] });
      notify({
        title: 'Đã mở lại phòng',
        message: `Phòng ${rn} đã sẵn sàng đón khách.`,
        type: 'success',
      });
    } catch (err: unknown) {
      const msg = getErrorMessage(err, 'Không thể mở lại phòng.');
      setReturnError(msg);
      notify({ title: 'Lỗi khi mở lại phòng', message: msg, type: 'error' });
      if (getHttpStatus(err) === 409) {
        void queryClient.invalidateQueries({ queryKey: ['rooms'] });
      }
    } finally {
      setReturning(false);
    }
  };

  const handleConfirmDeleteRoom = async () => {
    if (!deleteTargetRoom || deleting) return;
    setDeleting(true);
    setDeleteError('');
    try {
      const rn = deleteTargetRoom.roomNumber;
      await roomService.deleteRoom(deleteTargetRoom.id, currentRole);
      setDeleteTargetRoom(null);
      void queryClient.invalidateQueries({ queryKey: ['rooms'] });
      notify({
        title: 'Đã xóa phòng',
        message: `Đã xóa Phòng ${rn} khỏi hệ thống.`,
        type: 'success',
      });
    } catch (err: unknown) {
      const msg = getErrorMessage(err, 'Không thể xóa phòng.');
      setDeleteError(msg);
      notify({ title: 'Lỗi khi xóa phòng', message: msg, type: 'error' });
      if (getHttpStatus(err) === 409) {
        void queryClient.invalidateQueries({ queryKey: ['rooms'] });
      }
    } finally {
      setDeleting(false);
    }
  };

  return (
    <div style={{ maxWidth: '1400px', margin: '0 auto' }}>
      {/* Page Title & Add Button */}
      <div
        style={{
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'flex-start',
          marginBottom: '20px',
          gap: '16px',
          flexWrap: 'wrap',
        }}
      >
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
            Quản lý phòng
          </h1>
          <p
            style={{
              fontFamily: '"Inter", "Nimbus Sans", -apple-system, BlinkMacSystemFont, sans-serif',
              fontSize: '13.5px',
              color: '#73675e',
              margin: 0,
            }}
          >
            Danh mục kiểm soát cơ sở buồng phòng, tiện nghi và biểu giá theo thời gian thực.
          </p>
        </div>

        {activeTab === 'rooms' && permissions.canManageRooms && (
          <button
            type="button"
            onClick={handleOpenCreateModal}
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              gap: '8px',
              padding: '10px 20px',
              backgroundColor: '#482e24',
              color: '#f8f5ec',
              border: 'none',
              borderRadius: '8px',
              fontWeight: 600,
              fontSize: '13.5px',
              cursor: 'pointer',
              boxShadow: '0 4px 12px rgba(72, 46, 36, 0.2)',
              transition: 'background-color 0.15s ease',
            }}
            onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = '#362118')}
            onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = '#482e24')}
          >
            <span style={{ fontSize: '16px', lineHeight: 1 }}>+</span>
            <span>Thêm phòng</span>
          </button>
        )}
      </div>

      {/* Section Tabs (Rooms / Room Types) */}
      {permissions.canViewRoomTypes && (
        <div style={{ marginBottom: '18px', display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '12px' }}>
          <SegmentedControl<SectionTab>
            label="Khu vực quản lý phòng"
            options={[
              { value: 'rooms', label: 'Phòng' },
              { value: 'room-types', label: 'Loại phòng' },
            ]}
            value={activeTab}
            onChange={setActiveTab}
          />
        </div>
      )}

      {activeTab === 'room-types' && permissions.canViewRoomTypes ? (
        <RoomTypePanel />
      ) : (
        <>
          {/* Filter, Search Bar & View Switcher */}
          <div
            className="hms-fade-up"
            style={{
              display: 'flex',
              justifyContent: 'space-between',
              gap: '14px',
              alignItems: 'center',
              marginBottom: '20px',
              flexWrap: 'wrap',
            }}
          >
            <div style={{ display: 'flex', gap: '14px', alignItems: 'center', flexWrap: 'wrap', flex: 1 }}>
              <SearchInput
                value={searchTerm}
                onChange={(val) => {
                  setSearchTerm(val);
                  setCurrentPage(1);
                }}
                placeholder="Tìm kiếm số phòng, loại phòng..."
              />

              <LuxurySelect
                variant="filter"
                value={selectedType}
                onChange={(e) => {
                  setSelectedType(e.target.value);
                  setCurrentPage(1);
                }}
                containerStyle={{ minWidth: '190px' }}
                options={[
                  { value: 'ALL', label: 'Tất cả loại phòng' },
                  ...roomTypes.map((type) => ({ value: type, label: formatRoomTypeLabel(type) })),
                ]}
              />

              <LuxurySelect
                variant="filter"
                value={selectedStatus}
                onChange={(e) => {
                  setSelectedStatus(e.target.value);
                  setCurrentPage(1);
                }}
                containerStyle={{ minWidth: '210px' }}
                options={[
                  { value: 'ALL', label: 'Tất cả trạng thái' },
                  { value: 'AVAILABLE', label: 'Trống' },
                  { value: 'RESERVED', label: 'Đã giữ chỗ' },
                  { value: 'OCCUPIED', label: 'Đang sử dụng' },
                  { value: 'CLEANING', label: 'Đang dọn dẹp' },
                  { value: 'OUT_OF_SERVICE', label: 'Bảo trì' },
                ]}
              />
            </div>

            <SegmentedControl<RoomViewMode>
              label="Chế độ hiển thị phòng"
              options={[
                { value: 'list', label: 'Danh sách' },
                { value: 'diagram', label: 'Sơ đồ' },
              ]}
              value={viewMode}
              onChange={setViewMode}
            />
          </div>

          {viewMode === 'diagram' ? (
            isLoading ? (
              <div
                style={{
                  backgroundColor: '#ffffff',
                  borderRadius: '16px',
                  border: '1px solid #ebd9c8',
                  padding: '40px',
                  textAlign: 'center',
                  color: '#8c7e74',
                }}
              >
                Đang tải sơ đồ phòng...
              </div>
            ) : isError ? (
              <div
                style={{
                  backgroundColor: '#ffffff',
                  borderRadius: '16px',
                  border: '1px solid #ebd9c8',
                  padding: '24px',
                  textAlign: 'center',
                }}
              >
                <p role="alert">{getErrorMessage(error, 'Không thể tải danh sách phòng.')}</p>
                <Button variant="secondary" onClick={() => void refetch()}>
                  Thử lại
                </Button>
              </div>
            ) : (
              <RoomDiagramGrid
                rooms={filteredRooms}
                permissions={permissions}
                onEditRoom={handleOpenEditModal}
                onSetOutOfService={handleOpenMaintenanceModal}
                onReturnToService={handleOpenReturnModal}
                onDeleteRoom={handleOpenDeleteModal}
              />
            )
          ) : (
            /* Main Table Card */
            <div
              className="hms-fade-up"
              style={{
                animationDelay: '100ms',
                backgroundColor: '#ffffff',
                borderRadius: '16px',
                boxShadow: '0 4px 20px rgba(72, 46, 36, 0.04)',
                border: '1px solid #ebd9c8',
                overflow: 'hidden',
              }}
            >
              <div className="hms-table-scroll" role="region" aria-label="Danh sách phòng" tabIndex={0}>
              <table style={{ width: '100%', borderCollapse: 'collapse', textAlign: 'left' }}>
                <thead>
                  <tr style={{ backgroundColor: '#ede6da' }}>
                    <th
                      style={{
                        padding: '14px 24px',
                        fontSize: '12px',
                        fontWeight: 700,
                        color: '#6d5b52',
                        letterSpacing: '0.5px',
                        width: '22%',
                      }}
                    >
                      SỐ PHÒNG
                    </th>
                    <th
                      style={{
                        padding: '14px 20px',
                        fontSize: '12px',
                        fontWeight: 700,
                        color: '#6d5b52',
                        letterSpacing: '0.5px',
                        width: '20%',
                      }}
                    >
                      LOẠI PHÒNG
                    </th>
                    {permissions.canViewPrices && (
                      <th
                        style={{
                          padding: '14px 20px',
                          fontSize: '12px',
                          fontWeight: 700,
                          color: '#6d5b52',
                          letterSpacing: '0.5px',
                          width: '22%',
                        }}
                      >
                        GIÁ (VNĐ/ĐÊM)
                      </th>
                    )}
                    <th
                      style={{
                        padding: '14px 20px',
                        fontSize: '12px',
                        fontWeight: 700,
                        color: '#6d5b52',
                        letterSpacing: '0.5px',
                        width: '22%',
                      }}
                    >
                      TRẠNG THÁI
                    </th>
                    {permissions.canManageRooms && (
                      <th
                        style={{
                          padding: '14px 24px',
                          fontSize: '12px',
                          fontWeight: 700,
                          color: '#6d5b52',
                          letterSpacing: '0.5px',
                          textAlign: 'right',
                          width: '14%',
                        }}
                      >
                        THAO TÁC
                      </th>
                    )}
                  </tr>
                </thead>
                <tbody>
                  {isLoading ? (
                    <tr>
                      <td
                        colSpan={tableColSpan}
                        style={{ padding: '40px', textAlign: 'center', color: '#8c7e74' }}
                      >
                        Đang tải danh sách phòng...
                      </td>
                    </tr>
                  ) : isError ? (
                    <tr>
                      <td colSpan={tableColSpan} style={{ padding: '24px', textAlign: 'center' }}>
                        <p role="alert">{getErrorMessage(error, 'Không thể tải danh sách phòng.')}</p>
                        <Button variant="secondary" onClick={() => void refetch()}>
                          Thử lại
                        </Button>
                      </td>
                    </tr>
                  ) : pagedRooms.length === 0 ? (
                    <tr>
                      <td
                        colSpan={tableColSpan}
                        style={{ padding: '40px', textAlign: 'center', color: '#8c7e74' }}
                      >
                        {allRooms.length
                          ? 'Không tìm thấy phòng phù hợp với điều kiện tìm kiếm.'
                          : 'Chưa có phòng.'}
                      </td>
                    </tr>
                  ) : (
                    pagedRooms.map((room, rowIdx) => (
                      <tr
                        key={room.id}
                        className="hms-row-animate"
                        style={{
                          animationDelay: `${rowIdx * 40}ms`,
                          borderBottom: '1px solid #f2ece3',
                          transition: 'background-color 0.15s ease',
                        }}
                        onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = '#fdfbf7')}
                        onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = '#ffffff')}
                      >
                        <td style={{ padding: '14px 24px' }}>
                          <div style={{ display: 'flex', flexDirection: 'column', gap: '2px' }}>
                            <span style={{ fontSize: '15px', fontWeight: 700, color: '#362118' }}>
                              Phòng {room.roomNumber}
                            </span>
                            <span style={{ fontSize: '11.5px', color: '#8c7a6b' }}>
                              {room.floor > 0 && <>Tầng {room.floor} &bull; </>}
                              {room.maxCapacity > 0 && <>Tối đa {room.maxCapacity} khách</>}
                            </span>
                          </div>
                        </td>

                        <td
                          style={{
                            padding: '14px 20px',
                            fontSize: '14px',
                            color: '#482e24',
                            fontWeight: 500,
                          }}
                        >
                          {formatRoomTypeLabel(room.type)}
                        </td>

                        {permissions.canViewPrices && (
                          <td
                            style={{
                              padding: '14px 20px',
                              fontSize: '14px',
                              color: '#362118',
                              fontWeight: 600,
                            }}
                          >
                            {room.pricePerNight > 0 ? room.pricePerNight.toLocaleString('vi-VN') : '—'}
                          </td>
                        )}

                        <td style={{ padding: '14px 20px' }}>
                          <RoomStatusBadge status={room.status} />
                        </td>

                        {permissions.canManageRooms && (
                          <td style={{ padding: '14px 24px', textAlign: 'right' }}>
                            <div
                              style={{
                                display: 'inline-flex',
                                alignItems: 'center',
                                gap: '8px',
                                position: 'relative',
                              }}
                            >
                              {/* Edit Button (all statuses, both mock & real API) */}
                              <button
                                type="button"
                                onClick={() => handleOpenEditModal(room)}
                                title="Chỉnh sửa thông tin phòng"
                                aria-label={`Chỉnh sửa phòng ${room.roomNumber}`}
                                style={{
                                  background: 'none',
                                  border: 'none',
                                  color: '#6d5b52',
                                  cursor: 'pointer',
                                  padding: '6px',
                                  borderRadius: '4px',
                                  display: 'inline-flex',
                                  alignItems: 'center',
                                  justifyContent: 'center',
                                }}
                                onMouseEnter={(e) =>
                                  (e.currentTarget.style.backgroundColor = '#ede5d8')
                                }
                                onMouseLeave={(e) =>
                                  (e.currentTarget.style.backgroundColor = 'transparent')
                                }
                              >
                                <svg
                                  width="16"
                                  height="16"
                                  viewBox="0 0 24 24"
                                  fill="none"
                                  stroke="currentColor"
                                  strokeWidth="2"
                                  strokeLinecap="round"
                                  strokeLinejoin="round"
                                >
                                  <path d="M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7"></path>
                                  <path d="M18.5 2.5a2.121 2.121 0 0 1 3 3L12 15l-4 1 1-4 9.5-9.5z"></path>
                                </svg>
                              </button>

                              {/* More Options Button */}
                              {hasRoomRowMenuActions(room.status) && (
                                <button
                                  type="button"
                                  onClick={(e) => {
                                    if (activeMenuRoomId === room.id) {
                                      activeMenuTriggerRef.current = null;
                                      setActiveMenuRoomId(null);
                                      return;
                                    }
                                    activeMenuTriggerRef.current = e.currentTarget;
                                    const rect = e.currentTarget.getBoundingClientRect();
                                    const spaceBelow = window.innerHeight - rect.bottom;
                                    const openUp = spaceBelow < 160 && rect.top > 160;
                                    setMenuPos({
                                      top: openUp ? rect.top - 6 : rect.bottom + 6,
                                      left: Math.min(rect.right, window.innerWidth - 12),
                                      openUp,
                                    });
                                    setActiveMenuRoomId(room.id);
                                  }}
                                  title="Tùy chọn trạng thái phòng"
                                  style={{
                                    background: 'none',
                                    border: 'none',
                                    color: '#6d5b52',
                                    cursor: 'pointer',
                                    padding: '6px',
                                    borderRadius: '4px',
                                    display: 'inline-flex',
                                    alignItems: 'center',
                                    justifyContent: 'center',
                                  }}
                                  onMouseEnter={(e) =>
                                    (e.currentTarget.style.backgroundColor = '#ede5d8')
                                  }
                                  onMouseLeave={(e) =>
                                    (e.currentTarget.style.backgroundColor = 'transparent')
                                  }
                                >
                                  <svg
                                    width="16"
                                    height="16"
                                    viewBox="0 0 24 24"
                                    fill="none"
                                    stroke="currentColor"
                                    strokeWidth="2"
                                    strokeLinecap="round"
                                    strokeLinejoin="round"
                                  >
                                    <circle cx="12" cy="5" r="1.5"></circle>
                                    <circle cx="12" cy="12" r="1.5"></circle>
                                    <circle cx="12" cy="19" r="1.5"></circle>
                                  </svg>
                                </button>
                              )}

                              {/* Portal Dropdown Menu */}
                              {activeMenuRoomId === room.id &&
                                createPortal(
                                  <div
                                    ref={menuPopoverRef}
                                    className="hms-fade-in"
                                    style={{
                                      position: 'fixed',
                                      top: `${menuPos.top}px`,
                                      left: `${menuPos.left}px`,
                                      transform: menuPos.openUp
                                        ? 'translate(-100%, -100%)'
                                        : 'translateX(-100%)',
                                      backgroundColor: '#ffffff',
                                      border: '1px solid #ebd9c8',
                                      borderRadius: '10px',
                                      boxShadow: '0 14px 32px rgba(48, 25, 16, 0.16)',
                                      padding: '6px',
                                      zIndex: 2500,
                                      minWidth: '190px',
                                      textAlign: 'left',
                                    }}
                                  >
                                    {canSetOutOfService(room.status) && (
                                      <button
                                        type="button"
                                        onClick={() => handleOpenMaintenanceModal(room)}
                                        style={{
                                          width: '100%',
                                          padding: '8px 12px',
                                          background: 'none',
                                          border: 'none',
                                          borderRadius: '6px',
                                          fontSize: '13px',
                                          color: '#ba1a1a',
                                          fontWeight: 600,
                                          textAlign: 'left',
                                          cursor: 'pointer',
                                        }}
                                        onMouseEnter={(e) =>
                                          (e.currentTarget.style.backgroundColor = '#fef2f2')
                                        }
                                        onMouseLeave={(e) =>
                                          (e.currentTarget.style.backgroundColor = 'transparent')
                                        }
                                      >
                                        Đặt bảo trì
                                      </button>
                                    )}

                                    {canReturnToService(room.status) && (
                                      <button
                                        type="button"
                                        onClick={() => handleOpenReturnModal(room)}
                                        style={{
                                          width: '100%',
                                          padding: '8px 12px',
                                          background: 'none',
                                          border: 'none',
                                          borderRadius: '6px',
                                          fontSize: '13px',
                                          color: '#15803d',
                                          fontWeight: 600,
                                          textAlign: 'left',
                                          cursor: 'pointer',
                                        }}
                                        onMouseEnter={(e) =>
                                          (e.currentTarget.style.backgroundColor = '#f0fdf4')
                                        }
                                        onMouseLeave={(e) =>
                                          (e.currentTarget.style.backgroundColor = 'transparent')
                                        }
                                      >
                                        Mở lại phòng
                                      </button>
                                    )}

                                    {canDeleteRoom(room.status) && (
                                      <button
                                        type="button"
                                        onClick={() => handleOpenDeleteModal(room)}
                                        style={{
                                          width: '100%',
                                          padding: '8px 12px',
                                          background: 'none',
                                          border: 'none',
                                          borderRadius: '6px',
                                          fontSize: '13px',
                                          color: '#b91c1c',
                                          fontWeight: 600,
                                          textAlign: 'left',
                                          cursor: 'pointer',
                                        }}
                                        onMouseEnter={(e) =>
                                          (e.currentTarget.style.backgroundColor = '#fef2f2')
                                        }
                                        onMouseLeave={(e) =>
                                          (e.currentTarget.style.backgroundColor = 'transparent')
                                        }
                                      >
                                        Xóa phòng
                                      </button>
                                    )}
                                  </div>,
                                  document.body
                                )}
                            </div>
                          </td>
                        )}
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
              </div>

              <Pagination
                currentPage={safePage}
                totalItems={filteredRooms.length}
                pageSize={pageSize}
                itemLabel="phòng"
                onPageChange={setCurrentPage}
              />
            </div>
          )}
        </>
      )}

      {/* Room Create / Edit Modal */}
      <RoomFormModal
        isOpen={isFormModalOpen}
        room={editingRoom}
        onClose={() => {
          setIsFormModalOpen(false);
          setEditingRoom(null);
        }}
        onSuccess={() => {
          setIsFormModalOpen(false);
          setEditingRoom(null);
          void queryClient.invalidateQueries({ queryKey: ['rooms'] });
        }}
      />

      {/* Synchronized Maintenance OUT_OF_SERVICE Modal (BR-104) */}
      <Modal
        isOpen={Boolean(maintenanceRoom)}
        onClose={() => {
          setMaintenanceRoom(null);
          setMaintenanceReason('');
          setMaintenanceError('');
        }}
        title={`Đặt phòng ${maintenanceRoom?.roomNumber || ''} bảo trì`}
        badge="BR-104"
        subtitle="Vui lòng nhập lý do bảo trì giải trình để chuyển trạng thái phòng."
        maxWidth="460px"
        footer={
          <>
            <Button
              type="button"
              variant="outline"
              disabled={maintenanceSubmitting}
              onClick={() => {
                setMaintenanceRoom(null);
                setMaintenanceReason('');
                setMaintenanceError('');
              }}
            >
              Hủy
            </Button>
            <Button
              type="submit"
              form="room-maintenance-form"
              variant="danger"
              isLoading={maintenanceSubmitting}
              disabled={maintenanceSubmitting}
            >
              Xác nhận bảo trì
            </Button>
          </>
        }
      >
        {maintenanceError && (
          <div
            role="alert"
            style={{
              padding: '10px 14px',
              backgroundColor: '#fef2f2',
              color: '#ba1a1a',
              borderRadius: '8px',
              fontSize: '12.5px',
              border: '1px solid #fecaca',
              lineHeight: 1.45,
            }}
          >
            {maintenanceError}
          </div>
        )}

        <form id="room-maintenance-form" noValidate onSubmit={handleSetOutOfService}>
          <ModalSection title="Lý do tạm ngừng phục vụ">
            <textarea
              name="maintenanceReason"
              rows={3}
              placeholder="Ví dụ: Sửa đường ống nước vệ sinh, bảo dưỡng điều hòa..."
              aria-invalid={Boolean(maintenanceError) || undefined}
              value={maintenanceReason}
              onChange={(e) => {
                setMaintenanceReason(e.target.value);
                if (maintenanceError) setMaintenanceError('');
              }}
              style={{
                width: '100%',
                padding: '10px 12px',
                borderRadius: '8px',
                border:
                  trimmedMaintenanceLength > MAINTENANCE_REASON_MAX_LENGTH
                    ? '1px solid #ba1a1a'
                    : '1px solid #dfd5c5',
                backgroundColor: '#ffffff',
                fontSize: '13px',
                color: '#362118',
                outline: 'none',
                boxSizing: 'border-box',
                resize: 'vertical',
              }}
            />
            <div
              style={{
                textAlign: 'right',
                fontSize: '11.5px',
                color:
                  trimmedMaintenanceLength > MAINTENANCE_REASON_MAX_LENGTH ? '#ba1a1a' : '#95785c',
                marginTop: '4px',
                fontWeight: trimmedMaintenanceLength > MAINTENANCE_REASON_MAX_LENGTH ? 600 : 400,
              }}
            >
              {trimmedMaintenanceLength}/{MAINTENANCE_REASON_MAX_LENGTH} ký tự
            </div>
          </ModalSection>
        </form>
      </Modal>

      {/* Confirm Return to Service Modal */}
      <ConfirmModal
        isOpen={Boolean(returnTargetRoom)}
        title={`Mở lại Phòng ${returnTargetRoom?.roomNumber || ''}`}
        message={
          returnError
            ? `Xác nhận đưa phòng ${returnTargetRoom?.roomNumber || ''} trở lại hoạt động sẵn sàng? Lỗi: ${returnError}`
            : `Xác nhận đưa phòng ${returnTargetRoom?.roomNumber || ''} trở lại hoạt động sẵn sàng?`
        }
        confirmText="Mở lại phòng"
        isLoading={returning}
        onConfirm={() => void handleConfirmReturnToService()}
        onCancel={() => {
          setReturnTargetRoom(null);
          setReturnError('');
        }}
      />

      {/* Confirm Delete Room Modal (BR-102) */}
      <ConfirmModal
        isOpen={Boolean(deleteTargetRoom)}
        title={`Xóa Phòng ${deleteTargetRoom?.roomNumber || ''}`}
        message={
          deleteError
            ? `Xác nhận xóa Phòng ${deleteTargetRoom?.roomNumber || ''}? Lỗi: ${deleteError}`
            : `Xác nhận xóa Phòng ${deleteTargetRoom?.roomNumber || ''} khỏi hệ thống? Thao tác này không thể hoàn tác.`
        }
        badge="BR-102"
        confirmText="Xóa phòng"
        isDangerous
        isLoading={deleting}
        onConfirm={() => void handleConfirmDeleteRoom()}
        onCancel={() => {
          setDeleteTargetRoom(null);
          setDeleteError('');
        }}
      />
    </div>
  );
};
