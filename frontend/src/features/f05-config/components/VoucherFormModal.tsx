import React, { useEffect, useId, useRef, useState } from 'react';
import { Button } from '../../../components/common/Button';
import { LuxuryInput, LuxurySelect } from '../../../components/common/FormControls';
import { Modal } from '../../../components/common/Modal';
import type { Voucher, VoucherRequest } from '../../../types/systemConfig.types';
import { validateVoucherForm } from '../validation';
import type { VoucherField } from '../validation';

const errorTextStyle: React.CSSProperties = {
  margin: '5px 0 0',
  fontSize: '12px',
  color: '#ba1a1a',
  fontWeight: 500,
};

interface VoucherFormModalProps {
  voucher?: Voucher;
  saving: boolean;
  apiError?: string | null;
  onSave: (body: VoucherRequest, isEdit: boolean) => void;
  onClose: () => void;
}

export const VoucherFormModal: React.FC<VoucherFormModalProps> = ({
  voucher,
  saving,
  apiError,
  onSave,
  onClose,
}) => {
  const formId = useId();
  const isEdit = Boolean(voucher);

  const [code, setCode] = useState(voucher?.code ?? '');
  const [type, setType] = useState<'PERCENT' | 'FIXED'>(voucher?.type ?? 'PERCENT');
  const [value, setValue] = useState(voucher ? String(voucher.value) : '');
  const [maxDiscount, setMaxDiscount] = useState(
    voucher && voucher.maxDiscount !== null ? String(voucher.maxDiscount) : '',
  );
  const [minNights, setMinNights] = useState(voucher ? String(voucher.minNights) : '1');
  const [validFrom, setValidFrom] = useState(voucher?.validFrom ?? '');
  const [validTo, setValidTo] = useState(voucher?.validTo ?? '');
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<VoucherField, string>>>({});
  const submittingRef = useRef(false);

  useEffect(() => {
    if (!saving) {
      submittingRef.current = false;
    }
  }, [saving]);

  const currentInput = {
    code,
    type,
    value,
    maxDiscount: type === 'FIXED' ? '' : maxDiscount,
    minNights,
    validFrom,
    validTo,
  };

  const handleFieldBlur = (field: VoucherField) => {
    const { fieldErrors: nextErrors } = validateVoucherForm(currentInput, isEdit);
    setFieldErrors((prev) => ({ ...prev, [field]: nextErrors[field] }));
  };

  const handleTypeChange = (nextType: 'PERCENT' | 'FIXED') => {
    setType(nextType);
    setFieldErrors((prev) => ({
      ...prev,
      type: undefined,
      value: undefined,
      maxDiscount: undefined,
    }));
  };

  const handleSubmit = (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (saving || submittingRef.current) return;
    const result = validateVoucherForm(currentInput, isEdit);
    setFieldErrors(result.fieldErrors);
    if (!result.body) return;
    submittingRef.current = true;
    onSave(result.body, isEdit);
  };

  return (
    <Modal
      isOpen
      onClose={() => {
        if (!saving) onClose();
      }}
      maxWidth="520px"
      title={isEdit ? `Chỉnh sửa voucher ${voucher?.code}` : 'Tạo voucher mới'}
      footer={
        <>
          <Button type="button" variant="secondary" onClick={onClose} disabled={saving}>
            Hủy bỏ
          </Button>
          <Button type="submit" form={formId} isLoading={saving} disabled={saving}>
            Lưu
          </Button>
        </>
      }
    >
      <form id={formId} onSubmit={handleSubmit} noValidate style={{ display: 'grid', gap: '14px' }}>
        <div>
          <LuxuryInput
            id={`${formId}-code`}
            label="Mã voucher"
            requiredMark
            type="text"
            placeholder="Ví dụ: SUMMER25"
            value={code}
            readOnly={isEdit}
            autoFocus={!isEdit}
            style={isEdit ? { backgroundColor: '#f3eee8', color: '#786c65' } : undefined}
            aria-invalid={fieldErrors.code ? 'true' : undefined}
            aria-describedby={fieldErrors.code ? `${formId}-code-err` : undefined}
            onChange={(e) => {
              setCode(e.target.value);
              if (fieldErrors.code) {
                setFieldErrors((prev) => ({ ...prev, code: undefined }));
              }
            }}
            onBlur={() => handleFieldBlur('code')}
          />
          {fieldErrors.code && (
            <p id={`${formId}-code-err`} style={errorTextStyle}>
              {fieldErrors.code}
            </p>
          )}
        </div>

        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px' }}>
          <div>
            <LuxurySelect
              id={`${formId}-type`}
              label="Loại giảm giá"
              requiredMark
              value={type}
              options={[
                { value: 'PERCENT', label: 'Phần trăm (%)' },
                { value: 'FIXED', label: 'Số tiền cố định (VNĐ)' },
              ]}
              onChange={(e) => handleTypeChange(e.target.value === 'FIXED' ? 'FIXED' : 'PERCENT')}
            />
          </div>

          <div>
            <LuxuryInput
              id={`${formId}-value`}
              label={type === 'PERCENT' ? 'Giá trị (%)' : 'Giá trị (VNĐ)'}
              requiredMark
              type="text"
              inputMode={type === 'PERCENT' ? 'decimal' : 'numeric'}
              placeholder={type === 'PERCENT' ? 'Ví dụ: 10' : 'Ví dụ: 300000'}
              value={value}
              aria-invalid={fieldErrors.value ? 'true' : undefined}
              aria-describedby={fieldErrors.value ? `${formId}-value-err` : undefined}
              onChange={(e) => {
                setValue(e.target.value);
                if (fieldErrors.value) {
                  setFieldErrors((prev) => ({ ...prev, value: undefined }));
                }
              }}
              onBlur={() => handleFieldBlur('value')}
            />
            {fieldErrors.value && (
              <p id={`${formId}-value-err`} style={errorTextStyle}>
                {fieldErrors.value}
              </p>
            )}
          </div>
        </div>

        {type === 'PERCENT' && (
          <div>
            <LuxuryInput
              id={`${formId}-maxDiscount`}
              label="Trần giảm tối đa (VNĐ)"
              type="text"
              inputMode="numeric"
              placeholder="Để trống nếu không trần"
              value={maxDiscount}
              aria-invalid={fieldErrors.maxDiscount ? 'true' : undefined}
              aria-describedby={fieldErrors.maxDiscount ? `${formId}-maxDiscount-err` : undefined}
              onChange={(e) => {
                setMaxDiscount(e.target.value);
                if (fieldErrors.maxDiscount) {
                  setFieldErrors((prev) => ({ ...prev, maxDiscount: undefined }));
                }
              }}
              onBlur={() => handleFieldBlur('maxDiscount')}
            />
            {fieldErrors.maxDiscount && (
              <p id={`${formId}-maxDiscount-err`} style={errorTextStyle}>
                {fieldErrors.maxDiscount}
              </p>
            )}
          </div>
        )}

        <div>
          <LuxuryInput
            id={`${formId}-minNights`}
            label="Số đêm tối thiểu"
            requiredMark
            type="text"
            inputMode="numeric"
            value={minNights}
            aria-invalid={fieldErrors.minNights ? 'true' : undefined}
            aria-describedby={fieldErrors.minNights ? `${formId}-minNights-err` : undefined}
            onChange={(e) => {
              setMinNights(e.target.value);
              if (fieldErrors.minNights) {
                setFieldErrors((prev) => ({ ...prev, minNights: undefined }));
              }
            }}
            onBlur={() => handleFieldBlur('minNights')}
          />
          {fieldErrors.minNights && (
            <p id={`${formId}-minNights-err`} style={errorTextStyle}>
              {fieldErrors.minNights}
            </p>
          )}
        </div>

        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px' }}>
          <div>
            <LuxuryInput
              id={`${formId}-validFrom`}
              label="Hiệu lực từ"
              requiredMark
              type="date"
              value={validFrom}
              aria-invalid={fieldErrors.validFrom ? 'true' : undefined}
              aria-describedby={fieldErrors.validFrom ? `${formId}-validFrom-err` : undefined}
              onChange={(e) => {
                setValidFrom(e.target.value);
                if (fieldErrors.validFrom || fieldErrors.validTo) {
                  setFieldErrors((prev) => ({ ...prev, validFrom: undefined, validTo: undefined }));
                }
              }}
              onBlur={() => handleFieldBlur('validFrom')}
            />
            {fieldErrors.validFrom && (
              <p id={`${formId}-validFrom-err`} style={errorTextStyle}>
                {fieldErrors.validFrom}
              </p>
            )}
          </div>

          <div>
            <LuxuryInput
              id={`${formId}-validTo`}
              label="Hiệu lực đến"
              requiredMark
              type="date"
              value={validTo}
              aria-invalid={fieldErrors.validTo ? 'true' : undefined}
              aria-describedby={fieldErrors.validTo ? `${formId}-validTo-err` : undefined}
              onChange={(e) => {
                setValidTo(e.target.value);
                if (fieldErrors.validTo) {
                  setFieldErrors((prev) => ({ ...prev, validTo: undefined }));
                }
              }}
              onBlur={() => handleFieldBlur('validTo')}
            />
            {fieldErrors.validTo && (
              <p id={`${formId}-validTo-err`} style={errorTextStyle}>
                {fieldErrors.validTo}
              </p>
            )}
          </div>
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
