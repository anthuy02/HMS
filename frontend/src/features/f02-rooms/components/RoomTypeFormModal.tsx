import React, { useState, useEffect, useId } from 'react';
import { Layers } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import { RoomTypeDto } from '../../../types/room.types';
import { roomService } from '../../../api/services/room.service';
import { useAuth } from '../../../app/providers/AuthProvider';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { LuxuryInput } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';
import {
  getErrorMessage,
  getHttpStatus,
  getRoomPermissions,
  ROOM_TYPE_MAX_CAPACITY,
  ROOM_TYPE_MAX_RATE,
  ROOM_TYPE_MIN_CAPACITY,
  ROOM_TYPE_MIN_RATE,
} from '../roomPermissions';

interface RoomTypeFormModalProps {
  isOpen: boolean;
  roomType?: RoomTypeDto | null;
  onClose: () => void;
  onSuccess: () => void;
}

export const RoomTypeFormModal: React.FC<RoomTypeFormModalProps> = ({
  isOpen,
  roomType,
  onClose,
  onSuccess,
}) => {
  const queryClient = useQueryClient();
  const { user } = useAuth();
  const { notify } = useNotification();
  const currentRole = user?.role ?? 'RECEPTIONIST';
  const permissions = getRoomPermissions(currentRole);
  const isCreate = !roomType;

  const nameInputId = useId();
  const capacityInputId = useId();
  const rateInputId = useId();

  const [name, setName] = useState('');
  const [maxCapacityInput, setMaxCapacityInput] = useState('2');
  const [baseNightlyRateInput, setBaseNightlyRateInput] = useState('1000000');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    setError('');
    if (roomType) {
      setName(roomType.name);
      setMaxCapacityInput(String(roomType.maxCapacity));
      setBaseNightlyRateInput(String(roomType.baseNightlyRate));
    } else {
      setName('');
      setMaxCapacityInput('2');
      setBaseNightlyRateInput('1000000');
    }
  }, [roomType, isOpen]);

  if (!isOpen) return null;

  const isPriceReadOnly = !isCreate && !permissions.canEditRoomTypePrice;

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');

    if (isCreate && !permissions.canCreateRoomType) {
      setError('Chỉ Quản lý (MANAGER) mới được phép tạo loại phòng mới.');
      return;
    }
    if (!isCreate && !permissions.canEditRoomType) {
      setError('Bạn không có quyền chỉnh sửa loại phòng.');
      return;
    }

    const trimmedName = name.trim();
    if (!trimmedName) {
      setError('Tên loại phòng không được để trống.');
      return;
    }

    const parsedCapacity = Number(maxCapacityInput);
    if (
      !maxCapacityInput.trim() ||
      !Number.isInteger(parsedCapacity) ||
      parsedCapacity < ROOM_TYPE_MIN_CAPACITY ||
      parsedCapacity > ROOM_TYPE_MAX_CAPACITY
    ) {
      setError(
        `Sức chứa tối đa phải là số nguyên từ ${ROOM_TYPE_MIN_CAPACITY} đến ${ROOM_TYPE_MAX_CAPACITY}.`
      );
      return;
    }

    const parsedRate = isPriceReadOnly && roomType
      ? roomType.baseNightlyRate
      : Number(baseNightlyRateInput);
    if (
      (!isPriceReadOnly && !baseNightlyRateInput.trim()) ||
      !Number.isInteger(parsedRate) ||
      parsedRate < ROOM_TYPE_MIN_RATE ||
      parsedRate > ROOM_TYPE_MAX_RATE
    ) {
      setError(
        `Giá cơ bản phải là số nguyên từ ${ROOM_TYPE_MIN_RATE.toLocaleString('vi-VN')} đến ${ROOM_TYPE_MAX_RATE.toLocaleString('vi-VN')} VNĐ.`
      );
      return;
    }

    setLoading(true);
    try {
      const payload = {
        name: trimmedName,
        maxCapacity: parsedCapacity,
        baseNightlyRate: parsedRate,
      };
      if (isCreate) {
        await roomService.createRoomType(payload, currentRole);
        notify({
          title: 'Thêm loại phòng thành công',
          message: `Đã tạo loại phòng ${trimmedName}.`,
          type: 'success',
          addToCenter: true,
        });
      } else if (roomType) {
        await roomService.updateRoomType(roomType.id, payload, currentRole);
        notify({
          title: 'Cập nhật loại phòng thành công',
          message: `Đã lưu thay đổi cho loại phòng ${trimmedName}.`,
          type: 'success',
        });
      }
      onSuccess();
    } catch (err: unknown) {
      const msg = getErrorMessage(err, 'Lỗi khi lưu loại phòng.');
      setError(msg);
      if (getHttpStatus(err) === 409) {
        void queryClient.invalidateQueries({ queryKey: ['rooms'] });
        void queryClient.invalidateQueries({ queryKey: ['room-types'] });
      }
    } finally {
      setLoading(false);
    }
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title={isCreate ? 'Thêm loại phòng mới' : `Chỉnh sửa loại phòng ${roomType?.name}`}
      badge="BR-101"
      subtitle={
        isCreate
          ? 'Thiết lập tên loại phòng, sức chứa tối đa và đơn giá cơ bản.'
          : isPriceReadOnly
          ? 'Quản trị viên có thể cập nhật tên và sức chứa; đơn giá chỉ do Quản lý điều chỉnh.'
          : 'Cập nhật thông tin loại phòng; giá mới áp dụng cho các đơn tạo sau.'
      }
      maxWidth="500px"
      footer={
        <>
          <Button type="button" variant="outline" onClick={onClose} disabled={loading}>
            Hủy
          </Button>
          <Button
            type="submit"
            form="room-type-form-modal"
            variant="primary"
            isLoading={loading}
            disabled={loading}
          >
            {isCreate ? 'Tạo loại phòng' : 'Lưu thay đổi'}
          </Button>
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
        id="room-type-form-modal"
        noValidate
        onSubmit={handleSubmit}
        style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}
      >
        <ModalSection title="Thông tin loại phòng" icon={<Layers size={14} color="#5c4638" />}>
          <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
            <LuxuryInput
              id={nameInputId}
              name="name"
              label="Tên loại phòng"
              requiredMark
              required
              placeholder="Ví dụ: Standard, Deluxe, Suite..."
              value={name}
              onChange={(e) => {
                setName(e.target.value);
                if (error) setError('');
              }}
            />

            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px' }}>
              <LuxuryInput
                id={capacityInputId}
                name="maxCapacity"
                label="Sức chứa tối đa (1–6)"
                type="number"
                requiredMark
                required
                value={maxCapacityInput}
                onChange={(e) => {
                  setMaxCapacityInput(e.target.value);
                  if (error) setError('');
                }}
              />

              <LuxuryInput
                id={rateInputId}
                name="baseNightlyRate"
                label="Giá cơ bản (VNĐ/đêm)"
                type="number"
                requiredMark
                required
                disabled={isPriceReadOnly}
                style={isPriceReadOnly ? { backgroundColor: '#f3eee8', cursor: 'not-allowed' } : undefined}
                value={baseNightlyRateInput}
                onChange={(e) => {
                  setBaseNightlyRateInput(e.target.value);
                  if (error) setError('');
                }}
              />
            </div>

            {isPriceReadOnly && (
              <p style={{ fontSize: '12px', color: '#786c65', margin: 0 }}>
                Ô giá chỉ đọc đối với Quản trị viên (ADMIN). Chỉ Quản lý (MANAGER) được phép sửa giá phòng.
              </p>
            )}
          </div>
        </ModalSection>
      </form>
    </Modal>
  );
};
