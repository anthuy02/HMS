export interface ExcelColumn<T> {
  header: string;
  accessor: (row: T, index: number) => string | number;
  isNumeric?: boolean;
}

function escapeHtml(val: string | number): string {
  return String(val ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

/**
 * Xuất dữ liệu sang file Excel (.xls) chuẩn bảng UTF-8 mở trực tiếp bằng Microsoft Excel.
 */
export function exportToExcel<T>(
  filenameBase: string,
  sheetTitle: string,
  columns: ExcelColumn<T>[],
  rows: T[]
): void {
  const headerCells = columns
    .map(
      (col) =>
        `<th style="background-color:#482e24;color:#f8f5ec;font-weight:bold;padding:8px 12px;border:1px solid #d9cfc1;text-align:left;">${escapeHtml(col.header)}</th>`
    )
    .join('');

  const bodyRows = rows
    .map((row, rowIndex) => {
      const bg = rowIndex % 2 === 0 ? '#ffffff' : '#fdfbf7';
      const cells = columns
        .map((col) => {
          const raw = col.accessor(row, rowIndex);
          const align = col.isNumeric ? 'right' : 'left';
          const formatted =
            col.isNumeric && typeof raw === 'number'
              ? raw.toLocaleString('vi-VN')
              : escapeHtml(raw);
          return `<td style="background-color:${bg};padding:6px 12px;border:1px solid #e6dfd3;text-align:${align};">${formatted}</td>`;
        })
        .join('');
      return `<tr>${cells}</tr>`;
    })
    .join('');

  const html = `
<html xmlns:o="urn:schemas-microsoft-com:office:office" xmlns:x="urn:schemas-microsoft-com:office:excel" xmlns="http://www.w3.org/TR/REC-html40">
<head>
  <meta charset="UTF-8" />
  <style>
    body { font-family: Arial, sans-serif; color: #362118; }
    table { border-collapse: collapse; width: 100%; }
  </style>
</head>
<body>
  <h2 style="color:#482e24;">${escapeHtml(sheetTitle)}</h2>
  <p style="color:#73675e;font-size:12px;">Ngày xuất: ${new Date().toLocaleString('vi-VN')} &bull; Tổng số: ${rows.length} bản ghi</p>
  <table>
    <thead><tr>${headerCells}</tr></thead>
    <tbody>${bodyRows}</tbody>
  </table>
</body>
</html>`;

  const blob = new Blob(['\uFEFF' + html], {
    type: 'application/vnd.ms-excel;charset=utf-8;',
  });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.setAttribute('download', `${filenameBase}_${new Date().toISOString().slice(0, 10)}.xls`);
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
  URL.revokeObjectURL(url);
}
