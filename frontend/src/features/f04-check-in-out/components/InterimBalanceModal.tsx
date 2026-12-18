import { useQuery } from '@tanstack/react-query';
import { stayService } from '../../../api/services/stay.service';
import { Button } from '../../../components/common/Button';
import { CurrencyDisplay } from '../../../components/common/CurrencyDisplay';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { renderQueryState } from '../../../components/common/queryState';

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
  });
  const balance = balanceQuery.data;

  return (
    <Modal
      isOpen
      onClose={onClose}
      title={`Số dư tạm tính · Phòng ${roomNumber}`}
      subtitle="Số dư có thể thay đổi theo thời điểm trả phòng và dịch vụ phát sinh."
      maxWidth="480px"
      footer={<Button variant="outline" onClick={onClose}>Đóng</Button>}
    >
      {renderQueryState(balanceQuery) ?? (balanceQuery.isFetching ? (
        <p role="status">Đang cập nhật số dư…</p>
      ) : balance ? (
        <ModalSection title="Chi phí lưu trú">
          <dl style={{ display: 'grid', gridTemplateColumns: '1fr auto', gap: '10px 16px', margin: 0 }}>
            <dt>Tổng chi phí tạm tính</dt>
            <dd style={{ margin: 0 }}><CurrencyDisplay amount={balance.totalAmount} /></dd>
            <dt>Tiền cọc đã thu</dt>
            <dd style={{ margin: 0 }}><CurrencyDisplay amount={balance.depositPaid} /></dd>
            <dt>{balance.amountDue < 0 ? 'Dự kiến hoàn khách' : 'Còn phải thu'}</dt>
            <dd style={{ margin: 0 }}><CurrencyDisplay amount={Math.abs(balance.amountDue)} /></dd>
          </dl>
        </ModalSection>
      ) : <p role="status">Máy chủ chưa cung cấp đủ dữ liệu để hiển thị số dư tạm tính.</p>)}
    </Modal>
  );
}
