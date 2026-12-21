import React, { useEffect, useId, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Save } from 'lucide-react';
import { systemConfigQueryKey, systemConfigService } from '../../../api/services/systemConfig.service';
import { useAuth } from '../../../app/providers/AuthProvider';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { Button } from '../../../components/common/Button';
import { LuxuryInput } from '../../../components/common/FormControls';
import { renderQueryState } from '../../../components/common/queryState';
import { validateConfigForm } from '../validation';
import type { ConfigField } from '../validation';

function formatUpdatedAtVN(iso: string): string {
  if (!iso) return '—';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    dateStyle: 'short',
    timeStyle: 'medium',
  }).format(date);
}

const errorTextStyle: React.CSSProperties = {
  margin: '5px 0 0',
  fontSize: '12px',
  color: '#ba1a1a',
  fontWeight: 500,
};

export const FinanceParamsTab: React.FC = () => {
  const formId = useId();
  const queryClient = useQueryClient();
  const { role } = useAuth();
  const { notify } = useNotification();
  const canEdit = role === 'ADMIN';

  const configQuery = useQuery({
    queryKey: systemConfigQueryKey,
    queryFn: systemConfigService.getConfig,
  });

  const [depositRate, setDepositRate] = useState('');
  const [serviceFeeRate, setServiceFeeRate] = useState('');
  const [vatRate, setVatRate] = useState('');
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<ConfigField, string>>>({});
  const [apiError, setApiError] = useState<string | null>(null);
  const [savedNotice, setSavedNotice] = useState(false);

  useEffect(() => {
    if (configQuery.data) {
      setDepositRate(String(configQuery.data.depositRatePercent));
      setServiceFeeRate(String(configQuery.data.serviceFeeRatePercent));
      setVatRate(String(configQuery.data.vatRatePercent));
    }
  }, [configQuery.data]);

  const saveMutation = useMutation({
    mutationFn: systemConfigService.updateConfig,
    onSuccess: async () => {
      setApiError(null);
      setFieldErrors({});
      await queryClient.invalidateQueries({ queryKey: systemConfigQueryKey });
      setSavedNotice(true);
      notify({
        type: 'success',
        title: 'Đã lưu tham số hệ thống',
        message: 'Cập nhật tỷ lệ cọc, phí dịch vụ và VAT thành công.',
      });
    },
    onError: (err: Error) => {
      setSavedNotice(false);
      setApiError(err.message || 'Không thể lưu tham số hệ thống.');
    },
  });

  const queryState = renderQueryState(configQuery);
  if (queryState) return <div style={{ padding: '28px 32px' }}>{queryState}</div>;

  const currentInput = {
    depositRatePercent: depositRate,
    serviceFeeRatePercent: serviceFeeRate,
    vatRatePercent: vatRate,
  };

  const handleFieldBlur = (field: ConfigField) => {
    if (!canEdit) return;
    const { fieldErrors: nextErrors } = validateConfigForm(currentInput);
    setFieldErrors((prev) => ({ ...prev, [field]: nextErrors[field] }));
  };

  const handleSubmit = (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (!canEdit || saveMutation.isPending) return;
    setSavedNotice(false);
    setApiError(null);

    const result = validateConfigForm(currentInput);
    setFieldErrors(result.fieldErrors);
    if (!result.body) return;

    saveMutation.mutate(result.body);
  };

  return (
    <div className="hms-fade-in" style={{ padding: '28px 32px' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', flexWrap: 'wrap', gap: '12px', marginBottom: '20px' }}>
        <div>
          <h3 style={{ fontSize: '16px', fontWeight: 700, color: '#362118', margin: '0 0 4px' }}>
            Tham số Cọc / Phí dịch vụ / Thuế VAT
          </h3>
          <p style={{ fontSize: '13px', color: '#73675e', margin: 0 }}>
            Thay đổi chỉ áp dụng cho đơn tạo sau (BR-55).
          </p>
        </div>
        {configQuery.data?.updatedAt && (
          <div style={{ fontSize: '12.5px', color: '#786c65', backgroundColor: '#faf7f2', padding: '6px 12px', borderRadius: '8px', border: '1px solid #ede4d5' }}>
            Cập nhật lần cuối (UTC+7): <strong>{formatUpdatedAtVN(configQuery.data.updatedAt)}</strong>
          </div>
        )}
      </div>

      {!canEdit && (
        <p role="status" style={{ margin: '0 0 18px', fontSize: '13px', color: '#73675e', padding: '10px 14px', backgroundColor: '#faf7f2', borderRadius: '8px', border: '1px solid #ede4d5' }}>
          Chế độ chỉ xem. Chỉ Quản trị viên (ADMIN) mới được phép thay đổi tham số hệ thống.
        </p>
      )}

      {savedNotice && (
        <div
          role="status"
          style={{
            padding: '12px 16px',
            backgroundColor: '#f0fdf4',
            color: '#15803d',
            borderRadius: '8px',
            border: '1px solid #bbf7d0',
            fontSize: '13px',
            fontWeight: 600,
            marginBottom: '18px',
          }}
        >
          Đã cập nhật tham số hệ thống thành công.
        </div>
      )}

      {apiError && (
        <div
          role="alert"
          style={{
            padding: '12px 16px',
            backgroundColor: '#fef2f2',
            color: '#ba1a1a',
            borderRadius: '8px',
            border: '1px solid #fecaca',
            fontSize: '13px',
            fontWeight: 500,
            marginBottom: '18px',
          }}
        >
          {apiError}
        </div>
      )}

      <form onSubmit={handleSubmit} noValidate>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(240px, 1fr))', gap: '20px' }}>
          <div>
            <LuxuryInput
              id={`${formId}-deposit`}
              label="Tỷ lệ cọc (%)"
              requiredMark={canEdit}
              type="text"
              inputMode="decimal"
              value={depositRate}
              disabled={!canEdit}
              aria-invalid={fieldErrors.depositRatePercent ? 'true' : undefined}
              aria-describedby={fieldErrors.depositRatePercent ? `${formId}-deposit-err` : undefined}
              onChange={(e) => {
                setDepositRate(e.target.value);
                setSavedNotice(false);
                if (fieldErrors.depositRatePercent) {
                  setFieldErrors((prev) => ({ ...prev, depositRatePercent: undefined }));
                }
              }}
              onBlur={() => handleFieldBlur('depositRatePercent')}
            />
            {fieldErrors.depositRatePercent && (
              <p id={`${formId}-deposit-err`} style={errorTextStyle}>
                {fieldErrors.depositRatePercent}
              </p>
            )}
            <p style={{ margin: '5px 0 0', fontSize: '11.5px', color: '#8c7a6b' }}>
              Miền hợp lệ: lớn hơn 0 đến 100%, tối đa 2 chữ số thập phân.
            </p>
          </div>

          <div>
            <LuxuryInput
              id={`${formId}-service-fee`}
              label="Phí dịch vụ (%)"
              requiredMark={canEdit}
              type="text"
              inputMode="decimal"
              value={serviceFeeRate}
              disabled={!canEdit}
              aria-invalid={fieldErrors.serviceFeeRatePercent ? 'true' : undefined}
              aria-describedby={fieldErrors.serviceFeeRatePercent ? `${formId}-service-fee-err` : undefined}
              onChange={(e) => {
                setServiceFeeRate(e.target.value);
                setSavedNotice(false);
                if (fieldErrors.serviceFeeRatePercent) {
                  setFieldErrors((prev) => ({ ...prev, serviceFeeRatePercent: undefined }));
                }
              }}
              onBlur={() => handleFieldBlur('serviceFeeRatePercent')}
            />
            {fieldErrors.serviceFeeRatePercent && (
              <p id={`${formId}-service-fee-err`} style={errorTextStyle}>
                {fieldErrors.serviceFeeRatePercent}
              </p>
            )}
            <p style={{ margin: '5px 0 0', fontSize: '11.5px', color: '#8c7a6b' }}>
              Miền hợp lệ: 0 đến 20%, tối đa 2 chữ số thập phân.
            </p>
          </div>

          <div>
            <LuxuryInput
              id={`${formId}-vat`}
              label="Thuế VAT (%)"
              requiredMark={canEdit}
              type="text"
              inputMode="decimal"
              value={vatRate}
              disabled={!canEdit}
              aria-invalid={fieldErrors.vatRatePercent ? 'true' : undefined}
              aria-describedby={fieldErrors.vatRatePercent ? `${formId}-vat-err` : undefined}
              onChange={(e) => {
                setVatRate(e.target.value);
                setSavedNotice(false);
                if (fieldErrors.vatRatePercent) {
                  setFieldErrors((prev) => ({ ...prev, vatRatePercent: undefined }));
                }
              }}
              onBlur={() => handleFieldBlur('vatRatePercent')}
            />
            {fieldErrors.vatRatePercent && (
              <p id={`${formId}-vat-err`} style={errorTextStyle}>
                {fieldErrors.vatRatePercent}
              </p>
            )}
            <p style={{ margin: '5px 0 0', fontSize: '11.5px', color: '#8c7a6b' }}>
              Miền hợp lệ: 0 đến 20%, tối đa 2 chữ số thập phân.
            </p>
          </div>
        </div>

        {canEdit && (
          <div style={{ display: 'flex', justifyContent: 'flex-end', marginTop: '24px' }}>
            <Button
              type="submit"
              variant="primary"
              icon={<Save size={15} aria-hidden="true" />}
              isLoading={saveMutation.isPending}
              disabled={saveMutation.isPending}
            >
              Lưu tham số
            </Button>
          </div>
        )}
      </form>
    </div>
  );
};
