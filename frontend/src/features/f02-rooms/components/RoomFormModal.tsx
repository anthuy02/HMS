import React, { useState, useEffect } from 'react';
import { BedDouble } from 'lucide-react';
import { useQuery } from '@tanstack/react-query';
import { useMockApi } from '../../../api/config';
import { renderQueryState } from '../../../components/common/queryState';
import { Room } from '../../../types/room.types';
import { roomService, roomTypesQuery } from '../../../api/services/room.service';
import { useAuth } from '../../../app/providers/AuthProvider';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { LuxuryInput, LuxurySelect } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';

const mockRoomTypes = [
  { id: 'STANDARD', name: 'Standard - Tiêu chuẩn', baseNightlyRate: 1000000, maxCapacity: 2 },
  { id: 'DELUXE', name: 'Deluxe - Cao cấp', baseNightlyRate: 1500000, maxCapacity: 3 },
  { id: 'SUITE', name: 'Suite - Hoàng gia', baseNightlyRate: 2500000, maxCapacity: 4 },
];

interface RoomFormModalProps {
  isOpen: boolean;
  room?: Room | null;
  onClose: () => void;
  onSuccess: () => void;
}

export const RoomFormModal: React.FC<RoomFormModalProps> = ({ isOpen, room, onClose, onSuccess }) => {
  const { user } = useAuth();
  const { notify } = useNotification();
  const currentRole = user?.role ?? 'RECEPTIONIST';
  const canEditRoom = currentRole === 'MANAGER' || currentRole === 'ADMIN';
  const isCreate = !room;
  const typesQuery = useQuery({
    ...roomTypesQuery,
    enabled: isOpen && isCreate && !useMockApi,
  });

  const [roomNumber, setRoomNumber] = useState('');
  const [floor, setFloor] = useState(1);
  const [typeId, setTypeId] = useState('');
  const [pricePerNight, setPricePerNight] = useState(1000000);
  const [maxCapacity, setMaxCapacity] = useState(2);
  const [description, setDescription] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    setError('');
    if (room) {
      setRoomNumber(room.roomNumber);
      setFloor(room.floor);
      setPricePerNight(room.pricePerNight);
      setMaxCapacity(room.maxCapacity);
      setDescription(room.description || '');
    } else {
      setRoomNumber('');
      setFloor(1);
      setTypeId('');
      setPricePerNight(1000000);
      setMaxCapacity(2);
      setDescription('');
    }
  }, [room, isOpen]);

  if (!isOpen || (!useMockApi && room)) return null;

  const roomTypes = useMockApi ? mockRoomTypes : typesQuery.data ?? [];
  const selectedType = roomTypes.find((item) => item.id === typeId) ?? roomTypes[0];
  const typeState = !useMockApi && renderQueryState(typesQuery);
  const canSubmit = useMockApi || Boolean(selectedType && !typeState);

  const hasChanges =
    isCreate ||
    Boolean(
      room &&
        (Number(pricePerNight) !== room.pricePerNight ||
          Number(maxCapacity) !== room.maxCapacity ||
          description.trim() !== (room.description || '').trim())
    );

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');

    if (!canSubmit) return;
    if (!canEditRoom) {
      setError('Chỉ có ADMIN hoặc MANAGER mới được quyền chỉnh sửa thông tin phòng.');
      return;
    }

    setLoading(true);
    try {
      if (isCreate) {
        if (!selectedType) return;
        const typeName = useMockApi ? selectedType.id : selectedType.name;
        await roomService.createRoom(
          {
            roomNumber: roomNumber.trim(),
            floor: Number(floor),
            type: typeName,
            pricePerNight: useMockApi ? pricePerNight : selectedType.baseNightlyRate,
            maxCapacity: useMockApi ? maxCapacity : selectedType.maxCapacity,
            status: 'AVAILABLE',
            description: description.trim(),
          },
          currentRole,
          selectedType.id
        );
        notify({ title: 'Thêm phòng thành công', message: `Đã tạo Phòng ${roomNumber.trim()} - ${typeName}.`, type: 'success', addToCenter: true });
      } else if (room) {
        await roomService.updateRoom(
          room.id,
          {
            pricePerNight: Number(pricePerNight),
            maxCapacity: Number(maxCapacity),
            description: description.trim(),
          },
          currentRole
        );
        notify({ title: 'Cập nhật phòng thành công', message: `Đã lưu thay đổi cho Phòng ${room.roomNumber}.`, type: 'success' });
      }
      onSuccess();
    } catch (err: any) {
      setError(err.message || 'Lỗi khi lưu thông tin phòng');
    } finally {
      setLoading(false);
    }
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title={isCreate ? 'Thêm phòng mới' : `Chỉnh sửa phòng ${room?.roomNumber}`}
      badge={isCreate ? 'CREATE ROOM' : 'EDIT ROOM'}
      subtitle={isCreate ? 'Nhập số phòng và chọn hạng phòng' : `Loại phòng hiện tại: ${room?.type}`}
      maxWidth="500px"
      footer={
        <>
          <Button type="button" variant="outline" onClick={onClose} disabled={loading}>
            Hủy
          </Button>
          {(isCreate || canEditRoom) && (
            <Button type="submit" form="room-form-modal" variant="primary" isLoading={loading} disabled={loading || !canSubmit || !hasChanges}>
              {isCreate ? 'Tạo phòng mới' : 'Lưu thay đổi'}
            </Button>
          )}
        </>
      }
    >
      {!isCreate && !canEditRoom && (
        <div
          style={{
            padding: '10px 14px',
            backgroundColor: '#fffbeb',
            color: '#b45309',
            borderRadius: '8px',
            fontSize: '12px',
            marginBottom: '14px',
            border: '1px solid #fef3c7',
            lineHeight: 1.4,
          }}
        >
          Chỉ <b>ADMIN</b> và <b>MANAGER</b> được quyền cập nhật giá phòng. Vai trò hiện tại của bạn: {currentRole}.
        </div>
      )}

      {error && (
        <div
          style={{
            padding: '10px 14px',
            backgroundColor: '#fef2f2',
            color: '#ba1a1a',
            borderRadius: '8px',
            fontSize: '12px',
            marginBottom: '14px',
            border: '1px solid #fecaca',
          }}
        >
          {error}
        </div>
      )}

      <form id="room-form-modal" onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}>
        {isCreate && (
          <ModalSection title="Thông tin phòng mới" icon={<BedDouble size={14} color="#5c4638" />}>
            <div style={{ display: 'grid', gridTemplateColumns: useMockApi ? '1fr 1fr' : '1fr', gap: '12px', marginBottom: '12px' }}>
              <LuxuryInput
                label="Số phòng"
                requiredMark
                required
                placeholder="Ví dụ: 104, 203..."
                maxLength={10}
                pattern="[A-Za-z0-9]+"
                value={roomNumber}
                onChange={(e) => setRoomNumber(e.target.value)}
              />
              {useMockApi && <LuxuryInput
                label="Tầng"
                type="number"
                min={1}
                max={20}
                value={floor}
                onChange={(e) => setFloor(Number(e.target.value))}
              />}
            </div>

            {typeState || (roomTypes.length ? (
              <LuxurySelect
                label="Hạng phòng"
                value={selectedType?.id ?? ''}
                onChange={(e) => {
                  const next = roomTypes.find((item) => item.id === e.target.value);
                  if (!next) return;
                  setTypeId(next.id);
                  setPricePerNight(next.baseNightlyRate);
                  setMaxCapacity(next.maxCapacity);
                }}
                options={roomTypes.map((item) => ({ value: item.id, label: item.name }))}
              />
            ) : <p role="status">Chưa có hạng phòng để tạo phòng.</p>)}
          </ModalSection>
        )}

        <ModalSection title="Đơn giá & Sức chứa">
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px' }}>
            <LuxuryInput
              label="Đơn giá 1 đêm"
              type="number"
              step={50000}
              min={100000}
              required
              disabled={!useMockApi || !canEditRoom}
              value={useMockApi ? pricePerNight : selectedType?.baseNightlyRate ?? ''}
              onChange={(e) => setPricePerNight(Number(e.target.value))}
            />
            <LuxuryInput
              label="Sức chứa tối đa"
              type="number"
              min={1}
              max={6}
              required
              disabled={!useMockApi || !canEditRoom}
              value={useMockApi ? maxCapacity : selectedType?.maxCapacity ?? ''}
              onChange={(e) => setMaxCapacity(Number(e.target.value))}
            />
          </div>
        </ModalSection>

        {useMockApi && <div>
          <label style={{ display: 'block', fontSize: '12px', fontWeight: 600, color: '#482e24', marginBottom: '4px' }}>
            Mô tả &amp; Tiện nghi phòng
          </label>
          <textarea
            rows={2}
            disabled={!isCreate && !canEditRoom}
            placeholder="Ví dụ: Giường King, view ban công, bồn tắm nằm..."
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            style={{
              width: '100%',
              padding: '9px 12px',
              borderRadius: '8px',
              border: '1px solid #dfd5c5',
              backgroundColor: !isCreate && !canEditRoom ? '#f3eee8' : '#ffffff',
              fontSize: '13px',
              color: '#362118',
              outline: 'none',
              boxSizing: 'border-box',
              resize: 'none',
            }}
          />
        </div>}
      </form>
    </Modal>
  );
};
