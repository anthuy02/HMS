import React from 'react';
import { ArrowLeft, Printer } from 'lucide-react';
import { Invoice } from '../../../types/billing.types';
import { CurrencyDisplay } from '../../../components/common/CurrencyDisplay';
import { Button } from '../../../components/common/Button';
import { formatDateVN } from '../../../utils/formatters';

interface InvoicePrintViewProps {
  invoice: Invoice;
  onBack: () => void;
}

export const InvoicePrintView: React.FC<InvoicePrintViewProps> = ({ invoice, onBack }) => {
  return (
    <div style={{ maxWidth: '720px', margin: '0 auto' }}>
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

      <div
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

      <div style={{ textAlign: 'center', marginBottom: '24px' }}>
        <h2 style={{ fontFamily: '"Tinos", "Times New Roman", Georgia, serif', fontSize: '22px', fontWeight: 700, color: '#482e24', margin: 0 }}>
          KHÁCH SẠN ROYAL LUXURY HMS
        </h2>
        <p style={{ fontSize: '12px', color: '#786c65', margin: '4px 0 0' }}>
          Địa chỉ: 123 Đường Biển, Quận 1, TP. Đà Nẵng | Hotline: 1900 6868
        </p>
        <h3 style={{ fontFamily: '"Tinos", "Times New Roman", Georgia, serif', fontSize: '18px', fontWeight: 700, color: '#362118', marginTop: '18px', marginBottom: '4px' }}>
          HÓA ĐƠN THANH TOÁN DỊCH VỤ
        </h3>
        <p style={{ fontSize: '13px', color: '#95785c', fontWeight: 700, margin: 0 }}>Số: {invoice.invoiceNumber}</p>
      </div>

      <div
        style={{
          display: 'flex',
          justifyContent: 'space-between',
          fontSize: '13px',
          marginBottom: '18px',
          padding: '12px 16px',
          backgroundColor: '#ffffff',
          borderRadius: '10px',
          border: '1px solid #eadfd0',
        }}
      >
        <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
          <div>Khách hàng: <b>{invoice.guestName}</b></div>
          <div>Phòng lưu trú: <b>Phòng {invoice.roomNumber}</b></div>
        </div>
        <div style={{ textAlign: 'right', display: 'flex', flexDirection: 'column', gap: '4px' }}>
          <div>Ngày đến: <b>{formatDateVN(invoice.checkInDate)}</b></div>
          <div>Ngày đi: <b>{formatDateVN(invoice.checkOutDate)}</b></div>
        </div>
      </div>

      <table style={{ width: '100%', borderCollapse: 'collapse', fontSize: '13px', marginBottom: '20px', backgroundColor: '#ffffff', borderRadius: '8px', overflow: 'hidden' }}>
        <thead>
          <tr style={{ backgroundColor: '#482e24', color: '#f8f5ec', textAlign: 'left' }}>
            <th style={{ padding: '10px 12px' }}>Khoản mục</th>
            <th style={{ padding: '10px 12px', width: '15%', textAlign: 'center' }}>SL</th>
            <th style={{ padding: '10px 12px', width: '25%', textAlign: 'right' }}>Thành tiền</th>
          </tr>
        </thead>
        <tbody>
          {invoice.items.map((it) => (
            <tr key={it.id} style={{ borderBottom: '1px solid #f1ebe1' }}>
              <td style={{ padding: '10px 12px', fontWeight: 500 }}>{it.description}</td>
              <td style={{ padding: '10px 12px', textAlign: 'center' }}>{it.quantity}</td>
              <td style={{ padding: '10px 12px', textAlign: 'right' }}><CurrencyDisplay amount={it.total} fontSize="13px" /></td>
            </tr>
          ))}
        </tbody>
      </table>

      <div
        style={{
          display: 'flex',
          flexDirection: 'column',
          alignItems: 'flex-end',
          gap: '7px',
          fontSize: '13px',
          borderTop: '1px solid #dfd5c5',
          paddingTop: '14px',
        }}
      >
        <div>Tiền phòng: <CurrencyDisplay amount={invoice.roomCharge} /></div>
        {invoice.discount > 0 && (
          <div>Chiết khấu: - <CurrencyDisplay amount={invoice.discount} color="#15803d" /></div>
        )}
        {invoice.serviceFee > 0 && (
          <div>Phí phục vụ 5%: <CurrencyDisplay amount={invoice.serviceFee} /></div>
        )}
        <div>Thuế GTGT 10%: <CurrencyDisplay amount={invoice.vatAmount} /></div>
        <div style={{ fontSize: '16px', fontWeight: 800, color: '#482e24', marginTop: '4px' }}>
          TỔNG THANH TOÁN: <CurrencyDisplay amount={invoice.totalAmount} fontSize="17px" />
        </div>
        <div>Tiền cọc đã trả: <CurrencyDisplay amount={invoice.depositPaid} color="#15803d" /></div>
        <div style={{ fontSize: '15px', fontWeight: 700, color: invoice.amountDue > 0 ? '#ba1a1a' : '#15803d' }}>
          {invoice.amountDue > 0 ? 'Cần thanh toán thêm: ' : invoice.amountDue < 0 ? 'Hoàn lại khách: ' : 'Đã tất toán '}
          <CurrencyDisplay amount={Math.abs(invoice.amountDue)} />
        </div>
      </div>

      <div style={{ marginTop: '36px', display: 'flex', justifyContent: 'space-between', textAlign: 'center', fontSize: '13px', paddingTop: '18px', borderTop: '1px dashed #dfd5c5' }}>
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
      </div>
    </div>
  );
};
