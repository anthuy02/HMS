import React from 'react';
import type { InvoiceBreakdown } from '../../../types/billing.types';

export function formatVnd(amount: number): string {
  if (!Number.isFinite(amount)) return '0 đ';
  return `${new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 0 }).format(amount)} đ`;
}

export function formatDateTimeVNUtc7(iso?: string): string {
  if (!iso) return '—';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).format(date);
}

export interface SettlementBranch {
  kind: 'COLLECT' | 'EVEN' | 'REFUND';
  label: string;
  buttonLabel: string;
  ledgerTag: 'Đã thu' | 'Không phát sinh' | 'Đã hoàn';
  color: string;
  bgColor: string;
  borderColor: string;
}

export function getSettlementBranch(amountDue: number): SettlementBranch {
  if (amountDue > 0) {
    const formatted = formatVnd(amountDue);
    return {
      kind: 'COLLECT',
      label: `Thu thêm của khách: ${formatted}`,
      buttonLabel: `Thu ${formatted} và check-out`,
      ledgerTag: 'Đã thu',
      color: '#ba1a1a',
      bgColor: '#fef2f2',
      borderColor: '#fecaca',
    };
  }
  if (amountDue < 0) {
    const formatted = formatVnd(Math.abs(amountDue));
    return {
      kind: 'REFUND',
      label: `Hoàn lại khách: ${formatted}`,
      buttonLabel: `Hoàn ${formatted} và check-out`,
      ledgerTag: 'Đã hoàn',
      color: '#0369a1',
      bgColor: '#f0f9ff',
      borderColor: '#bae6fd',
    };
  }
  return {
    kind: 'EVEN',
    label: 'Không phát sinh thanh toán',
    buttonLabel: 'Check-out',
    ledgerTag: 'Không phát sinh',
    color: '#15803d',
    bgColor: '#f0fdf4',
    borderColor: '#bbf7d0',
  };
}

interface InvoiceBreakdownTableProps {
  breakdown: InvoiceBreakdown;
  showBranchBanner?: boolean;
  compact?: boolean;
}

interface BreakdownRow {
  key: string;
  label: string;
  value: string;
  emphasize?: boolean;
  dividerTop?: boolean;
  strongDividerTop?: boolean;
  color?: string;
}

export const InvoiceBreakdownTable: React.FC<InvoiceBreakdownTableProps> = ({
  breakdown,
  showBranchBanner = false,
  compact = false,
}) => {
  const branch = getSettlementBranch(breakdown.amountDue);
  const cellPadding = compact ? '6px 10px' : '9px 12px';

  const rows: BreakdownRow[] = [
    { key: 'roomCharge', label: '1. Tiền phòng', value: formatVnd(breakdown.roomCharge) },
    { key: 'holidaySurcharge', label: '2. Phụ thu ngày lễ', value: formatVnd(breakdown.holidaySurcharge) },
    { key: 'earlyCheckInSurcharge', label: '3a. Phụ thu nhận sớm', value: formatVnd(breakdown.earlyCheckInSurcharge) },
    { key: 'lateCheckOutSurcharge', label: '3b. Phụ thu trả muộn', value: formatVnd(breakdown.lateCheckOutSurcharge) },
    { key: 'extraAdultSurcharge', label: '3c. Phụ thu người lớn thêm', value: formatVnd(breakdown.extraAdultSurcharge) },
    { key: 'extraChildSurcharge', label: '3d. Phụ thu trẻ em thêm', value: formatVnd(breakdown.extraChildSurcharge) },
    {
      key: 'discount',
      label: '4. Giảm giá',
      value: breakdown.discount > 0 ? `- ${formatVnd(breakdown.discount)}` : formatVnd(0),
      color: breakdown.discount > 0 ? '#15803d' : undefined,
    },
    {
      key: 'serviceFeeBase',
      label: '5. Cơ sở phí dịch vụ',
      value: formatVnd(breakdown.serviceFeeBase),
      emphasize: true,
      dividerTop: true,
    },
    { key: 'serviceFee', label: '6. Phí dịch vụ', value: formatVnd(breakdown.serviceFee) },
    { key: 'extraServicesTotal', label: '7. Dịch vụ phát sinh', value: formatVnd(breakdown.extraServicesTotal) },
    {
      key: 'taxableAmount',
      label: '8. Cơ sở tính thuế',
      value: formatVnd(breakdown.taxableAmount),
      emphasize: true,
      dividerTop: true,
    },
    { key: 'vatAmount', label: '9. Thuế VAT', value: formatVnd(breakdown.vatAmount) },
    {
      key: 'totalAmount',
      label: '10. Tổng cộng',
      value: formatVnd(breakdown.totalAmount),
      emphasize: true,
      strongDividerTop: true,
      color: '#482e24',
    },
    {
      key: 'depositPaid',
      label: 'Tiền cọc đã thu',
      value: formatVnd(breakdown.depositPaid),
      color: '#15803d',
    },
    {
      key: 'amountDue',
      label: '11. Số dư sau cọc',
      value: breakdown.amountDue < 0 ? `-${formatVnd(Math.abs(breakdown.amountDue))}` : formatVnd(breakdown.amountDue),
      emphasize: true,
      dividerTop: true,
      color: branch.color,
    },
  ];

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
      <table
        aria-label="Bảng kê 11 bước tính tiền"
        style={{
          width: '100%',
          borderCollapse: 'collapse',
          fontSize: compact ? '12.5px' : '13.5px',
          color: '#362118',
          backgroundColor: '#ffffff',
          borderRadius: '10px',
          overflow: 'hidden',
          border: '1px solid #eadfd0',
        }}
      >
        <tbody>
          {rows.map((row) => (
            <tr
              key={row.key}
              data-breakdown-row={row.key}
              style={{
                borderTop: row.strongDividerTop
                  ? '2px solid #482e24'
                  : row.dividerTop
                    ? '1px dashed #dfd5c5'
                    : '1px solid #f4eee6',
                backgroundColor: row.key === 'totalAmount' || row.key === 'amountDue' ? '#fdfbf7' : undefined,
              }}
            >
              <th
                scope="row"
                style={{
                  padding: cellPadding,
                  textAlign: 'left',
                  fontWeight: row.emphasize ? 700 : 500,
                  color: row.color ?? '#482e24',
                }}
              >
                {row.label}
              </th>
              <td
                style={{
                  padding: cellPadding,
                  textAlign: 'right',
                  fontWeight: row.emphasize ? 700 : 500,
                  fontVariantNumeric: 'tabular-nums',
                  color: row.color ?? '#362118',
                  whiteSpace: 'nowrap',
                }}
              >
                {row.value}
              </td>
            </tr>
          ))}
        </tbody>
      </table>

      {showBranchBanner && (
        <div
          data-settlement-branch={branch.kind}
          style={{
            padding: '10px 14px',
            borderRadius: '10px',
            backgroundColor: branch.bgColor,
            border: `1px solid ${branch.borderColor}`,
            color: branch.color,
            fontSize: '13.5px',
            fontWeight: 700,
            textAlign: 'center',
          }}
        >
          {branch.label}
        </div>
      )}
    </div>
  );
};
