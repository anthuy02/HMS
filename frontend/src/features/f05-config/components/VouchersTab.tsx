import React, { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Pencil, Plus } from 'lucide-react';
import { systemConfigService, vouchersQueryKey } from '../../../api/services/systemConfig.service';
import { useAuth } from '../../../app/providers/AuthProvider';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { Button } from '../../../components/common/Button';
import { DataTable } from '../../../components/common/DataTable';
import type { Column } from '../../../components/common/DataTable';
import { renderQueryState } from '../../../components/common/queryState';
import type { Voucher, VoucherRequest } from '../../../types/systemConfig.types';
import { VoucherFormModal } from './VoucherFormModal';

type VoucherRow = Voucher & { id: string };

function formatVndAmount(amount: number): string {
  return `${new Intl.NumberFormat('vi-VN').format(amount)}đ`;
}

function formatIsoDateVN(isoDate: string): string {
  const parts = isoDate.split('-');
  if (parts.length !== 3) return isoDate;
  return `${parts[2]}/${parts[1]}/${parts[0]}`;
}

export const VouchersTab: React.FC = () => {
  const queryClient = useQueryClient();
  const { role } = useAuth();
  const { notify } = useNotification();
  const canEdit = role === 'MANAGER';

  const [currentPage, setCurrentPage] = useState(1);
  const [editor, setEditor] = useState<Voucher | 'new' | null>(null);
  const [apiError, setApiError] = useState<string | null>(null);

  const vouchersQuery = useQuery({
    queryKey: vouchersQueryKey,
    queryFn: systemConfigService.getVouchers,
  });

  const saveMutation = useMutation({
    mutationFn: async ({ body, isEdit }: { body: VoucherRequest; isEdit: boolean }) => {
      if (isEdit) {
        return systemConfigService.updateVoucher(body.code, body);
      }
      return systemConfigService.createVoucher(body);
    },
    onSuccess: async (saved, vars) => {
      setApiError(null);
      await queryClient.invalidateQueries({ queryKey: vouchersQueryKey });
      setEditor(null);
      notify({
        type: 'success',
        message: vars.isEdit
          ? `Đã cập nhật voucher ${saved.code}.`
          : `Đã tạo voucher ${saved.code}.`,
      });
    },
    onError: (err: Error) => {
      setApiError(err.message || 'Không thể lưu voucher.');
    },
  });

  const queryState = renderQueryState(vouchersQuery);
  if (queryState) return <div style={{ padding: '28px 32px' }}>{queryState}</div>;

  const rows: VoucherRow[] = (vouchersQuery.data ?? []).map((v) => ({ ...v, id: v.code }));

  const columns: Column<VoucherRow>[] = [
    {
      key: 'code',
      header: 'Mã voucher',
      width: '16%',
      render: (v) => <strong style={{ fontSize: '14px', color: '#362118' }}>{v.code}</strong>,
    },
    {
      key: 'type',
      header: 'Loại',
      width: '14%',
      render: (v) => (
        <span
          style={{
            display: 'inline-block',
            padding: '3px 10px',
            borderRadius: '9999px',
            fontSize: '12px',
            fontWeight: 600,
            backgroundColor: v.type === 'PERCENT' ? '#e0ebff' : '#e0f4eb',
            color: v.type === 'PERCENT' ? '#244ba8' : '#126445',
          }}
        >
          {v.type === 'PERCENT' ? 'Phần trăm' : 'Số tiền cố định'}
        </span>
      ),
    },
    {
      key: 'value',
      header: 'Giá trị',
      width: '14%',
      render: (v) => (
        <strong style={{ fontSize: '14px', color: '#362118', whiteSpace: 'nowrap' }}>
          {v.type === 'PERCENT' ? `${v.value}%` : formatVndAmount(v.value)}
        </strong>
      ),
    },
    {
      key: 'maxDiscount',
      header: 'Trần giảm',
      width: '15%',
      render: (v) => (
        <span style={{ fontSize: '13.5px', color: '#482e24', whiteSpace: 'nowrap' }}>
          {v.maxDiscount === null || v.maxDiscount === undefined
            ? 'Không trần'
            : formatVndAmount(v.maxDiscount)}
        </span>
      ),
    },
    {
      key: 'minNights',
      header: 'Số đêm tối thiểu',
      width: '13%',
      render: (v) => <span style={{ fontSize: '13.5px', color: '#482e24' }}>{v.minNights} đêm</span>,
    },
    {
      key: 'validity',
      header: 'Hiệu lực',
      width: canEdit ? '20%' : '28%',
      render: (v) => (
        <span style={{ fontSize: '13px', color: '#5c4638', whiteSpace: 'nowrap' }}>
          {formatIsoDateVN(v.validFrom)} – {formatIsoDateVN(v.validTo)}
        </span>
      ),
    },
  ];

  if (canEdit) {
    columns.push({
      key: 'actions',
      header: 'Thao tác',
      width: '8%',
      align: 'right',
      render: (v) => (
        <Button
          type="button"
          variant="ghost"
          size="icon"
          icon={<Pencil size={16} aria-hidden="true" />}
          title="Sửa voucher"
          aria-label={`Sửa voucher ${v.code}`}
          onClick={() => {
            setApiError(null);
            saveMutation.reset();
            setEditor(v);
          }}
        />
      ),
    });
  }

  const editingVoucher = editor && editor !== 'new' ? editor : undefined;

  return (
    <div className="hms-fade-in" style={{ padding: '28px 32px' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', flexWrap: 'wrap', gap: '12px', marginBottom: '20px' }}>
        <div>
          <h3 style={{ fontSize: '16px', fontWeight: 700, color: '#362118', margin: '0 0 4px' }}>
            Danh sách Voucher khuyến mãi
          </h3>
          <p style={{ fontSize: '13px', color: '#73675e', margin: 0 }}>
            Voucher đã gắn vào đơn giữ điều kiện lúc đặt (BR-55).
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
            Tạo voucher
          </Button>
        )}
      </div>

      {!canEdit && (
        <p role="status" style={{ margin: '0 0 18px', fontSize: '13px', color: '#73675e', padding: '10px 14px', backgroundColor: '#faf7f2', borderRadius: '8px', border: '1px solid #ede4d5' }}>
          Chế độ chỉ xem. Chỉ Quản lý (MANAGER) mới được phép tạo hoặc chỉnh sửa voucher.
        </p>
      )}

      <DataTable
        columns={columns}
        data={rows}
        currentPage={currentPage}
        onPageChange={setCurrentPage}
        pageSize={10}
        itemLabel="voucher"
        emptyMessage="Chưa có voucher khuyến mãi nào."
      />

      {canEdit && editor && (
        <VoucherFormModal
          key={editingVoucher?.code ?? 'new'}
          voucher={editingVoucher}
          saving={saveMutation.isPending}
          apiError={apiError}
          onSave={(body, isEdit) => saveMutation.mutate({ body, isEdit })}
          onClose={() => {
            if (!saveMutation.isPending) {
              setApiError(null);
              setEditor(null);
            }
          }}
        />
      )}
    </div>
  );
};
