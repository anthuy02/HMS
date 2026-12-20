import React from 'react';
import { ArrowLeft, Printer } from 'lucide-react';
import { Invoice } from '../../../types/billing.types';
import { Button } from '../../../components/common/Button';
import {
  InvoiceBreakdownTable,
  formatDateTimeVNUtc7,
} from './InvoiceBreakdownTable';
import './InvoicePrintView.css';

interface InvoicePrintViewProps {
  invoice: Invoice;
  onBack: () => void;
}

export const InvoicePrintView: React.FC<InvoicePrintViewProps> = ({ invoice, onBack }) => {
  const issuedAtDisplay = formatDateTimeVNUtc7(invoice.issuedAt || invoice.createdAt);

  return (
    <div style={{ maxWidth: '760px', margin: '0 auto' }}>
      <div
        className="no-print"
        style={{
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center',
          marginBottom: '16px',
        }}
      >
        <Button variant="outline" size="sm" icon={<ArrowLeft size={14} />} onClick={onBack}>
          Quay lại
        </Button>
        <Button variant="primary" size="sm" icon={<Printer size={14} />} onClick={() => window.print()}>
          In hóa đơn
        </Button>
      </div>

      <article
        aria-label={`Bản in hóa đơn ${invoice.invoiceNumber}`}
        className="printable-invoice hms-fade-up"
        style={{
          backgroundColor: '#fdfbf7',
          padding: '32px',
          borderRadius: '14px',
          border: '1px solid #e6dfd3',
          color: '#362118',
          boxShadow: '0 6px 24px rgba(72, 46, 36, 0.06)',
        }}
      >
        <div style={{ textAlign: 'center', marginBottom: '22px' }}>
          <h2 style={{ fontFamily: '"Tinos", "Times New Roman", Georgia, serif', fontSize: '22px', fontWeight: 700, color: '#482e24', margin: 0 }}>
            KHÁCH SẠN ROYAL LUXURY HMS
          </h2>
          <p style={{ fontSize: '12px', color: '#786c65', margin: '4px 0 0' }}>
            Địa chỉ: 123 Đường Biển, Quận 1, TP. Đà Nẵng | Hotline: 1900 6868
          </p>
          <h3 style={{ fontFamily: '"Tinos", "Times New Roman", Georgia, serif', fontSize: '18px', fontWeight: 700, color: '#362118', marginTop: '18px', marginBottom: '4px' }}>
            HÓA ĐƠN THANH TOÁN DỊCH VỤ
          </h3>
          <p style={{ fontSize: '13.5px', color: '#95785c', fontWeight: 700, margin: 0 }}>
            Số hóa đơn: {invoice.invoiceNumber}
          </p>
        </div>

        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(2, minmax(0, 1fr))',
            gap: '8px 16px',
            fontSize: '13px',
            marginBottom: '20px',
            padding: '14px 16px',
            backgroundColor: '#ffffff',
            borderRadius: '10px',
            border: '1px solid #eadfd0',
          }}
        >
          <div>Khách hàng: <b>{invoice.guestName}</b></div>
          <div style={{ textAlign: 'right' }}>Mã đơn đặt phòng: <b>{invoice.reservationCode || invoice.reservationId}</b></div>
          <div>Phòng lưu trú: <b>Phòng {invoice.roomNumber}</b></div>
          <div style={{ textAlign: 'right' }}>Ngày phát hành: <b>{issuedAtDisplay}</b></div>
        </div>

        <InvoiceBreakdownTable breakdown={invoice} showBranchBanner />

        <div
          style={{
            marginTop: '36px',
            display: 'flex',
            justifyContent: 'space-between',
            textAlign: 'center',
            fontSize: '13px',
            paddingTop: '18px',
            borderTop: '1px dashed #dfd5c5',
          }}
        >
          <div>
            <b>Khách hàng ký nhận</b>
            <br /><br /><br />
            <span>{invoice.guestName}</span>
          </div>
          <div>
            <b>Nhân viên thu ngân</b>
            <br /><br /><br />
            <span>Lễ tân ca trực</span>
          </div>
        </div>
      </article>
    </div>
  );
};
