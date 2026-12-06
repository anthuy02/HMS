import React, { useState, useMemo, useEffect, useRef } from 'react';
import { createPortal } from 'react-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { roomService } from '../../../api/services/room.service';
import { Room, RoomStatus } from '../../../types/room.types';
import { RoomFormModal } from '../components/RoomFormModal';
import { useAuth } from '../../../app/providers/AuthProvider';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { ConfirmModal } from '../../../components/common/ConfirmModal';
import { SearchInput, LuxurySelect, Pagination } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';

// Fallback seed rooms matching Figma node 9-556 if mockDb is clean
const FIGMA_DEFAULT_ROOMS: Room[] = [
  { id: 'r-101', roomNumber: '101', floor: 1, type: 'STANDARD', pricePerNight: 1000000, maxCapacity: 2, status: 'AVAILABLE', description: 'Phòng Standard tầng 1' },
  { id: 'r-102', roomNumber: '102', floor: 1, type: 'STANDARD', pricePerNight: 1000000, maxCapacity: 2, status: 'OCCUPIED', description: 'Phòng Standard có khách ở' },
  { id: 'r-103', roomNumber: '103', floor: 1, type: 'STANDARD', pricePerNight: 1000000, maxCapacity: 2, status: 'AVAILABLE', description: 'Phòng Standard tầng 1' },
  { id: 'r-201', roomNumber: '201', floor: 2, type: 'DELUXE', pricePerNight: 1500000, maxCapacity: 3, status: 'AVAILABLE', description: 'Phòng Deluxe ban công' },
  { id: 'r-202', roomNumber: '202', floor: 2, type: 'DELUXE', pricePerNight: 1500000, maxCapacity: 3, status: 'OCCUPIED', description: 'Phòng Deluxe có khách ở' },
  { id: 'r-203', roomNumber: '203', floor: 2, type: 'DELUXE', pricePerNight: 1500000, maxCapacity: 3, status: 'CLEANING', description: 'Phòng Deluxe đang dọn dẹp' },
  { id: 'r-301', roomNumber: '301', floor: 3, type: 'SUITE', pricePerNight: 2500000, maxCapacity: 4, status: 'AVAILABLE', description: 'Phòng Suite hoàng gia' },
  { id: 'r-302', roomNumber: '302', floor: 3, type: 'SUITE', pricePerNight: 2500000, maxCapacity: 4, status: 'OCCUPIED', description: 'Phòng Suite có khách ở' },
  { id: 'r-303', roomNumber: '303', floor: 3, type: 'SUITE', pricePerNight: 2500000, maxCapacity: 4, status: 'AVAILABLE', description: 'Phòng Suite hoàng gia' },
];

