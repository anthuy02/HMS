import React, { useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { Eye, Printer } from 'lucide-react';
import { renderQueryState } from '../../../components/common/queryState';
import { billingService } from '../../../api/services/billing.service';
import { Invoice } from '../../../types/billing.types';
import { InvoicePrintView } from '../components/InvoicePrintView';
import {
  formatDateTimeVNUtc7,
  formatVnd,
  getSettlementBranch,
} from '../components/InvoiceBreakdownTable';
import { SearchInput, LuxurySelect } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { DataTable } from '../../../components/common/DataTable';
import type { Column } from '../../../components/common/DataTable';
import { PageHeader } from '../../../components/common/PageHeader';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { exportToExcel } from '../../../utils/exportExcel';

export const BillingLedgerPage: React.FC = () => {
  const navigate = useNavigate();
  const { notify } = useNotification();

  const [searchTerm, setSearchTerm] = useState('');
  const [selectedBranch, setSelectedBranch] = useState<'ALL' | 'COLLECT' | 'EVEN' | 'REFUND'>('ALL');
  const [currentPage, setCurrentPage] = useState(1);
  const [printingInvoice, setPrintingInvoice] = useState<Invoice | null>(null);

  const invoicesQuery = useQuery({
    queryKey: ['invoices'],
    queryFn: billingService.getInvoices,
  });
  const { data: invoices = [] } = invoicesQuery;

  const filteredInvoices = useMemo(() => {
    const q = searchTerm.toLowerCase().trim();
    return invoices.filter((inv) => {
      const matchSearch =
        !q ||
        inv.invoiceNumber.toLowerCase().includes(q) ||
        (inv.reservationCode || '').toLowerCase().includes(q) ||
        inv.guestName.toLowerCase().includes(q) ||
        inv.roomNumber.toLowerCase().includes(q);

      const branch = getSettlementBranch(inv.amountDue);
      const matchBranch = selectedBranch === 'ALL' || branch.kind === selectedBranch;

      return matchSearch && matchBranch;
    });
  }, [invoices, searchTerm, selectedBranch]);

  const handleExportReport = () => {
    exportToExcel(
      'so-cai-hoa-don-hms',
      'Sổ cái Hóa đơn & Quyết toán',
      [
        { header: 'Số hóa đơn', accessor: (inv) => inv.invoiceNumber },
        { header: 'Mã đơn', accessor: (inv) => inv.reservationCode || inv.reservationId },
        { header: 'Phòng', accessor: (inv) => `P.${inv.roomNumber}` },
        { header: 'Khách', accessor: (inv) => inv.guestName },
        { header: 'Tổng (VNĐ)', accessor: (inv) => inv.totalAmount, isNumeric: true },
        { header: 'Cọc (VNĐ)', accessor: (inv) => inv.depositPaid, isNumeric: true },
        { header: 'Số dư sau cọc (VNĐ)', accessor: (inv) => inv.amountDue, isNumeric: true },
        { header: 'Quyết toán', accessor: (inv) => getSettlementBranch(inv.amountDue).ledgerTag },
        { header: 'Ngày phát hành', accessor: (inv) => formatDateTimeVNUtc7(inv.issuedAt || inv.createdAt) },
      ],
      filteredInvoices
    );
    notify({
      title: 'Xuất Excel thành công',
      message: `Đã xuất ${filteredInvoices.length} hóa đơn sang tệp bảng tính (.xls).`,
      type: 'success',
    });
  };

  const columns: Column<Invoice>[] = [
    {
      key: 'invoiceNumber',
      header: 'Số hóa đơn',
      render: (inv) => (
        <button
          type="button"
          onClick={() => navigate(`/billing/${encodeURIComponent(inv.id)}`)}
          style={{
            background: 'none',
            border: 'none',
            padding: 0,
            color: '#362118',
            fontWeight: 700,
            fontSize: '14px',
            cursor: 'pointer',
            textDecoration: 'underline',
            textUnderlineOffset: '3px',
          }}
        >
          {inv.invoiceNumber}
        </button>
      ),
    },
    {
      key: 'reservationCode',
      header: 'Mã đơn',
      render: (inv) => <span style={{ fontWeight: 600, color: '#5c4638' }}>{inv.reservationCode || inv.reservationId}</span>,
    },
    {
      key: 'roomNumber',
      header: 'Phòng',
      render: (inv) => <span>P.{inv.roomNumber}</span>,
    },
    {
      key: 'guestName',
      header: 'Khách',
      render: (inv) => <strong style={{ fontSize: '14px', color: '#362118' }}>{inv.guestName}</strong>,
    },
    {
      key: 'totalAmount',
      header: 'Tổng',
      align: 'right',
      render: (inv) => (
        <strong style={{ fontSize: '14px', color: '#362118', fontVariantNumeric: 'tabular-nums' }}>
          {formatVnd(inv.totalAmount)}
        </strong>
      ),
    },
    {
      key: 'depositPaid',
      header: 'Cọc',
      align: 'right',
      render: (inv) => (
        <span style={{ fontSize: '13.5px', color: '#15803d', fontVariantNumeric: 'tabular-nums' }}>
          {formatVnd(inv.depositPaid)}
        </span>
      ),
    },
    {
      key: 'amountDue',
      header: 'Số dư sau cọc',
      align: 'right',
      render: (inv) => {
        const branch = getSettlementBranch(inv.amountDue);
        return (
          <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'flex-end', gap: '3px' }}>
            <strong style={{ fontSize: '13.5px', color: branch.color, fontVariantNumeric: 'tabular-nums' }}>
              {formatVnd(Math.abs(inv.amountDue))}
            </strong>
            <span
              style={{
                display: 'inline-flex',
                alignItems: 'center',
                padding: '2px 8px',
                borderRadius: '6px',
                fontSize: '11.5px',
                fontWeight: 600,
                backgroundColor: branch.bgColor,
                color: branch.color,
                border: `1px solid ${branch.borderColor}`,
              }}
            >
              {branch.ledgerTag}
            </span>
          </div>
        );
      },
    },
    {
      key: 'issuedAt',
      header: 'Ngày phát hành',
      render: (inv) => (
        <span style={{ fontSize: '13px', color: '#5c4638', whiteSpace: 'nowrap' }}>
          {formatDateTimeVNUtc7(inv.issuedAt || inv.createdAt)}
        </span>
      ),
    },
    {
      key: 'actions',
      header: 'Thao tác',
      align: 'right',
      render: (inv) => (
        <div style={{ display: 'inline-flex', alignItems: 'center', gap: '6px' }}>
          <Button
            type="button"
            variant="ghost"
            size="icon"
            title="Xem chi tiết hóa đơn"
            aria-label={`Xem chi tiết ${inv.invoiceNumber}`}
            onClick={() => navigate(`/billing/${encodeURIComponent(inv.id)}`)}
          >
            <Eye size={16} />
          </Button>
          <Button
            type="button"
            variant="ghost"
            size="icon"
            title="In hóa đơn"
            aria-label={`In hóa đơn ${inv.invoiceNumber}`}
            onClick={() => setPrintingInvoice(inv)}
          >
            <Printer size={16} />
          </Button>
        </div>
      ),
    },
  ];

  const queryState = renderQueryState(invoicesQuery);
  if (queryState) return queryState;

  if (printingInvoice) {
    return (
      <div style={{ maxWidth: '1400px', margin: '0 auto' }}>
        <InvoicePrintView invoice={printingInvoice} onBack={() => setPrintingInvoice(null)} />
      </div>
    );
  }

  return (
    <div style={{ maxWidth: '1400px', margin: '0 auto' }}>
      <PageHeader
        title="Hóa đơn / Quyết toán"
        subtitle="Sổ cái hóa đơn đã phát hành (chỉ đọc theo BR-54)."
      />

      <div
        className="hms-fade-up"
        style={{
          display: 'flex',
          gap: '12px',
          alignItems: 'center',
          marginBottom: '20px',
          flexWrap: 'wrap',
        }}
      >
        <SearchInput
          value={searchTerm}
          onChange={(val) => {
            setSearchTerm(val);
            setCurrentPage(1);
          }}
          placeholder="Tìm kiếm theo số hóa đơn, mã đơn, tên khách, số phòng..."
        />

        <LuxurySelect
          variant="filter"
          value={selectedBranch}
          onChange={(e) => {
            setSelectedBranch(e.target.value as 'ALL' | 'COLLECT' | 'EVEN' | 'REFUND');
            setCurrentPage(1);
          }}
          containerStyle={{ minWidth: '190px' }}
          options={[
            { value: 'ALL', label: 'Tất cả quyết toán' },
            { value: 'COLLECT', label: 'Đã thu' },
            { value: 'EVEN', label: 'Không phát sinh' },
            { value: 'REFUND', label: 'Đã hoàn' },
          ]}
        />

        <button
          type="button"
          onClick={handleExportReport}
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: '6px',
            padding: '10px 18px',
            backgroundColor: '#ffffff',
            border: '1px solid #ebd9c8',
            borderRadius: '8px',
            fontSize: '13px',
            color: '#482e24',
            fontWeight: 600,
            cursor: 'pointer',
          }}
        >
          Xuất báo cáo
        </button>
      </div>

      <DataTable
        columns={columns}
        data={filteredInvoices}
        currentPage={currentPage}
        onPageChange={setCurrentPage}
        itemLabel="hóa đơn"
        emptyMessage={invoices.length ? 'Không tìm thấy hóa đơn phù hợp.' : 'Chưa có hóa đơn đã phát hành.'}
      />
    </div>
  );
};
