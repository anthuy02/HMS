import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Pencil, Plus, RotateCcw, Ban } from 'lucide-react';
import { serviceCatalogQueryKey, serviceHkService } from '../../../api/services/serviceHk.service';
import { useAuth } from '../../../app/providers/AuthProvider';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { Button } from '../../../components/common/Button';
import { ConfirmModal } from '../../../components/common/ConfirmModal';
import { DataTable } from '../../../components/common/DataTable';
import type { Column } from '../../../components/common/DataTable';
import { PageHeader } from '../../../components/common/PageHeader';
import { SegmentedControl } from '../../../components/common/SegmentedControl';
import { StatusBadge } from '../../../components/common/StatusBadge';
import type { ServiceCatalogItem } from '../../../types/systemConfig.types';
import { formatCurrencyVND } from '../../../utils/formatters';
import { ServiceCatalogForm } from '../components/ServiceCatalogForm';

type CatalogRow = ServiceCatalogItem & { id: string };
type CatalogFilter = 'ALL' | ServiceCatalogItem['category'];
const filters: { value: CatalogFilter; label: string }[] = [
  { value: 'ALL', label: 'Tất cả' },
  { value: 'MINIBAR', label: 'Minibar' },
  { value: 'LAUNDRY', label: 'Giặt ủi' },
];

