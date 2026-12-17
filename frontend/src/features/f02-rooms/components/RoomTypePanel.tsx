import React, { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { RoomTypeDto } from '../../../types/room.types';
import { roomService, roomTypesQuery } from '../../../api/services/room.service';
import { useAuth } from '../../../app/providers/AuthProvider';
import { Button } from '../../../components/common/Button';
import { ConfirmModal } from '../../../components/common/ConfirmModal';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { RoomTypeFormModal } from './RoomTypeFormModal';
import {
  formatRoomTypeLabel,
  getErrorMessage,
  getHttpStatus,
  getRoomPermissions,
} from '../roomPermissions';

export const RoomTypePanel: React.FC = () => {
  const queryClient = useQueryClient();
  const { user } = useAuth();
  const { notify } = useNotification();
  const currentRole = user?.role ?? 'RECEPTIONIST';
  const permissions = getRoomPermissions(currentRole);

  const [isFormOpen, setIsFormOpen] = useState(false);
  const [editingRoomType, setEditingRoomType] = useState<RoomTypeDto | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<RoomTypeDto | null>(null);
  const [deleteError, setDeleteError] = useState('');
  const [deleting, setDeleting] = useState(false);

  const { data: roomTypes = [], isLoading, isError, error, refetch } = useQuery({
    ...roomTypesQuery,
    enabled: permissions.canViewRoomTypes,
  });

  if (!permissions.canViewRoomTypes) return null;

  const showActionsColumn = permissions.canEditRoomType || permissions.canDeleteRoomType;

  const handleOpenCreate = () => {
    setEditingRoomType(null);
    setIsFormOpen(true);
  };

  const handleOpenEdit = (roomType: RoomTypeDto) => {
    setEditingRoomType(roomType);
    setIsFormOpen(true);
  };

  const handleConfirmDelete = async () => {
    if (!deleteTarget || deleting) return;
    setDeleting(true);
    setDeleteError('');
    try {
      const targetName = deleteTarget.name;
      await roomService.deleteRoomType(deleteTarget.id, currentRole);
      setDeleteTarget(null);
      void queryClient.invalidateQueries({ queryKey: ['rooms'] });
      void queryClient.invalidateQueries({ queryKey: ['room-types'] });
      notify({
        title: 'Đã xóa loại phòng',
        message: `Đã xóa loại phòng ${targetName}.`,
        type: 'success',
      });
    } catch (err: unknown) {
      const msg = getErrorMessage(err, 'Không thể xóa loại phòng.');
      setDeleteError(msg);
      notify({ title: 'Lỗi khi xóa loại phòng', message: msg, type: 'error' });
      if (getHttpStatus(err) === 409) {
        void queryClient.invalidateQueries({ queryKey: ['rooms'] });
        void queryClient.invalidateQueries({ queryKey: ['room-types'] });
      }
    } finally {
      setDeleting(false);
    }
  };

  return (
    <div>
      <div
        style={{
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center',
          marginBottom: '16px',
          gap: '12px',
          flexWrap: 'wrap',
        }}
      >
        <div>
          <h2
            style={{
              fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
              fontSize: '22px',
              fontWeight: 700,
              color: '#482e24',
              margin: '0 0 4px 0',
            }}
          >
            Danh mục loại phòng &amp; Biểu giá
          </h2>
          <p style={{ fontSize: '13px', color: '#73675e', margin: 0 }}>
            Quản lý sức chứa tối đa và đơn giá cơ bản theo từng loại phòng (BR-101, BR-103).
          </p>
        </div>

        {permissions.canCreateRoomType && (
          <Button type="button" variant="primary" onClick={handleOpenCreate}>
            + Thêm loại phòng
          </Button>
        )}
      </div>

      <div
        style={{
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
                }}
              >
                TÊN LOẠI PHÒNG
              </th>
              <th
                style={{
                  padding: '14px 20px',
                  fontSize: '12px',
                  fontWeight: 700,
                  color: '#6d5b52',
                  letterSpacing: '0.5px',
                }}
              >
                SỨC CHỨA TỐI ĐA
              </th>
              <th
                style={{
                  padding: '14px 20px',
                  fontSize: '12px',
                  fontWeight: 700,
                  color: '#6d5b52',
                  letterSpacing: '0.5px',
                }}
              >
                GIÁ (VNĐ/ĐÊM)
              </th>
              {showActionsColumn && (
                <th
                  style={{
                    padding: '14px 24px',
                    fontSize: '12px',
                    fontWeight: 700,
                    color: '#6d5b52',
                    letterSpacing: '0.5px',
                    textAlign: 'right',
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
                <td colSpan={showActionsColumn ? 4 : 3} style={{ padding: '40px', textAlign: 'center', color: '#8c7e74' }}>
                  Đang tải danh sách loại phòng...
                </td>
              </tr>
            ) : isError ? (
              <tr>
                <td colSpan={showActionsColumn ? 4 : 3} style={{ padding: '24px', textAlign: 'center' }}>
                  <p role="alert">{getErrorMessage(error, 'Không thể tải danh sách loại phòng.')}</p>
                  <Button variant="secondary" onClick={() => void refetch()}>
                    Thử lại
                  </Button>
                </td>
              </tr>
            ) : roomTypes.length === 0 ? (
              <tr>
                <td colSpan={showActionsColumn ? 4 : 3} style={{ padding: '40px', textAlign: 'center', color: '#8c7e74' }}>
                  Chưa có loại phòng nào.
                </td>
              </tr>
            ) : (
              roomTypes.map((rt) => (
                <tr key={rt.id} style={{ borderBottom: '1px solid #f2ece3' }}>
                  <td style={{ padding: '14px 24px', fontSize: '14.5px', fontWeight: 700, color: '#362118' }}>
                    {formatRoomTypeLabel(rt.name)}
                  </td>
                  <td style={{ padding: '14px 20px', fontSize: '14px', color: '#482e24' }}>
                    {rt.maxCapacity} khách
                  </td>
                  <td style={{ padding: '14px 20px', fontSize: '14px', fontWeight: 600, color: '#362118' }}>
                    {rt.baseNightlyRate.toLocaleString('vi-VN')}
                  </td>
                  {showActionsColumn && (
                    <td style={{ padding: '14px 24px', textAlign: 'right' }}>
                      <div style={{ display: 'inline-flex', gap: '8px' }}>
                        {permissions.canEditRoomType && (
                          <Button
                            type="button"
                            variant="outline"
                            onClick={() => handleOpenEdit(rt)}
                            style={{ padding: '5px 12px', fontSize: '12.5px' }}
                          >
                            Sửa
                          </Button>
                        )}
                        {permissions.canDeleteRoomType && (
                          <Button
                            type="button"
                            variant="danger"
                            onClick={() => {
                              setDeleteError('');
                              setDeleteTarget(rt);
                            }}
                            style={{ padding: '5px 12px', fontSize: '12.5px' }}
                          >
                            Xóa
                          </Button>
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

      <RoomTypeFormModal
        isOpen={isFormOpen}
        roomType={editingRoomType}
        onClose={() => {
          setIsFormOpen(false);
          setEditingRoomType(null);
        }}
        onSuccess={() => {
          setIsFormOpen(false);
          setEditingRoomType(null);
          void queryClient.invalidateQueries({ queryKey: ['rooms'] });
          void queryClient.invalidateQueries({ queryKey: ['room-types'] });
        }}
      />

      <ConfirmModal
        isOpen={Boolean(deleteTarget)}
        title={`Xóa loại phòng ${deleteTarget?.name || ''}`}
        message={
          deleteError
            ? `Xác nhận xóa loại phòng ${deleteTarget?.name || ''}? Lỗi: ${deleteError}`
            : `Xác nhận xóa loại phòng ${deleteTarget?.name || ''}? Thao tác này không thể hoàn tác.`
        }
        badge="BR-102"
        confirmText="Xóa loại phòng"
        isDangerous
        isLoading={deleting}
        onConfirm={() => void handleConfirmDelete()}
        onCancel={() => {
          setDeleteTarget(null);
          setDeleteError('');
        }}
      />
    </div>
  );
};
