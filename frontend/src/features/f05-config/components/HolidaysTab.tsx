import React, { useId, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Pencil, Plus, Trash2 } from 'lucide-react';
import { holidaysQueryKey, systemConfigService } from '../../../api/services/systemConfig.service';
import { useAuth } from '../../../app/providers/AuthProvider';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { Button } from '../../../components/common/Button';
import { ConfirmModal } from '../../../components/common/ConfirmModal';
import { DataTable } from '../../../components/common/DataTable';
import type { Column } from '../../../components/common/DataTable';
import { LuxuryInput } from '../../../components/common/FormControls';
import { Modal } from '../../../components/common/Modal';
import { renderQueryState } from '../../../components/common/queryState';
import type { Holiday, HolidayRequest } from '../../../types/systemConfig.types';
import { validateHolidayForm } from '../validation';
import type { HolidayField } from '../validation';

type HolidayRow = Holiday & { id: string };

function formatMonthDayVN(monthDay: string): string {
  const parts = monthDay.split('-');
  if (parts.length !== 2) return monthDay;
  return `${parts[1]}/${parts[0]}`;
}

const errorTextStyle: React.CSSProperties = {
  margin: '5px 0 0',
  fontSize: '12px',
  color: '#ba1a1a',
  fontWeight: 500,
};

interface HolidayFormModalProps {
  holiday?: Holiday;
  saving: boolean;
  apiError?: string | null;
  onSave: (body: HolidayRequest, oldMonthDay?: string) => void;
  onClose: () => void;
}

const HolidayFormModal: React.FC<HolidayFormModalProps> = ({
  holiday,
  saving,
  apiError,
  onSave,
  onClose,
}) => {
  const formId = useId();
  const [monthDay, setMonthDay] = useState(holiday?.monthDay ?? '');
  const [name, setName] = useState(holiday?.name ?? '');
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<HolidayField, string>>>({});

  const handleFieldBlur = (field: HolidayField) => {
    const { fieldErrors: nextErrors } = validateHolidayForm({ monthDay, name });
    setFieldErrors((prev) => ({ ...prev, [field]: nextErrors[field] }));
  };

  const handleSubmit = (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (saving) return;
    const result = validateHolidayForm({ monthDay, name });
    setFieldErrors(result.fieldErrors);
    if (!result.body) return;
    onSave(result.body, holiday?.monthDay);
  };

  return (
    <Modal
      isOpen
      onClose={() => {
        if (!saving) onClose();
      }}
      maxWidth="460px"
      title={holiday ? 'Chỉnh sửa ngày lễ' : 'Thêm ngày lễ'}
      footer={
        <>
          <Button type="button" variant="secondary" onClick={onClose} disabled={saving}>
            Hủy bỏ
          </Button>
          <Button type="submit" form={formId} isLoading={saving} disabled={saving}>
            {holiday ? 'Lưu thay đổi' : 'Thêm ngày lễ'}
          </Button>
        </>
      }
    >
      <form id={formId} onSubmit={handleSubmit} noValidate style={{ display: 'grid', gap: '14px' }}>
        <div>
          <LuxuryInput
            id={`${formId}-monthDay`}
            label="Ngày lễ (MM-dd)"
            requiredMark
            type="text"
            placeholder="Ví dụ: 09-02"
            value={monthDay}
            autoFocus={!holiday}
            aria-invalid={fieldErrors.monthDay ? 'true' : undefined}
            aria-describedby={fieldErrors.monthDay ? `${formId}-monthDay-err` : undefined}
            onChange={(e) => {
              setMonthDay(e.target.value);
              if (fieldErrors.monthDay) {
                setFieldErrors((prev) => ({ ...prev, monthDay: undefined }));
              }
            }}
            onBlur={() => handleFieldBlur('monthDay')}
          />
          {fieldErrors.monthDay && (
            <p id={`${formId}-monthDay-err`} style={errorTextStyle}>
              {fieldErrors.monthDay}
            </p>
          )}
        </div>

        <div>
          <LuxuryInput
            id={`${formId}-name`}
            label="Tên ngày lễ"
            requiredMark
            type="text"
            placeholder="Ví dụ: Quốc khánh"
            value={name}
            autoFocus={Boolean(holiday)}
            aria-invalid={fieldErrors.name ? 'true' : undefined}
            aria-describedby={fieldErrors.name ? `${formId}-name-err` : undefined}
            onChange={(e) => {
              setName(e.target.value);
              if (fieldErrors.name) {
                setFieldErrors((prev) => ({ ...prev, name: undefined }));
              }
            }}
            onBlur={() => handleFieldBlur('name')}
          />
          {fieldErrors.name && (
            <p id={`${formId}-name-err`} style={errorTextStyle}>
              {fieldErrors.name}
            </p>
          )}
        </div>

        {apiError && (
          <div
            role="alert"
            style={{
              padding: '10px 12px',
              backgroundColor: '#fef2f2',
              color: '#ba1a1a',
              borderRadius: '8px',
              border: '1px solid #fecaca',
              fontSize: '13px',
            }}
          >
            {apiError}
          </div>
        )}
      </form>
    </Modal>
  );
};

