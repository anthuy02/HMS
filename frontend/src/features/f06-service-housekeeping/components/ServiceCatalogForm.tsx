import { useId, useState } from 'react';
import type { CSSProperties, FormEvent } from 'react';
import { Button } from '../../../components/common/Button';
import { LuxuryInput, LuxurySelect } from '../../../components/common/FormControls';
import { Modal } from '../../../components/common/Modal';
import type { ServiceCatalogItem } from '../../../types/systemConfig.types';
import { validateCatalogForm } from '../../f05-config/validation';
import type { CatalogField } from '../../f05-config/validation';

interface ServiceCatalogFormProps {
  item?: ServiceCatalogItem;
  defaultCategory: ServiceCatalogItem['category'];
  saving: boolean;
  error?: string;
  onSave: (item: ServiceCatalogItem) => void;
  onClose: () => void;
}

const errorTextStyle: CSSProperties = {
  margin: '5px 0 0',
  fontSize: '12px',
  color: '#ba1a1a',
  fontWeight: 500,
};

export function ServiceCatalogForm({
  item,
  defaultCategory,
  saving,
  error,
  onSave,
  onClose,
}: ServiceCatalogFormProps) {
  const formId = useId();
  const isEdit = Boolean(item);
  const [code, setCode] = useState(item?.code ?? '');
  const [name, setName] = useState(item?.name ?? '');
  const [category, setCategory] = useState<ServiceCatalogItem['category']>(item?.category ?? defaultCategory);
  const [price, setPrice] = useState(item ? String(item.unitPrice) : '');
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<CatalogField, string>>>({});

  const currentInput = {
    code,
    name,
    category,
    unitPrice: price,
    active: item?.active ?? true,
  };

  function handleBlur(field: CatalogField) {
    const { fieldErrors: nextErrors } = validateCatalogForm(currentInput, isEdit);
    setFieldErrors((prev) => ({ ...prev, [field]: nextErrors[field] }));
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (saving) return;
    const result = validateCatalogForm(currentInput, isEdit);
    setFieldErrors(result.fieldErrors);
    if (!result.body) return;
    onSave(result.body);
  }

  return (
    <Modal
      isOpen
      onClose={onClose}
      maxWidth="480px"
      title={item ? 'Chỉnh sửa dịch vụ' : 'Thêm dịch vụ'}
      footer={
        <>
          <Button type="button" variant="secondary" onClick={onClose} disabled={saving}>
            Hủy bỏ
          </Button>
          <Button type="submit" form={formId} isLoading={saving} disabled={saving}>
            {item ? 'Lưu thay đổi' : 'Thêm dịch vụ'}
          </Button>
        </>
      }
    >
      <form id={formId} onSubmit={handleSubmit} noValidate style={{ display: 'grid', gap: '14px' }}>
        <div>
          <LuxuryInput
            id={`${formId}-code`}
            label="Mã dịch vụ"
            requiredMark
            type="text"
            placeholder="Ví dụ MB06"
            value={code}
            readOnly={isEdit}
            autoFocus={!isEdit}
            style={isEdit ? { backgroundColor: '#f3eee8', color: '#786c65' } : undefined}
            aria-invalid={fieldErrors.code ? 'true' : undefined}
            aria-describedby={fieldErrors.code ? `${formId}-code-err` : undefined}
            onChange={(event) => {
              setCode(event.target.value);
              if (fieldErrors.code) setFieldErrors((prev) => ({ ...prev, code: undefined }));
            }}
            onBlur={() => handleBlur('code')}
          />
          {fieldErrors.code && (
            <p id={`${formId}-code-err`} style={errorTextStyle}>
              {fieldErrors.code}
            </p>
          )}
        </div>

        <div>
          <LuxuryInput
            id={`${formId}-name`}
            label="Tên món / dịch vụ"
            requiredMark
            type="text"
            value={name}
            autoFocus={isEdit}
            aria-invalid={fieldErrors.name ? 'true' : undefined}
            aria-describedby={fieldErrors.name ? `${formId}-name-err` : undefined}
            onChange={(event) => {
              setName(event.target.value);
              if (fieldErrors.name) setFieldErrors((prev) => ({ ...prev, name: undefined }));
            }}
            onBlur={() => handleBlur('name')}
          />
          {fieldErrors.name && (
            <p id={`${formId}-name-err`} style={errorTextStyle}>
              {fieldErrors.name}
            </p>
          )}
        </div>

        <div>
          <LuxurySelect
            id={`${formId}-category`}
            label="Loại dịch vụ"
            requiredMark
            value={category}
            disabled={isEdit}
            options={[
              { value: 'MINIBAR', label: 'Minibar' },
              { value: 'LAUNDRY', label: 'Giặt ủi' },
            ]}
            onChange={(event) => setCategory(event.target.value === 'LAUNDRY' ? 'LAUNDRY' : 'MINIBAR')}
          />
        </div>

        <div>
          <LuxuryInput
            id={`${formId}-price`}
            label="Đơn giá (VNĐ)"
            requiredMark
            type="text"
            inputMode="numeric"
            value={price}
            aria-invalid={fieldErrors.unitPrice ? 'true' : undefined}
            aria-describedby={fieldErrors.unitPrice ? `${formId}-price-err` : undefined}
            onChange={(event) => {
              setPrice(event.target.value);
              if (fieldErrors.unitPrice) setFieldErrors((prev) => ({ ...prev, unitPrice: undefined }));
            }}
            onBlur={() => handleBlur('unitPrice')}
          />
          {fieldErrors.unitPrice && (
            <p id={`${formId}-price-err`} style={errorTextStyle}>
              {fieldErrors.unitPrice}
            </p>
          )}
        </div>

        {error && (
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
            {error}
          </div>
        )}
      </form>
    </Modal>
  );
}