export function ServiceCatalogPage() {
  const { role } = useAuth();
  const { notify } = useNotification();
  const queryClient = useQueryClient();
  const canEdit = role === 'ADMIN' && serviceHkService.canEditCatalog;
  const [filter, setFilter] = useState<CatalogFilter>('ALL');
  const [currentPage, setCurrentPage] = useState(1);
  const [editor, setEditor] = useState<ServiceCatalogItem | 'new' | null>(null);
  const [deactivate, setDeactivate] = useState<ServiceCatalogItem | null>(null);

  const { data: items = [], isPending, isError, refetch } = useQuery({
    queryKey: serviceCatalogQueryKey,
    queryFn: serviceHkService.getCatalogItems,
  });

  const save = useMutation({
    mutationFn: async ({
      item,
      existingCode,
    }: {
      item: ServiceCatalogItem;
      existingCode?: string;
      actionType?: 'deactivate' | 'reactivate';
    }) => {
      if (!canEdit) throw new Error('Không có quyền thay đổi danh mục dịch vụ.');
      return serviceHkService.saveCatalogItem(item, role, existingCode);
    },
    onSuccess: async (item, action) => {
      await queryClient.invalidateQueries({ queryKey: serviceCatalogQueryKey });
      setEditor(null);
      setDeactivate(null);
      const message =
        action.actionType === 'deactivate'
          ? `Đã ngừng phục vụ ${item.name}.`
          : action.actionType === 'reactivate'
            ? `Đã mở phục vụ lại ${item.name}.`
            : `Đã lưu ${item.name}.`;
      notify({ type: 'success', message });
    },
    onError: (error, action) => {
      if (action.actionType === 'deactivate' || action.actionType === 'reactivate') {
        notify({ type: 'error', message: error.message });
      }
    },
  });

  const rows = items
    .filter((item) => (canEdit || item.active) && (filter === 'ALL' || item.category === filter))
    .map((item) => ({ ...item, id: item.code }));

  const columns: Column<CatalogRow>[] = [
    {
      key: 'code',
      header: 'Mã dịch vụ',
      width: '14%',
      render: (item) => <strong style={{ fontSize: '14.5px', color: '#362118' }}>{item.code}</strong>,
    },
    {
      key: 'name',
      header: 'Tên món / dịch vụ',
      width: canEdit ? '30%' : '42%',
      render: (item) => <strong style={{ fontSize: '14px', color: item.active ? '#362118' : '#786c65' }}>{item.name}</strong>,
    },
    {
      key: 'category',
      header: 'Loại',
      width: '14%',
      render: (item) => <StatusBadge status={item.category} />,
    },
    {
      key: 'unitPrice',
      header: 'Đơn giá (VNĐ)',
      width: '16%',
      render: (item) => (
        <strong style={{ fontSize: '14.5px', color: '#362118', whiteSpace: 'nowrap' }}>
          {formatCurrencyVND(item.unitPrice)}
        </strong>
      ),
    },
  ];

  if (canEdit) {
    columns.push(
      {
        key: 'status',
        header: 'Trạng thái',
        width: '14%',
        render: (item) => (
          <span
            style={{
              display: 'inline-block',
              padding: '3px 10px',
              borderRadius: '9999px',
              fontSize: '12px',
              fontWeight: 600,
              backgroundColor: item.active ? '#dcfce7' : '#fee2e2',
              color: item.active ? '#15803d' : '#b91c1c',
              border: item.active ? '1px solid #86efac' : '1px solid #fca5a5',
              whiteSpace: 'nowrap',
            }}
          >
            {item.active ? 'Đang phục vụ' : 'Ngừng phục vụ'}
          </span>
        ),
      },
      {
        key: 'actions',
        header: 'Thao tác',
        width: '12%',
        align: 'right',
        render: (item) => (
          <div style={{ display: 'inline-flex', alignItems: 'center', gap: '8px' }}>
            <Button
              type="button"
              variant="ghost"
              size="icon"
              icon={<Pencil size={16} aria-hidden="true" />}
              title="Sửa dịch vụ"
              aria-label={`Sửa dịch vụ ${item.code}`}
              onClick={() => {
                save.reset();
                setEditor(item);
              }}
            />
            {item.active ? (
              <Button
                type="button"
                variant="ghost"
                size="icon"
                icon={<Ban size={16} aria-hidden="true" />}
                title="Ngừng phục vụ"
                aria-label={`Ngừng phục vụ ${item.code}`}
                onClick={() => {
                  save.reset();
                  setDeactivate(item);
                }}
              />
            ) : (
              <Button
                type="button"
                variant="outline"
                size="sm"
                icon={<RotateCcw size={14} aria-hidden="true" />}
                aria-label={`Phục vụ lại ${item.code}`}
                disabled={save.isPending}
                onClick={() => {
                  save.reset();
                  save.mutate({
                    item: { ...item, active: true },
                    existingCode: item.code,
                    actionType: 'reactivate',
                  });
                }}
              >
                Phục vụ lại
              </Button>
            )}
          </div>
        ),
      },
    );
  }

  const editedItem = editor && editor !== 'new' ? editor : undefined;
  return (
    <section style={{ maxWidth: '1400px', margin: '0 auto' }}>
      <PageHeader
        title="Danh mục dịch vụ"
        subtitle="Quản lý danh sách đồ uống Minibar, dịch vụ Giặt ủi và đơn giá niêm yết toàn khách sạn."
        actions={
          canEdit && (
            <Button
              type="button"
              icon={<Plus size={16} aria-hidden="true" />}
              onClick={() => {
                save.reset();
                setEditor('new');
              }}
            >
              Thêm dịch vụ
            </Button>
          )
        }
      />

      <div className="hms-fade-up" style={{ marginBottom: '20px' }}>
        <SegmentedControl
          label="Lọc loại dịch vụ"
          options={filters}
          value={filter}
          onChange={(value) => {
            setFilter(value);
            setCurrentPage(1);
          }}
        />
      </div>

      {isPending ? (
        <p role="status">Đang tải danh mục dịch vụ…</p>
      ) : isError && items.length === 0 ? (
        <div role="alert">
          <p>Không thể tải danh mục dịch vụ.</p>
          <Button type="button" variant="secondary" onClick={() => void refetch()}>
            Thử lại
          </Button>
        </div>
      ) : (
        <DataTable
          columns={columns}
          data={rows}
          currentPage={currentPage}
          onPageChange={setCurrentPage}
          itemLabel="dịch vụ"
          emptyMessage={items.length ? 'Không tìm thấy dịch vụ phù hợp.' : 'Chưa có dịch vụ.'}
        />
      )}

      {canEdit && editor && (
        <ServiceCatalogForm
          key={editedItem?.code ?? 'new'}
          item={editedItem}
          defaultCategory={filter === 'LAUNDRY' ? 'LAUNDRY' : 'MINIBAR'}
          saving={save.isPending}
          error={save.error?.message}
          onSave={(item) => save.mutate({ item, existingCode: editedItem?.code })}
          onClose={() => {
            if (!save.isPending) setEditor(null);
          }}
        />
      )}

      {canEdit && deactivate && (
        <ConfirmModal
          isOpen
          title="Ngừng phục vụ"
          message={`${deactivate.name} sẽ chuyển sang trạng thái ngừng phục vụ và không còn hiện khi ghi dịch vụ mới.`}
          confirmText="Ngừng phục vụ"
          isDangerous
          isLoading={save.isPending}
          onCancel={() => {
            if (!save.isPending) setDeactivate(null);
          }}
          onConfirm={() =>
            save.mutate({
              item: { ...deactivate, active: false },
              existingCode: deactivate.code,
              actionType: 'deactivate',
            })
          }
        />
      )}
    </section>
  );
}