export const RoomCatalogPage: React.FC = () => {
  const queryClient = useQueryClient();
  const { user } = useAuth();
  const { notify } = useNotification();
  const currentRole = user?.role || 'ADMIN';

  // Filters & Search
  const [searchTerm, setSearchTerm] = useState('');
  const [selectedType, setSelectedType] = useState<string>('ALL');
  const [selectedStatus, setSelectedStatus] = useState<string>('ALL');
  const [currentPage, setCurrentPage] = useState(1);

  // Modals & Menu state
  const [isFormModalOpen, setIsFormModalOpen] = useState(false);
  const [editingRoom, setEditingRoom] = useState<Room | null>(null);
  const [activeMenuRoomId, setActiveMenuRoomId] = useState<string | null>(null);
  const [menuPos, setMenuPos] = useState<{ top: number; left: number; openUp: boolean }>({ top: 0, left: 0, openUp: false });
  const menuPopoverRef = useRef<HTMLDivElement>(null);
  const [maintenanceRoom, setMaintenanceRoom] = useState<Room | null>(null);
  const [maintenanceReason, setMaintenanceReason] = useState('');
  const [returnTargetRoom, setReturnTargetRoom] = useState<Room | null>(null);
  const [cleaningTargetRoom, setCleaningTargetRoom] = useState<Room | null>(null);

  useEffect(() => {
    if (!activeMenuRoomId) return;
    const handleOutside = (e: MouseEvent) => {
      if (menuPopoverRef.current && !menuPopoverRef.current.contains(e.target as Node)) {
        setActiveMenuRoomId(null);
      }
    };
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setActiveMenuRoomId(null);
    };
    const handleClose = () => setActiveMenuRoomId(null);
    document.addEventListener('mousedown', handleOutside);
    window.addEventListener('keydown', handleKey);
    window.addEventListener('scroll', handleClose, true);
    window.addEventListener('resize', handleClose);
    return () => {
      document.removeEventListener('mousedown', handleOutside);
      window.removeEventListener('keydown', handleKey);
      window.removeEventListener('scroll', handleClose, true);
      window.removeEventListener('resize', handleClose);
    };
  }, [activeMenuRoomId]);

  const { data: dbRooms = [], isLoading } = useQuery({
    queryKey: ['rooms'],
    queryFn: roomService.getRooms,
  });

  // Use dbRooms if available; if empty, fallback to Figma default rooms
  const allRooms = dbRooms.length > 0 ? dbRooms : FIGMA_DEFAULT_ROOMS;

  // Filtered rooms
  const filteredRooms = useMemo(() => {
    return allRooms.filter((r) => {
      // Search
      const matchSearch =
        !searchTerm.trim() ||
        r.roomNumber.toLowerCase().includes(searchTerm.toLowerCase().trim()) ||
        r.type.toLowerCase().includes(searchTerm.toLowerCase().trim());

      // Type filter
      const matchType = selectedType === 'ALL' || r.type === selectedType;

      // Status filter
      const matchStatus = selectedStatus === 'ALL' || r.status === selectedStatus;

      return matchSearch && matchType && matchStatus;
    });
  }, [allRooms, searchTerm, selectedType, selectedStatus]);

  // Pagination (9 items per page)
  const pageSize = 9;
  const totalPages = Math.ceil(filteredRooms.length / pageSize) || 1;
  const pagedRooms = useMemo(() => {
    const start = (currentPage - 1) * pageSize;
    return filteredRooms.slice(start, start + pageSize);
  }, [filteredRooms, currentPage]);

  const handleOpenCreateModal = () => {
    setEditingRoom(null);
    setIsFormModalOpen(true);
  };

  const handleOpenEditModal = (room: Room) => {
    setEditingRoom(room);
    setIsFormModalOpen(true);
    setActiveMenuRoomId(null);
  };

  const handleSetOutOfService = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!maintenanceRoom) return;
    try {
      const rn = maintenanceRoom.roomNumber;
      await roomService.setOutOfService(maintenanceRoom.id, maintenanceReason, currentRole);
      setMaintenanceRoom(null);
      setMaintenanceReason('');
      setActiveMenuRoomId(null);
      queryClient.invalidateQueries({ queryKey: ['rooms'] });
      notify({
        title: 'Đã chuyển sang bảo trì',
        message: `Phòng ${rn} đã tạm ngưng phục vụ (OUT_OF_SERVICE).`,
        type: 'warning',
        addToCenter: true,
      });
    } catch (err: any) {
      notify({ title: 'Lỗi khi đặt bảo trì', message: err.message || 'Không thể khóa bảo trì phòng.', type: 'error' });
    }
  };

  const handleReturnToService = (room: Room) => {
    setActiveMenuRoomId(null);
    setReturnTargetRoom(room);
  };

  const handleConfirmReturnToService = async () => {
    if (!returnTargetRoom) return;
    try {
      const rn = returnTargetRoom.roomNumber;
      await roomService.returnToService(returnTargetRoom.id, currentRole);
      setReturnTargetRoom(null);
      queryClient.invalidateQueries({ queryKey: ['rooms'] });
      notify({ title: 'Đã mở lại phòng', message: `Phòng ${rn} đã sẵn sàng đón khách.`, type: 'success' });
    } catch (err: any) {
      notify({ title: 'Lỗi khi mở lại phòng', message: err.message || 'Không thể mở lại phòng.', type: 'error' });
    }
  };

  const handleSetCleaning = (room: Room) => {
    setActiveMenuRoomId(null);
    setCleaningTargetRoom(room);
  };

  const handleConfirmSetCleaning = async () => {
    if (!cleaningTargetRoom) return;
    try {
      const rn = cleaningTargetRoom.roomNumber;
      await roomService.updateRoom(cleaningTargetRoom.id, { status: 'CLEANING' }, currentRole);
      setCleaningTargetRoom(null);
      queryClient.invalidateQueries({ queryKey: ['rooms'] });
      notify({ title: 'Đã cập nhật trạng thái', message: `Phòng ${rn} đã chuyển sang trạng thái dọn dẹp.`, type: 'info' });
    } catch (err: any) {
      notify({ title: 'Lỗi chuyển trạng thái', message: err.message || 'Không thể đổi trạng thái dọn dẹp.', type: 'error' });
    }
  };

  const renderStatusBadge = (status: RoomStatus) => {
    switch (status) {
      case 'AVAILABLE':
        return (
          <span
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              padding: '4px 14px',
              backgroundColor: '#dcfce7',
              color: '#15803d',
              borderRadius: '6px',
              fontSize: '12px',
              fontWeight: 600,
            }}
          >
            Trống
          </span>
        );
      case 'OCCUPIED':
        return (
          <span
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              padding: '4px 14px',
              backgroundColor: '#e0f2fe',
              color: '#0284c7',
              borderRadius: '6px',
              fontSize: '12px',
              fontWeight: 600,
            }}
          >
            Đang sử dụng
          </span>
        );
      case 'CLEANING':
        return (
          <span
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              padding: '4px 14px',
              backgroundColor: '#fef3c7',
              color: '#b45309',
              borderRadius: '6px',
              fontSize: '12px',
              fontWeight: 600,
            }}
          >
            Đang dọn dẹp
          </span>
        );
      case 'RESERVED':
        return (
          <span
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              padding: '4px 14px',
              backgroundColor: '#ede9fe',
              color: '#7c3aed',
              borderRadius: '6px',
              fontSize: '12px',
              fontWeight: 600,
            }}
          >
            Đã giữ chỗ
          </span>
        );
      case 'OUT_OF_SERVICE':
        return (
          <span
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              padding: '4px 14px',
              backgroundColor: '#fee2e2',
              color: '#b91c1c',
              borderRadius: '6px',
              fontSize: '12px',
              fontWeight: 600,
            }}
          >
            Bảo trì
          </span>
        );
      default:
        return <span>{status}</span>;
    }
  };

  return (
    <div style={{ maxWidth: '1400px', margin: '0 auto' }}>
      {/* Page Title & Add Button */}
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: '24px' }}>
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

        <button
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
      </div>

      {/* Filter and Search Bar */}
      <div
        className="hms-fade-up"
        style={{
          display: 'flex',
          gap: '14px',
          alignItems: 'center',
          marginBottom: '20px',
          flexWrap: 'wrap',
        }}
      >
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
            { value: 'STANDARD', label: 'Standard' },
            { value: 'DELUXE', label: 'Deluxe' },
            { value: 'SUITE', label: 'Suite' },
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
            { value: 'OCCUPIED', label: 'Đang sử dụng' },
            { value: 'CLEANING', label: 'Đang dọn dẹp' },
            { value: 'RESERVED', label: 'Đã giữ chỗ' },
            { value: 'OUT_OF_SERVICE', label: 'Bảo trì' },
          ]}
        />
      </div>

      {/* Main Table Card */}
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
            </tr>
          </thead>
          <tbody>
            {isLoading ? (
              <tr>
                <td colSpan={5} style={{ padding: '40px', textAlign: 'center', color: '#8c7e74' }}>
                  Đang tải danh sách phòng...
                </td>
              </tr>
            ) : pagedRooms.length === 0 ? (
              <tr>
                <td colSpan={5} style={{ padding: '40px', textAlign: 'center', color: '#8c7e74' }}>
                  Không tìm thấy phòng phù hợp với điều kiện tìm kiếm.
                </td>
              </tr>
            ) : (
              pagedRooms.map((room, rowIdx) => {
                const roomTypeLabel =
                  room.type === 'STANDARD' ? 'Standard' : room.type === 'DELUXE' ? 'Deluxe' : 'Suite';

                return (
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
                    {/* Room Number (Image removed per request) */}
                    <td style={{ padding: '14px 24px' }}>
                      <div style={{ display: 'flex', flexDirection: 'column', gap: '2px' }}>
                        <span style={{ fontSize: '15px', fontWeight: 700, color: '#362118' }}>
                          Phòng {room.roomNumber}
                        </span>
                        <span style={{ fontSize: '11.5px', color: '#8c7a6b' }}>
                          Tầng {room.floor} &bull; Tối đa {room.maxCapacity} khách
                        </span>
                      </div>
                    </td>

                    {/* Room Type */}
                    <td style={{ padding: '14px 20px', fontSize: '14px', color: '#482e24', fontWeight: 500 }}>
                      {roomTypeLabel}
                    </td>

                    {/* Price */}
                    <td style={{ padding: '14px 20px', fontSize: '14px', color: '#362118', fontWeight: 600 }}>
                      {room.pricePerNight.toLocaleString('vi-VN')}
                    </td>

                    {/* Status */}
                    <td style={{ padding: '14px 20px' }}>
                      {renderStatusBadge(room.status)}
                    </td>

                    {/* Actions */}
                    <td style={{ padding: '14px 24px', textAlign: 'right' }}>
                      <div style={{ display: 'inline-flex', alignItems: 'center', gap: '8px', position: 'relative' }}>
                        {/* Edit Button */}
                        <button
                          onClick={() => handleOpenEditModal(room)}
                          title="Chỉnh sửa thông tin phòng"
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
                          onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = '#ede5d8')}
                          onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = 'transparent')}
                        >
                          <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                            <path d="M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7"></path>
                            <path d="M18.5 2.5a2.121 2.121 0 0 1 3 3L12 15l-4 1 1-4 9.5-9.5z"></path>
                          </svg>
                        </button>

                        {/* More Options Button */}
                        <button
                          onClick={(e) => {
                            if (activeMenuRoomId === room.id) {
                              setActiveMenuRoomId(null);
                              return;
                            }
                            const rect = e.currentTarget.getBoundingClientRect();
                            const spaceBelow = window.innerHeight - rect.bottom;
                            const openUp = spaceBelow < 140 && rect.top > 140;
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
                          onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = '#ede5d8')}
                          onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = 'transparent')}
                        >
                          <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                            <circle cx="12" cy="5" r="1.5"></circle>
                            <circle cx="12" cy="12" r="1.5"></circle>
                            <circle cx="12" cy="19" r="1.5"></circle>
                          </svg>
                        </button>

                        {/* Portal Dropdown Menu (never clipped or overlapped by rows) */}
                        {activeMenuRoomId === room.id &&
                          createPortal(
                            <div
                              ref={menuPopoverRef}
                              className="hms-fade-in"
                              style={{
                                position: 'fixed',
                                top: `${menuPos.top}px`,
                                left: `${menuPos.left}px`,
                                transform: menuPos.openUp ? 'translate(-100%, -100%)' : 'translateX(-100%)',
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
                              {room.status !== 'OUT_OF_SERVICE' ? (
                                <button
                                  onClick={() => {
                                    setMaintenanceRoom(room);
                                    setActiveMenuRoomId(null);
                                  }}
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
                                  onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = '#fef2f2')}
                                  onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = 'transparent')}
                                >
                                  Đặt bảo trì
                                </button>
                              ) : (
                                <button
                                  onClick={() => handleReturnToService(room)}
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
                                  onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = '#f0fdf4')}
                                  onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = 'transparent')}
                                >
                                  Mở lại phòng
                                </button>
                              )}

                              {room.status !== 'CLEANING' && room.status !== 'OCCUPIED' && (
                                <button
                                  onClick={() => handleSetCleaning(room)}
                                  style={{
                                    width: '100%',
                                    padding: '8px 12px',
                                    background: 'none',
                                    border: 'none',
                                    borderRadius: '6px',
                                    fontSize: '13px',
                                    color: '#b45309',
                                    textAlign: 'left',
                                    cursor: 'pointer',
                                  }}
                                  onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = '#fffbeb')}
                                  onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = 'transparent')}
                                >
                                  Đổi sang dọn dẹp
                                </button>
                              )}
                            </div>,
                            document.body
                          )}
                      </div>
                    </td>
                  </tr>
                );
              })
            )}
          </tbody>
        </table>

        {/* Synchronized Pagination Footer */}
        <Pagination
          currentPage={Math.min(currentPage, totalPages)}
          totalItems={filteredRooms.length}
          pageSize={pageSize}
          itemLabel="phòng"
          onPageChange={setCurrentPage}
        />
      </div>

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
          queryClient.invalidateQueries({ queryKey: ['rooms'] });
        }}
      />

      {/* Synchronized Maintenance OUT_OF_SERVICE Modal (BR-104) */}
      <Modal
        isOpen={Boolean(maintenanceRoom)}
        onClose={() => {
          setMaintenanceRoom(null);
          setMaintenanceReason('');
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
              onClick={() => {
                setMaintenanceRoom(null);
                setMaintenanceReason('');
              }}
            >
              Hủy
            </Button>
            <Button type="submit" form="room-maintenance-form" variant="danger">
              Xác nhận bảo trì
            </Button>
          </>
        }
      >
        <form id="room-maintenance-form" onSubmit={handleSetOutOfService}>
          <ModalSection title="Lý do tạm ngừng phục vụ">
            <textarea
              required
              rows={3}
              maxLength={200}
              placeholder="Ví dụ: Sửa đường ống nước vệ sinh, bảo dưỡng điều hòa..."
              value={maintenanceReason}
              onChange={(e) => setMaintenanceReason(e.target.value)}
              style={{
                width: '100%',
                padding: '10px 12px',
                borderRadius: '8px',
                border: '1px solid #dfd5c5',
                backgroundColor: '#ffffff',
                fontSize: '13px',
                color: '#362118',
                outline: 'none',
                boxSizing: 'border-box',
                resize: 'none',
              }}
            />
            <div style={{ textAlign: 'right', fontSize: '11px', color: '#95785c', marginTop: '4px' }}>
              {maintenanceReason.length}/200 ký tự
            </div>
          </ModalSection>
        </form>
      </Modal>

      {/* Confirm Return to Service Modal */}
      <ConfirmModal
        isOpen={Boolean(returnTargetRoom)}
        title={`Mở lại Phòng ${returnTargetRoom?.roomNumber || ''}`}
        message={`Xác nhận đưa phòng ${returnTargetRoom?.roomNumber || ''} trở lại hoạt động sẵn sàng?`}
        confirmText="Mở lại phòng"
        onConfirm={handleConfirmReturnToService}
        onCancel={() => setReturnTargetRoom(null)}
      />

      {/* Confirm Set Cleaning Modal */}
      <ConfirmModal
        isOpen={Boolean(cleaningTargetRoom)}
        title={`Chuyển Phòng ${cleaningTargetRoom?.roomNumber || ''} sang dọn dẹp`}
        message={`Bạn có chắc chắn muốn chuyển Phòng ${cleaningTargetRoom?.roomNumber || ''} sang trạng thái Đang dọn?`}
        confirmText="Xác nhận chuyển"
        onConfirm={handleConfirmSetCleaning}
        onCancel={() => setCleaningTargetRoom(null)}
      />
    </div>
  );
};
