import React, { useState } from 'react';
import { useLocation, useParams, useNavigate, useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, Printer } from 'lucide-react';
import { billingService } from '../../../api/services/billing.service';
import { StatusBadge } from '../../../components/common/StatusBadge';
import { Button } from '../../../components/common/Button';
import { InvoicePrintView } from '../components/InvoicePrintView';
import {
  InvoiceBreakdownTable,
  formatDateTimeVNUtc7,
} from '../components/InvoiceBreakdownTable';

export const InvoiceDetailPage: React.FC = () => {
  const { invoiceId = '' } = useParams<{ invoiceId: string }>();
  const navigate = useNavigate();
  const { state } = useLocation();
  const [searchParams] = useSearchParams();
  const [isPrintView, setIsPrintView] = useState(false);

  const returnTab = searchParams.get('returnTab');
  const fromFrontDesk = returnTab === 'CHECK_IN' || returnTab === 'CHECK_OUT';
  const byReservation = fromFrontDesk && searchParams.get('lookup') === 'reservation';
  const backLabel = fromFrontDesk ? 'Quay lại Check-in & Check-out' : 'Quay lại danh sách hóa đơn';

  const goBack = () => {
    if (!fromFrontDesk) {
      navigate('/billing');
      return;
    }
    if ((state as { fromFrontDesk?: boolean } | null)?.fromFrontDesk === true) {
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
    queryFn: () =>
      byReservation
        ? billingService.getInvoiceByReservation(invoiceId)
        : billingService.getInvoiceById(invoiceId),
    enabled: Boolean(invoiceId),
    retry: false,
  });

  if (isLoading) {
    return <div style={{ padding: '32px', color: '#6d5b52' }}>Đang tải thông tin hóa đơn...</div>;
  }

  if (!invoice) {
    return (
      <div style={{ padding: '32px', textAlign: 'center' }}>
        <h2 style={{ fontFamily: '"Tinos", "Times New Roman", Georgia, serif', fontSize: '22px', color: '#362118', marginBottom: '8px' }}>
          {isError ? 'Không tải được hóa đơn' : 'Không tìm thấy hóa đơn'}
        </h2>
        <p style={{ fontSize: '13px', color: '#786c65', marginBottom: '20px' }}>
          {isError ? 'Vui lòng thử lại sau.' : 'Hóa đơn không tồn tại hoặc chưa được phát hành.'}
        </p>
        <Button variant="outline" icon={<ArrowLeft size={15} />} onClick={goBack}>
          {backLabel}
        </Button>
      </div>
    );
  }

  if (isPrintView) {
    return <InvoicePrintView invoice={invoice} onBack={() => setIsPrintView(false)} />;
  }

  const issuedAtDisplay = formatDateTimeVNUtc7(invoice.issuedAt || invoice.createdAt);

  return (
    <div style={{ maxWidth: '1040px', margin: '0 auto' }}>
      <div
        style={{
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'flex-start',
          marginBottom: '22px',
          flexWrap: 'wrap',
          gap: '16px',
        }}
      >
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
            Chi tiết Hóa đơn: {invoice.invoiceNumber}
          </h1>
          <p
            style={{
              fontFamily: '"Inter", "Nimbus Sans", -apple-system, BlinkMacSystemFont, sans-serif',
              fontSize: '13.5px',
              color: '#73675e',
              margin: 0,
            }}
          >
            Mã đơn: <b>{invoice.reservationCode || invoice.reservationId}</b> &bull; Phòng <b>{invoice.roomNumber}</b> &bull; Khách hàng: <b>{invoice.guestName}</b>
          </p>
        </div>

        <div style={{ display: 'flex', gap: '10px', flexWrap: 'wrap' }}>
          <Button variant="outline" icon={<ArrowLeft size={15} />} onClick={goBack}>
            {backLabel}
          </Button>
          <Button variant="primary" icon={<Printer size={15} />} onClick={() => setIsPrintView(true)}>
            In hóa đơn
          </Button>
        </div>
      </div>

      <div
        className="hms-fade-up"
        style={{
          backgroundColor: '#fdfbf7',
          borderRadius: '14px',
          padding: '24px',
          border: '1px solid #ebd9c8',
          boxShadow: '0 4px 16px rgba(72, 46, 36, 0.04)',
          display: 'flex',
          flexDirection: 'column',
          gap: '18px',
        }}
      >
        <div
          style={{
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
            flexWrap: 'wrap',
            gap: '12px',
            paddingBottom: '14px',
            borderBottom: '1px solid #eadfd0',
          }}
        >
          <div style={{ display: 'flex', flexDirection: 'column', gap: '4px', fontSize: '13px', color: '#5c4638' }}>
            <span>Ngày phát hành (UTC+7): <b>{issuedAtDisplay}</b></span>
            <span style={{ fontSize: '12px', color: '#8c7a6b' }}>
              Hóa đơn đã phát hành là chứng từ chỉ đọc, không thể chỉnh sửa hoặc thanh toán bổ sung.
            </span>
          </div>
          <StatusBadge status={invoice.status} />
        </div>

        <InvoiceBreakdownTable breakdown={invoice} showBranchBanner />
      </div>
    </div>
  );
};
