import type { UseQueryResult } from '@tanstack/react-query';
import { isAxiosError } from 'axios';
import { Button } from './Button';

type QueryState = Pick<UseQueryResult, 'isPending' | 'error' | 'refetch'>;

export function renderQueryState(...queries: QueryState[]) {
  const failed = queries.filter((query) => query.error);
  if (failed.length) {
    const forbidden = failed.some(({ error }) => isAxiosError(error) && error.response?.status === 403);
    return (
      <div role="alert">
        <p>{forbidden ? 'Bạn không có quyền xem dữ liệu này.' : 'Không thể tải dữ liệu. Vui lòng thử lại.'}</p>
        <Button variant="secondary" onClick={() => failed.forEach((query) => void query.refetch())}>
          Thử lại
        </Button>
      </div>
    );
  }
  return queries.some((query) => query.isPending) ? <p role="status">Đang tải dữ liệu…</p> : null;
}
