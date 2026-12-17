import React, { useState, useEffect, useId } from 'react';
import { BedDouble } from 'lucide-react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { renderQueryState } from '../../../components/common/queryState';
import { Room } from '../../../types/room.types';
import { roomService, roomTypesQuery } from '../../../api/services/room.service';
import { useAuth } from '../../../app/providers/AuthProvider';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { LuxuryInput, LuxurySelect } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';
import {
  formatRoomTypeLabel,
  getErrorMessage,
  getHttpStatus,
  getRoomPermissions,
  ROOM_NUMBER_REGEX,
} from '../roomPermissions';

interface RoomFormModalProps {
  isOpen: boolean;
  room?: Room | null;
  onClose: () => void;
  onSuccess: () => void;
}

export const RoomFormModal: React.FC<RoomFormModalProps> = ({ isOpen, room, onClose, onSuccess }) => {
  const queryClient = useQueryClient();
  const { user } = useAuth();
  const { notify } = useNotification();
  const currentRole = user?.role ?? 'RECEPTIONIST';
  const permissions = getRoomPermissions(currentRole);
  const isCreate = !room;

  const roomNumberInputId = useId();
  const roomTypeSelectId = useId();

  const typesQuery = useQuery({
    ...roomTypesQuery,
    enabled: isOpen && permissions.canViewRoomTypes,
  });

  const [roomNumber, setRoomNumber] = useState('');
  const [typeId, setTypeId] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    setError('');
    if (room) {
      setRoomNumber(room.roomNumber);
      setTypeId(room.roomTypeId ?? '');
    } else {
      setRoomNumber('');
      setTypeId('');
    }
  }, [room, isOpen]);

  const roomTypes = typesQuery.data ?? [];

  const matchedInitialType = room
    ? roomTypes.find((item) => item.id === room.roomTypeId) ??
      roomTypes.find((item) => item.name.toLowerCase() === room.type.toLowerCase())
    : undefined;

  const selectedType =
    roomTypes.find((item) => item.id === typeId) ?? matchedInitialType ?? roomTypes[0];

  if (!isOpen) return null;

  const typeState = renderQueryState(typesQuery);
  const canSubmit = Boolean(selectedType && !typeState && permissions.canManageRooms);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');

    if (!permissions.canManageRooms) {
      setError('Chỉ có Quản trị viên hoặc Quản lý mới được quyền thao tác phòng.');
      return;
    }

    const trimmedRoomNumber = roomNumber.trim();
    if (!trimmedRoomNumber) {
      setError('Vui lòng nhập số phòng.');
      return;
    }
    if (!ROOM_NUMBER_REGEX.test(trimmedRoomNumber)) {
      setError('Số phòng chỉ gồm chữ cái và chữ số, dài từ 1 đến 10 ký tự.');
      return;
    }
    if (!selectedType) {
      setError('Vui lòng chọn loại phòng.');
      return;
    }

    setLoading(true);
    try {
      if (isCreate) {
        await roomService.createRoom(
          { roomNumber: trimmedRoomNumber, roomTypeId: selectedType.id },
          currentRole
        );
        notify({
          title: 'Thêm phòng thành công',
          message: `Đã tạo Phòng ${trimmedRoomNumber} - ${formatRoomTypeLabel(selectedType.name)}.`,
          type: 'success',
          addToCenter: true,
        });
      } else if (room) {
        await roomService.updateRoom(
          room.id,
          { roomNumber: trimmedRoomNumber, roomTypeId: selectedType.id },
          currentRole
        );
        notify({
          title: 'Cập nhật phòng thành công',
          message: `Đã lưu thay đổi cho Phòng ${trimmedRoomNumber}.`,
          type: 'success',
        });
      }
      onSuccess();
    } catch (err: unknown) {
      const msg = getErrorMessage(err, 'Lỗi khi lưu thông tin phòng.');
      setError(msg);
      if (getHttpStatus(err) === 409) {
        void queryClient.invalidateQueries({ queryKey: ['rooms'] });
      }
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
      subtitle={
        isCreate
          ? 'Nhập số phòng và chọn loại phòng phù hợp.'
          : 'Cập nhật số phòng hoặc chuyển đổi loại phòng.'
      }
      maxWidth="500px"
      footer={
        <>
          <Button type="button" variant="outline" onClick={onClose} disabled={loading}>
            Hủy
          </Button>
          {permissions.canManageRooms && (
            <Button
              type="submit"
              form="room-form-modal"
              variant="primary"
              isLoading={loading}
              disabled={loading || !canSubmit}
            >
              {isCreate ? 'Tạo phòng mới' : 'Lưu thay đổi'}
            </Button>
          )}
        </>
      }
    >
      {error && (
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
          {error}
        </div>
      )}

      <form
        id="room-form-modal"
        noValidate
        onSubmit={handleSubmit}
        style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}
      >
        <ModalSection
          title={isCreate ? 'Thông tin phòng mới' : 'Thông tin phòng'}
          icon={<BedDouble size={14} color="#5c4638" />}
        >
          <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
            <LuxuryInput
              id={roomNumberInputId}
              name="roomNumber"
              label="Số phòng"
              requiredMark
              required
              placeholder="Ví dụ: 104, 203..."
              autoCorrect="off"
              autoCapitalize="none"
              spellCheck={false}
              aria-invalid={Boolean(error) || undefined}
              value={roomNumber}
              onChange={(e) => {
                setRoomNumber(e.target.value);
                if (error) setError('');
              }}
            />

            {typeState ||
              (roomTypes.length ? (
                <LuxurySelect
                  id={roomTypeSelectId}
                  name="roomTypeId"
                  label="Hạng phòng"
                  requiredMark
                  value={selectedType?.id ?? ''}
                  onChange={(e) => {
                    setTypeId(e.target.value);
                    if (error) setError('');
                  }}
                  options={roomTypes.map((item) => ({
                    value: item.id,
                    label: formatRoomTypeLabel(item.name),
                  }))}
                />
              ) : (
                <p role="status" style={{ fontSize: '13px', color: '#786c65', margin: 0 }}>
                  Chưa có loại phòng để chọn.
                </p>
              ))}
          </div>
        </ModalSection>

        {selectedType && (
          <ModalSection title="Thông số theo loại phòng (chỉ đọc)">
            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px' }}>
              <div
                style={{
                  backgroundColor: '#ffffff',
                  border: '1px solid #e5dccf',
                  borderRadius: '8px',
                  padding: '10px 12px',
                }}
              >
                <div style={{ fontSize: '11.5px', color: '#786c65', marginBottom: '4px' }}>
                  Đơn giá 1 đêm
                </div>
                <div style={{ fontSize: '14px', fontWeight: 700, color: '#362118' }}>
                  {selectedType.baseNightlyRate.toLocaleString('vi-VN')} VNĐ
                </div>
              </div>
              <div
                style={{
                  backgroundColor: '#ffffff',
                  border: '1px solid #e5dccf',
                  borderRadius: '8px',
                  padding: '10px 12px',
                }}
              >
                <div style={{ fontSize: '11.5px', color: '#786c65', marginBottom: '4px' }}>
                  Sức chứa tối đa
                </div>
                <div style={{ fontSize: '14px', fontWeight: 700, color: '#362118' }}>
                  {selectedType.maxCapacity} khách
                </div>
              </div>
            </div>
          </ModalSection>
        )}
      </form>
    </Modal>
  );
};
