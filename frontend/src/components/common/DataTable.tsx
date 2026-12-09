import type { CSSProperties, ReactNode } from 'react';
import { Pagination } from './FormControls';
import './DataTable.css';

export interface Column<T> {
  key: string;
  header: string;
  render: (row: T) => ReactNode;
  width?: string;
  align?: CSSProperties['textAlign'];
}

interface DataTableProps<T> {
  columns: Column<T>[];
  data: T[];
  currentPage: number;
  onPageChange: (page: number) => void;
  pageSize?: number;
  itemLabel?: string;
  emptyMessage?: string;
}

export function DataTable<T extends { id: string | number }>({
  columns,
  data,
  currentPage,
  onPageChange,
  pageSize = 6,
  itemLabel,
  emptyMessage = 'Không tìm thấy dữ liệu phù hợp.',
}: DataTableProps<T>) {
  const totalPages = Math.max(1, Math.ceil(data.length / pageSize));
  const page = Math.min(Math.max(1, currentPage), totalPages);
  const rows = data.slice((page - 1) * pageSize, page * pageSize);

  return (
    <div className="hms-data-table-card hms-fade-up">
      <div className="hms-table-scroll">
        <table className="hms-data-table">
          <thead>
            <tr>
              {columns.map(({ key, header, width, align }) => (
                <th key={key} scope="col" style={{ width, textAlign: align }}>{header}</th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.length === 0 ? (
              <tr>
                <td className="hms-data-table-empty" colSpan={columns.length}>{emptyMessage}</td>
              </tr>
            ) : (
              rows.map((row, index) => (
                <tr key={row.id} className="hms-row-animate" style={{ animationDelay: `${index * 40}ms` }}>
                  {columns.map(({ key, align, render }) => (
                    <td key={key} style={{ textAlign: align }}>{render(row)}</td>
                  ))}
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
      <Pagination
        currentPage={page}
        totalItems={data.length}
        pageSize={pageSize}
        itemLabel={itemLabel}
        onPageChange={onPageChange}
      />
    </div>
  );
}