export const HolidaysTab: React.FC = () => {
  const queryClient = useQueryClient();
  const { role } = useAuth();
  const { notify } = useNotification();
  const canEdit = role === 'ADMIN';

  const [currentPage, setCurrentPage] = useState(1);
  const [editor, setEditor] = useState<Holiday | 'new' | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<Holiday | null>(null);
  const [apiError, setApiError] = useState<string | null>(null);

  const holidaysQuery = useQuery({
    queryKey: holidaysQueryKey,
    queryFn: systemConfigService.getHolidays,
  });

  const saveMutation = useMutation({
    mutationFn: async ({ body, oldMonthDay }: { body: HolidayRequest; oldMonthDay?: string }) => {
      if (oldMonthDay) {
        return systemConfigService.updateHoliday(oldMonthDay, body);
      }
      return systemConfigService.createHoliday(body);
    },
    onSuccess: async (saved, vars) => {
      setApiError(null);
      await queryClient.invalidateQueries({ queryKey: holidaysQueryKey });
      setEditor(null);
      notify({
        type: 'success',
        message: vars.oldMonthDay
          ? `Đã cập nhật ngày lễ ${formatMonthDayVN(saved.monthDay)}.`
          : `Đã thêm ngày lễ ${formatMonthDayVN(saved.monthDay)}.`,
      });
    },
    onError: (err: Error) => {
      setApiError(err.message || 'Không thể lưu ngày lễ.');
    },
  });

  const deleteMutation = useMutation({
    mutationFn: systemConfigService.deleteHoliday,
    onSuccess: async (_data, monthDay) => {
      await queryClient.invalidateQueries({ queryKey: holidaysQueryKey });
      setDeleteTarget(null);
      notify({
        type: 'success',
        message: `Đã xóa ngày lễ ${formatMonthDayVN(monthDay)}.`,
      });
    },
    onError: (err: Error) => {
      notify({
        type: 'error',
        message: err.message || 'Không thể xóa ngày lễ.',
      });
    },
  });

  const queryState = renderQueryState(holidaysQuery);
  if (queryState) return <div style={{ padding: '28px 32px' }}>{queryState}</div>;

  const rows: HolidayRow[] = (holidaysQuery.data ?? []).map((h) => ({ ...h, id: h.monthDay }));

  const columns: Column<HolidayRow>[] = [
    {
      key: 'monthDay',
      header: 'Ngày lễ (dd/MM)',
      width: '22%',
      render: (h) => (
        <strong style={{ fontSize: '14px', color: '#362118' }}>
          {formatMonthDayVN(h.monthDay)}
        </strong>
      ),
    },
    {
      key: 'name',
      header: 'Tên ngày lễ',
      width: canEdit ? '60%' : '78%',
      render: (h) => <span style={{ fontSize: '14px', color: '#482e24', fontWeight: 500 }}>{h.name}</span>,
    },
  ];

  if (canEdit) {
    columns.push({
      key: 'actions',
      header: 'Thao tác',
      width: '18%',
      align: 'right',
      render: (h) => (
        <div style={{ display: 'inline-flex', alignItems: 'center', gap: '8px' }}>
          <Button
            type="button"
            variant="ghost"
            size="icon"
            icon={<Pencil size={16} aria-hidden="true" />}
            title="Sửa ngày lễ"
            aria-label={`Sửa ngày lễ ${h.monthDay}`}
            onClick={() => {
              setApiError(null);
              saveMutation.reset();
              setEditor(h);
            }}
          />
          <Button
            type="button"
            variant="ghost"
            size="icon"
            icon={<Trash2 size={16} aria-hidden="true" />}
            title="Xóa ngày lễ"
            aria-label={`Xóa ngày lễ ${h.monthDay}`}
            onClick={() => {
              deleteMutation.reset();
              setDeleteTarget(h);
            }}
          />
        </div>
      ),
    });
  }

  const editingHoliday = editor && editor !== 'new' ? editor : undefined;

  return (
    <div className="hms-fade-in" style={{ padding: '28px 32px' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', flexWrap: 'wrap', gap: '12px', marginBottom: '20px' }}>
        <div>
          <h3 style={{ fontSize: '16px', fontWeight: 700, color: '#362118', margin: '0 0 4px' }}>
            Danh sách ngày lễ dương lịch
          </h3>
          <p style={{ fontSize: '13px', color: '#73675e', margin: 0 }}>
            Thay đổi chỉ áp dụng cho đơn tạo sau (BR-55).
          </p>
        </div>

        {canEdit && (
          <Button
            type="button"
            icon={<Plus size={16} aria-hidden="true" />}
            onClick={() => {
              setApiError(null);
              saveMutation.reset();
              setEditor('new');
            }}
          >
            Thêm ngày lễ
          </Button>
        )}
      </div>

      {!canEdit && (
        <p role="status" style={{ margin: '0 0 18px', fontSize: '13px', color: '#73675e', padding: '10px 14px', backgroundColor: '#faf7f2', borderRadius: '8px', border: '1px solid #ede4d5' }}>
          Chế độ chỉ xem. Chỉ Quản trị viên (ADMIN) mới được phép thêm, sửa hoặc xóa ngày lễ.
        </p>
      )}

      <DataTable
        columns={columns}
        data={rows}
        currentPage={currentPage}
        onPageChange={setCurrentPage}
        pageSize={10}
        itemLabel="ngày lễ"
        emptyMessage="Chưa có ngày lễ nào được cấu hình."
      />

      {canEdit && editor && (
        <HolidayFormModal
          key={editingHoliday?.monthDay ?? 'new'}
          holiday={editingHoliday}
          saving={saveMutation.isPending}
          apiError={apiError}
          onSave={(body, oldMonthDay) => saveMutation.mutate({ body, oldMonthDay })}
          onClose={() => {
            if (!saveMutation.isPending) {
              setApiError(null);
              setEditor(null);
            }
          }}
        />
      )}

      {canEdit && deleteTarget && (
        <ConfirmModal
          isOpen
          title="Xóa ngày lễ"
          message={`Bạn có chắc chắn muốn xóa ngày lễ "${deleteTarget.name}" (${formatMonthDayVN(deleteTarget.monthDay)})?`}
          confirmText="Xóa ngày lễ"
          isDangerous
          isLoading={deleteMutation.isPending}
          onCancel={() => {
            if (!deleteMutation.isPending) setDeleteTarget(null);
          }}
          onConfirm={() => deleteMutation.mutate(deleteTarget.monthDay)}
        />
      )}
    </div>
  );
};
