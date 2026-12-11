import React, { useState } from 'react';
import { useLocation, useParams, useNavigate, useSearchParams } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { ArrowLeft, Printer, CreditCard } from 'lucide-react';
import { billingService } from '../../../api/services/billing.service';
import { StatusBadge } from '../../../components/common/StatusBadge';
import { CurrencyDisplay } from '../../../components/common/CurrencyDisplay';
import { Button } from '../../../components/common/Button';
import { InvoicePrintView } from '../components/InvoicePrintView';
import { PaymentModal } from '../components/PaymentModal';
import { useNotification } from '../../../app/providers/NotificationProvider';

export const InvoiceDetailPage: React.FC = () => {
  const { invoiceId = 'inv-103' } = useParams<{ invoiceId: string }>();
  const navigate = useNavigate();
  const { state } = useLocation();
  const [searchParams] = useSearchParams();
  const queryClient = useQueryClient();
  const { notify } = useNotification();
  const [isPrintView, setIsPrintView] = useState(false);
  const [discountPercent, setDiscountPercent] = useState<number>(10);
  const [isPayModalOpen, setIsPayModalOpen] = useState(false);

  const returnTab = searchParams.get('returnTab');
  const fromFrontDesk = returnTab === 'CHECK_IN' || returnTab === 'CHECK_OUT';
  const byReservation = fromFrontDesk && searchParams.get('lookup') === 'reservation';
  const backLabel = fromFrontDesk ? 'Quay lại Check-in & Check-out' : 'Quay lại';
  const goBack = () => {
    if (!fromFrontDesk) {
      navigate('/billing');
      return;
    }
    if (state?.fromFrontDesk === true) {
      navigate(-1);
      return;
    }
    const params = new URLSearchParams({ tab: returnTab });
    const returnDate = searchParams.get('returnDate');
    const returnSearch = searchParams.get('returnSearch');
    if (returnDate !== null) params.set('date', returnDate);
    if (returnSearch) params.set('q', returnSearch);
    navigate(`/front-desk?${params}`, { replace: true });
  };

  const { data: invoice, isLoading, isError } = useQuery({
    queryKey: [byReservation ? 'invoice-by-reservation' : 'invoice', invoiceId],
    queryFn: () => byReservation
      ? billingService.getInvoiceByReservation(invoiceId)
      : billingService.getInvoiceById(invoiceId),
  });

  const refreshInvoice = () => {
    if (!invoice) return;
    queryClient.invalidateQueries({ queryKey: ['invoice', invoice.id] });
    queryClient.invalidateQueries({ queryKey: ['invoice-by-reservation', invoice.reservationId] });
    queryClient.invalidateQueries({ queryKey: ['invoices'] });
  };

  const handleApplyDiscount = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!invoice) return;
    try {
      await billingService.applyDiscount(invoice.id, discountPercent);
      refreshInvoice();
      notify({
        title: 'Đã áp dụng chiết khấu',
        message: `Đã áp dụng chiết khấu ${discountPercent}% thành công!`,
        type: 'success',
      });
    } catch (err: any) {
      notify({ title: 'Lỗi khi áp dụng chiết khấu', message: err.message || 'Vui lòng kiểm tra tỷ lệ giảm giá.', type: 'error' });
    }
  };

  if (isLoading) return <div style={{ padding: '32px', color: '#6d5b52' }}>Đang tải thông tin hóa đơn...</div>;
  if (!invoice) {
    return (
      <div style={{ padding: '32px', textAlign: 'center' }}>
        <h2 style={{ fontFamily: '"Tinos", "Times New Roman", Georgia, serif', fontSize: '22px', color: '#362118', marginBottom: '8px' }}>
          {isError ? 'Không tải được hóa đơn' : 'Không tìm thấy hóa đơn'}
        </h2>
        <p style={{ fontSize: '13px', color: '#786c65', marginBottom: '20px' }}>
          {isError ? 'Vui lòng thử lại sau.' : 'Hóa đơn có thể chưa được lập.'}
        </p>
        <Button variant="outline" icon={<ArrowLeft size={15} />} onClick={goBack}>
          {fromFrontDesk ? backLabel : 'Quay lại Sổ cái Hóa đơn'}
        </Button>
      </div>
    );
  }

  if (isPrintView) {
    return <InvoicePrintView invoice={invoice} onBack={() => setIsPrintView(false)} />;
  }

  return (
    <div style={{ maxWidth: '1400px', margin: '0 auto' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: '22px', flexWrap: 'wrap', gap: '16px' }}>
        <div>
          <h1
            style={{
              fontFamily: '"Tinos", "Times New Roman", Georgia, serif',
              fontSize: '32px',
              fontWeight: 700,
              color: '#482e24',
              lineHeight: 1.15,
              margin: '0 0 6px 0',
              letterSpacing: '-0.3px',
            }}
          >
            Bảng Kê Chi Tiết Hóa Đơn: {invoice.invoiceNumber}
          </h1>
          <p
            style={{
              fontFamily: '"Inter", "Nimbus Sans", -apple-system, BlinkMacSystemFont, sans-serif',
              fontSize: '13.5px',
              color: '#73675e',
              margin: 0,
            }}
          >
            Phòng {invoice.roomNumber} - Khách hàng: <b>{invoice.guestName}</b> [{invoice.bookingType}]
          </p>
        </div>
        <div style={{ display: 'flex', gap: '10px', flexWrap: 'wrap' }}>
          <Button variant="outline" icon={<ArrowLeft size={15} />} onClick={goBack}>
            {backLabel}
          </Button>
          <Button variant="primary" icon={<CreditCard size={15} />} onClick={() => setIsPayModalOpen(true)}>
            Thu tiền / Thanh toán
          </Button>
          <Button variant="secondary" icon={<Printer size={15} />} onClick={() => setIsPrintView(true)}>
            In Hóa đơn
          </Button>
        </div>
      </div>

      <div className="hms-fade-up" style={{ display: 'grid', gridTemplateColumns: '2fr 1fr', gap: '20px' }}>
        {/* Bảng kê chi tiết các khoản (BR-50) */}
        <div style={{ backgroundColor: '#ffffff', borderRadius: '14px', padding: '22px', border: '1px solid #ebd9c8', boxShadow: '0 4px 16px rgba(72, 46, 36, 0.04)' }}>
          <h3 style={{ fontFamily: '"Tinos", "Times New Roman", Georgia, serif', fontSize: '18px', fontWeight: 700, color: '#482e24', margin: '0 0 14px', borderBottom: '1px solid #f1ebe1', paddingBottom: '10px' }}>
            Bảng kê chi tiết các khoản phí
          </h3>

          {/* Form nhập chiết khấu */}
          <form
            onSubmit={handleApplyDiscount}
            style={{
              display: 'flex',
              gap: '10px',
              alignItems: 'center',
              padding: '12px 16px',
              backgroundColor: '#faf7f2',
              borderRadius: '10px',
              border: '1px solid #eadfd0',
              marginBottom: '16px',
              flexWrap: 'wrap',
            }}
          >
            <label style={{ fontSize: '13px', fontWeight: 600, color: '#482e24' }}>
              Chiết khấu voucher / giảm giá %:
            </label>
            <input
              type="number"
              min="0"
              max="100"
              value={discountPercent}
              onChange={(e) => setDiscountPercent(Number(e.target.value))}
              style={{ width: '84px', padding: '7px 10px', borderRadius: '8px', border: '1px solid #dfd5c5', backgroundColor: '#ffffff', fontSize: '13px', color: '#362118' }}
            />
            <Button type="submit" size="sm" variant="primary">
              Áp dụng
            </Button>
          </form>

          <table style={{ width: '100%', borderCollapse: 'collapse', fontSize: '13px' }}>
            <thead>
              <tr style={{ backgroundColor: '#ede6da', borderBottom: '1px solid #ebd9c8', textAlign: 'left', color: '#5c4638' }}>
                <th style={{ padding: '10px 12px' }}>Mô tả</th>
                <th style={{ padding: '10px 12px', width: '12%' }}>Số lượng</th>
                <th style={{ padding: '10px 12px', width: '25%' }}>Đơn giá</th>
                <th style={{ padding: '10px 12px', width: '25%', textAlign: 'right' }}>Thành tiền</th>
              </tr>
            </thead>
            <tbody>
              {invoice.items.map((it) => (
                <tr key={it.id} style={{ borderBottom: '1px solid #f2ece3' }}>
                  <td style={{ padding: '11px 12px', color: '#362118', fontWeight: 500 }}>
                    {it.description}
                    {it.damageNote && <div style={{ fontSize: '11px', color: '#ba1a1a' }}>Ghi chú: {it.damageNote}</div>}
                  </td>
                  <td style={{ padding: '11px 12px' }}>{it.quantity}</td>
                  <td style={{ padding: '11px 12px' }}><CurrencyDisplay amount={it.unitPrice} fontSize="13px" isBold={false} /></td>
                  <td style={{ padding: '11px 12px', textAlign: 'right' }}><CurrencyDisplay amount={it.total} fontSize="13px" /></td>
                </tr>
              ))}
            </tbody>
          </table>

          {/* Lịch sử giao dịch */}
          <h4 style={{ fontSize: '14px', fontWeight: 700, color: '#482e24', marginTop: '24px', marginBottom: '10px' }}>
            Lịch sử giao dịch thanh toán / hoàn tiền qua Gateway:
          </h4>
          {invoice.payments.length === 0 ? (
            <p style={{ fontSize: '13px', color: '#8c7a6b' }}>Chưa có giao dịch thanh toán.</p>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
              {invoice.payments.map((p) => (
                <div key={p.id} style={{ padding: '10px 14px', backgroundColor: '#faf7f2', border: '1px solid #ede5d8', borderRadius: '8px', fontSize: '12px', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <div>
                    <b style={{ color: '#482e24' }}>{p.type}</b> &bull; {p.method} - {new Date(p.transactionDate).toLocaleString('vi-VN')}
                    <div style={{ color: '#786c65' }}>Key: {p.idempotencyKey} | Ghi chú: {p.note}</div>
                  </div>
                  <CurrencyDisplay amount={p.amount} color={p.type.includes('REFUND') ? '#0284c7' : '#15803d'} />
                </div>
              ))}
            </div>
          )}
        </div>

        {/* Cột tổng hợp 11 bước (BR-50) */}
        <div style={{ backgroundColor: '#fdfbf7', borderRadius: '14px', padding: '22px', border: '1px solid #ebd9c8', boxShadow: '0 4px 16px rgba(72, 46, 36, 0.04)', display: 'flex', flexDirection: 'column', gap: '12px', alignSelf: 'start' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <span style={{ fontSize: '14px', fontWeight: 700, color: '#482e24' }}>Trạng thái:</span>
            <StatusBadge status={invoice.status} />
          </div>

          <div style={{ borderTop: '1px solid #eadfd0', paddingTop: '12px', display: 'flex', flexDirection: 'column', gap: '7px', fontSize: '12.5px', color: '#482e24' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span>1. Tiền phòng:</span>
              <CurrencyDisplay amount={invoice.roomCharge} isBold={false} fontSize="12.5px" />
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span>2. Phụ thu ngày lễ +20%:</span>
              <CurrencyDisplay amount={invoice.holidaySurcharge} isBold={false} fontSize="12.5px" />
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span>3. Phụ thu nhận sớm:</span>
              <CurrencyDisplay amount={invoice.earlyCheckInSurcharge} isBold={false} fontSize="12.5px" />
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span>3. Phụ thu trả muộn:</span>
              <CurrencyDisplay amount={invoice.lateCheckOutSurcharge} isBold={false} fontSize="12.5px" />
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between', color: '#15803d' }}>
              <span>4. Giảm giá chiết khấu:</span>
              <span>- <CurrencyDisplay amount={invoice.discount} color="#15803d" fontSize="12.5px" /></span>
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between', fontWeight: 600, borderTop: '1px dashed #dfd5c5', paddingTop: '6px' }}>
              <span>5. Base tính phí dịch vụ:</span>
              <CurrencyDisplay amount={invoice.serviceFeeBase} fontSize="12.5px" />
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span>6. Phí dịch vụ 5%:</span>
              <CurrencyDisplay amount={invoice.serviceFee} isBold={false} fontSize="12.5px" />
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span>7. Dịch vụ phát sinh:</span>
              <CurrencyDisplay amount={invoice.extraServicesTotal} isBold={false} fontSize="12.5px" />
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between', fontWeight: 600, borderTop: '1px dashed #dfd5c5', paddingTop: '6px' }}>
              <span>8. Thuế suất cơ sở:</span>
              <CurrencyDisplay amount={invoice.taxableAmount} fontSize="12.5px" />
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span>9. Thuế VAT 10%:</span>
              <CurrencyDisplay amount={invoice.vatAmount} isBold={false} fontSize="12.5px" />
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '15px', fontWeight: 800, borderTop: '2px solid #482e24', paddingTop: '10px', marginTop: '4px' }}>
              <span>10. TỔNG CỘNG:</span>
              <CurrencyDisplay amount={invoice.totalAmount} fontSize="16px" color="#482e24" />
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between', color: '#15803d', fontSize: '13px' }}>
              <span>Cọc đã thu:</span>
              <CurrencyDisplay amount={invoice.depositPaid} color="#15803d" />
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '14px', fontWeight: 800, borderTop: '1px solid #dfd5c5', paddingTop: '8px' }}>
              <span>11. SỐ DƯ TẤT TOÁN:</span>
              <CurrencyDisplay amount={invoice.amountDue} color={invoice.amountDue > 0 ? '#ba1a1a' : invoice.amountDue < 0 ? '#0284c7' : '#15803d'} fontSize="15px" />
            </div>
          </div>
        </div>
      </div>

      {isPayModalOpen && (
        <PaymentModal
          isOpen={isPayModalOpen}
          invoice={invoice}
          onClose={() => setIsPayModalOpen(false)}
          onSuccess={() => {
            setIsPayModalOpen(false);
            refreshInvoice();
          }}
        />
      )}
    </div>
  );
};
