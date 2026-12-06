import React, { useState } from 'react';
import { Invoice, PaymentMethod } from '../../../types/billing.types';
import { billingService } from '../../../api/services/billing.service';
import { generateIdempotencyKey } from '../../../api/idempotencyHelper';
import { CurrencyDisplay } from '../../../components/common/CurrencyDisplay';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { LuxuryInput, LuxurySelect } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { useNotification } from '../../../app/providers/NotificationProvider';

interface PaymentModalProps {
  isOpen: boolean;
  invoice: Invoice;
  onClose: () => void;
  onSuccess: () => void;
}

export const PaymentModal: React.FC<PaymentModalProps> = ({ isOpen, invoice, onClose, onSuccess }) => {
  const { notify } = useNotification();
  const [amount, setAmount] = useState(invoice.amountDue || 0);
  const [method, setMethod] = useState<PaymentMethod>('BANK_TRANSFER');
  const [note, setNote] = useState('');
  const [idempotencyKey] = useState(() => generateIdempotencyKey());
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  if (!isOpen) return null;

  const handlePay = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');

    if (amount <= 0) {
      setError('Số tiền thanh toán phải lớn hơn 0.');
      return;
    }
    if (amount > invoice.amountDue) {
      setError(`Quy tắc [BR06]: Chặn thanh toán thừa! Số tiền nhập vượt quá dư nợ (${invoice.amountDue.toLocaleString()} ₫).`);
      return;
    }

    setLoading(true);
    try {
      await billingService.payInvoice(invoice.id, amount, method, idempotencyKey, note);
      notify({
        title: 'Thanh toán thành công',
        message: `Đã thu ${amount.toLocaleString('vi-VN')} VNĐ cho hóa đơn ${invoice.invoiceNumber}.`,
        type: 'success',
        addToCenter: true,
      });
      onSuccess();
    } catch (err: any) {
      setError(err.message || 'Lỗi khi thanh toán');
    } finally {
      setLoading(false);
    }
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title={`Thu tiền Hóa đơn ${invoice.invoiceNumber}`}
      badge="BR-06"
      subtitle={`Khách hàng: ${invoice.guestName} • Phòng ${invoice.roomNumber}`}
      maxWidth="480px"
      footer={
        <>
          <Button type="button" variant="outline" onClick={onClose} disabled={loading}>
            Hủy
          </Button>
          <Button type="submit" form="payment-modal-form" variant="primary" isLoading={loading}>
            {loading ? 'Đang thực hiện...' : 'Xác nhận Thu tiền'}
          </Button>
        </>
      }
    >
      <div style={{ marginBottom: '12px', padding: '10px 14px', backgroundColor: '#faf7f2', borderRadius: '8px', border: '1px solid #eadfd0', display: 'flex', justifyContent: 'space-between', alignItems: 'center', fontSize: '13px' }}>
        <span style={{ color: '#6d5b52', fontWeight: 600 }}>Dư nợ còn lại:</span>
        <CurrencyDisplay amount={invoice.amountDue} color="#ba1a1a" />
      </div>

      {error && (
        <div style={{ padding: '10px 14px', backgroundColor: '#fee2e2', color: '#dc2626', borderRadius: '8px', fontSize: '13px', marginBottom: '14px' }}>
          {error}
        </div>
      )}

      <form id="payment-modal-form" onSubmit={handlePay} style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
        <ModalSection title="Chi tiết thu tiền">
          <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
            <LuxuryInput
              label="Số tiền thanh toán"
              requiredMark
              type="number"
              required
              max={invoice.amountDue}
              value={amount}
              onChange={(e) => setAmount(Number(e.target.value))}
            />

            <LuxurySelect
              label="Hình thức thanh toán"
              value={method}
              onChange={(e) => setMethod(e.target.value as PaymentMethod)}
              options={[
                { value: 'BANK_TRANSFER', label: 'Chuyển khoản Ngân hàng' },
                { value: 'CASH', label: 'Tiền mặt' },
                { value: 'CREDIT_CARD', label: 'Thẻ Tín dụng / POS' },
              ]}
            />

            <LuxuryInput
              label="Ghi chú thu tiền"
              value={note}
              onChange={(e) => setNote(e.target.value)}
              placeholder="Ví dụ: Đã nhận tiền qua Vietcombank..."
            />
          </div>
        </ModalSection>

        <div style={{ padding: '10px 12px', backgroundColor: '#f7f2e9', border: '1px solid #dfd5c5', borderRadius: '8px', fontSize: '11.5px', color: '#5c4638' }}>
          <b>Idempotency-Key:</b> {idempotencyKey}
        </div>
      </form>
    </Modal>
  );
};
