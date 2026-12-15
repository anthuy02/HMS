import React, { useState, useEffect } from 'react';
import { BedDouble } from 'lucide-react';
import { Room, RoomType } from '../../../types/room.types';
import { roomService } from '../../../api/services/room.service';
import { useAuth } from '../../../app/providers/AuthProvider';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { LuxuryInput, LuxurySelect } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';

interface RoomFormModalProps {
  isOpen: boolean;
  room?: Room | null;
  onClose: () => void;
  onSuccess: () => void;
}

export const RoomFormModal: React.FC<RoomFormModalProps> = ({ isOpen, room, onClose, onSuccess }) => {
  const { user } = useAuth();
  const { notify } = useNotification();
  const currentRole = user?.role || 'ADMIN';
  const canEditRoom = currentRole === 'MANAGER' || currentRole === 'ADMIN';
  const isCreate = !room;

  const [roomNumber, setRoomNumber] = useState('');
  const [floor, setFloor] = useState(1);
  const [type, setType] = useState<RoomType>('STANDARD');
  const [pricePerNight, setPricePerNight] = useState(1000000);
  const [maxCapacity, setMaxCapacity] = useState(2);
  const [description, setDescription] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    if (room) {
      setRoomNumber(room.roomNumber);
      setFloor(room.floor);
      setType(room.type);
      setPricePerNight(room.pricePerNight);
      setMaxCapacity(room.maxCapacity);
      setDescription(room.description || '');
    } else {
      setRoomNumber('');
      setFloor(1);
      setType('STANDARD');
      setPricePerNight(1000000);
      setMaxCapacity(2);
      setDescription('');
    }
  }, [room, isOpen]);

  if (!isOpen) return null;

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

    if (!isCreate && !canEditRoom) {
      setError('Chỉ có ADMIN hoặc MANAGER mới được quyền chỉnh sửa thông tin phòng.');
      return;
    }

    setLoading(true);
    try {
      if (isCreate) {
        await roomService.createRoom(
          {
            roomNumber: roomNumber.trim(),
            floor: Number(floor),
            type,
            pricePerNight: Number(pricePerNight),
            maxCapacity: Number(maxCapacity),
            status: 'AVAILABLE',
            description: description.trim(),
          },
          currentRole
        );
        notify({ title: 'Thêm phòng thành công', message: `Đã tạo Phòng ${roomNumber.trim()} - ${type}.`, type: 'success', addToCenter: true });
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
      subtitle={isCreate ? 'Nhập thông tin cơ sở buồng phòng và bảng giá' : `Loại phòng hiện tại: ${room?.type}`}
      maxWidth="500px"
      footer={
        <>
          <Button type="button" variant="outline" onClick={onClose} disabled={loading}>
            Hủy
          </Button>
          {(isCreate || canEditRoom) && (
            <Button type="submit" form="room-form-modal" variant="primary" isLoading={loading} disabled={loading || (!isCreate && !hasChanges)}>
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
            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px', marginBottom: '12px' }}>
              <LuxuryInput
                label="Số phòng"
                requiredMark
                required
                placeholder="Ví dụ: 104, 203..."
                value={roomNumber}
                onChange={(e) => setRoomNumber(e.target.value)}
              />
              <LuxuryInput
                label="Tầng"
                type="number"
                min={1}
                max={20}
                value={floor}
                onChange={(e) => setFloor(Number(e.target.value))}
              />
            </div>

            <LuxurySelect
              label="Hạng phòng"
              value={type}
              onChange={(e) => {
                const t = e.target.value as RoomType;
                setType(t);
                if (t === 'STANDARD') {
                  setPricePerNight(1000000);
                  setMaxCapacity(2);
                } else if (t === 'DELUXE') {
                  setPricePerNight(1500000);
                  setMaxCapacity(3);
                } else if (t === 'SUITE') {
                  setPricePerNight(2500000);
                  setMaxCapacity(4);
                }
              }}
              options={[
                { value: 'STANDARD', label: 'Standard - Tiêu chuẩn' },
                { value: 'DELUXE', label: 'Deluxe - Cao cấp' },
                { value: 'SUITE', label: 'Suite - Hoàng gia' },
              ]}
            />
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
              disabled={!isCreate && !canEditRoom}
              value={pricePerNight}
              onChange={(e) => setPricePerNight(Number(e.target.value))}
            />
            <LuxuryInput
              label="Sức chứa tối đa"
              type="number"
              min={1}
              max={6}
              required
              disabled={!isCreate && !canEditRoom}
              value={maxCapacity}
              onChange={(e) => setMaxCapacity(Number(e.target.value))}
            />
          </div>
        </ModalSection>

        <div>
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
        </div>
      </form>
    </Modal>
  );
};
