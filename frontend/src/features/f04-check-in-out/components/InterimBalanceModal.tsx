import { useQuery } from '@tanstack/react-query';
import { stayService } from '../../../api/services/stay.service';
import { Button } from '../../../components/common/Button';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { renderQueryState } from '../../../components/common/queryState';
import {
  InvoiceBreakdownTable,
  formatDateTimeVNUtc7,
} from '../../f05-billing/components/InvoiceBreakdownTable';

interface InterimBalanceModalProps {
  reservationId: string;
  roomNumber: string;
  onClose: () => void;
}

export function InterimBalanceModal({ reservationId, roomNumber, onClose }: InterimBalanceModalProps) {
  const balanceQuery = useQuery({
    queryKey: ['interim-balance', reservationId],
    queryFn: () => stayService.getInterimBalance(reservationId),
    refetchOnMount: 'always',
    retry: false,
  });
  const balance = balanceQuery.data;

  return (
    <Modal
      isOpen
      onClose={onClose}
      title={`Số dư tạm tính · Phòng ${roomNumber}`}
      subtitle={
        balance?.asOf
          ? `Tính đến ${formatDateTimeVNUtc7(balance.asOf)}. Số dư có thể thay đổi theo thời điểm trả phòng và dịch vụ phát sinh.`
          : 'Số dư có thể thay đổi theo thời điểm trả phòng và dịch vụ phát sinh.'
      }
      maxWidth="540px"
      footer={<Button variant="outline" onClick={onClose}>Đóng</Button>}
    >
      {renderQueryState(balanceQuery) ?? (balanceQuery.isFetching ? (
        <p role="status">Đang cập nhật số dư…</p>
      ) : balance ? (
        <ModalSection title="Chi phí lưu trú (11 bước)">
          <InvoiceBreakdownTable breakdown={balance} showBranchBanner compact />
        </ModalSection>
      ) : <p role="status">Máy chủ chưa cung cấp đủ dữ liệu để hiển thị số dư tạm tính.</p>)}
    </Modal>
  );
}
