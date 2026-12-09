import { useId, useState } from 'react';
import type { FormEvent } from 'react';
import { Button } from '../../../components/common/Button';
import { LuxuryInput, LuxurySelect } from '../../../components/common/FormControls';
import { Modal } from '../../../components/common/Modal';
import type { ServiceCatalogItem } from '../../../types/systemConfig.types';

interface ServiceCatalogFormProps {
  item?: ServiceCatalogItem;
  defaultCategory: ServiceCatalogItem['category'];
  saving: boolean;
  error?: string;
  onSave: (item: ServiceCatalogItem) => void;
  onClose: () => void;
}

export function ServiceCatalogForm({ item, defaultCategory, saving, error, onSave, onClose }: ServiceCatalogFormProps) {
  const formId = useId();
  const [code, setCode] = useState(item?.code ?? '');
  const [name, setName] = useState(item?.name ?? '');
  const [category, setCategory] = useState(item?.category ?? defaultCategory);
  const [price, setPrice] = useState(item ? String(item.unitPrice) : '');

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!saving) onSave({ code, name, category, unitPrice: Number(price), active: item?.active ?? true });
  }

  return (
    <Modal
      isOpen
      onClose={onClose}
      maxWidth="480px"
      title={item ? 'Chỉnh sửa dịch vụ' : 'Thêm dịch vụ'}
      footer={
        <>
          <Button type="button" variant="secondary" onClick={onClose} disabled={saving}>Hủy bỏ</Button>
          <Button type="submit" form={formId} isLoading={saving}>{item ? 'Lưu thay đổi' : 'Thêm dịch vụ'}</Button>
        </>
      }
    >
      <form id={formId} onSubmit={handleSubmit} style={{ display: 'grid', gap: '14px' }}>
        <LuxuryInput
          id={`${formId}-code`} label="Mã dịch vụ" requiredMark required pattern="[A-Za-z0-9]{2,10}"
          title="Từ 2 đến 10 ký tự chữ hoặc số" maxLength={10} placeholder="Ví dụ MB06"
          value={code} readOnly={Boolean(item)} autoFocus={!item} onChange={(event) => setCode(event.target.value)}
        />
        <LuxuryInput
          id={`${formId}-name`} label="Tên món / dịch vụ" requiredMark required maxLength={100}
          value={name} autoFocus={Boolean(item)} onChange={(event) => setName(event.target.value)}
        />
        <LuxurySelect
          id={`${formId}-category`} label="Loại dịch vụ" requiredMark value={category} disabled={Boolean(item)}
          options={[{ value: 'MINIBAR', label: 'Minibar' }, { value: 'LAUNDRY', label: 'Giặt ủi' }]}
          onChange={(event) => setCategory(event.target.value === 'LAUNDRY' ? 'LAUNDRY' : 'MINIBAR')}
        />
        <LuxuryInput
          id={`${formId}-price`} label="Đơn giá (VNĐ)" requiredMark required type="number"
          value={price} min={1} max={5_000_000} step={1} onChange={(event) => setPrice(event.target.value)}
        />
        {error && <p role="alert" style={{ margin: 0, fontSize: '13px', color: '#ba1a1a' }}>{error}</p>}
      </form>
    </Modal>
  );
}
