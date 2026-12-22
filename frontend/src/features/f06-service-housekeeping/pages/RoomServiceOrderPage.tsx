import React, { useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { renderQueryState } from '../../../components/common/queryState';
import { serviceCatalogQueryKey, serviceHkService } from '../../../api/services/serviceHk.service';
import { reservationService } from '../../../api/services/reservation.service';
import { LuxurySelect, LuxuryInput, QuantityStepper } from '../../../components/common/FormControls';
import { Button } from '../../../components/common/Button';
import { ModalSection } from '../../../components/common/Modal';
import { PageHeader } from '../../../components/common/PageHeader';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { formatCurrencyVND } from '../../../utils/formatters';

export const RoomServiceOrderPage: React.FC = () => {
  const queryClient = useQueryClient();
  const { notify } = useNotification();
  const [activeTab, setActiveTab] = useState<'CATALOG' | 'DAMAGE'>('CATALOG');

  // Form Service Catalog
  const [params] = useSearchParams();
  const [selectedStayId, setSelectedStayId] = useState(params.get('reservationId') ?? '');
  const [selectedServiceCode, setSelectedServiceCode] = useState('');
  const [quantity, setQuantity] = useState(1);

  // Form Damage (BR-36)
  const [damageAmount, setDamageAmount] = useState(200000);
  const [damageNote, setDamageNote] = useState('');

  const [loading, setLoading] = useState(false);
  const submittingRef = useRef(false);

  const catalogQuery = useQuery({
    queryKey: serviceCatalogQueryKey,
    queryFn: serviceHkService.getCatalogItems,
    select: (items) => items.filter((item) => item.active),
  });
  const { data: catalog = [] } = catalogQuery;

  const staysQuery = useQuery({
    queryKey: ['reservations'],
    queryFn: reservationService.getReservations,
    select: (items) => items.filter((item) => item.status === 'CHECKED_IN' && item.roomNumber),
  });
  const stays = staysQuery.data ?? [];
  const selectedStay = stays.find((stay) => stay.id === selectedStayId);
  const selectedItem = catalog.find((item) => item.code === selectedServiceCode) ?? catalog[0];
  const roomOptions = [
    { value: '', label: 'Chọn phòng đang lưu trú' },
    ...stays.map((stay) => ({ value: stay.id, label: `Phòng ${stay.roomNumber} - ${stay.roomType}` })),
  ];

  const handleOrderCatalog = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submittingRef.current || !selectedStay || !selectedItem) return;
    submittingRef.current = true;
    setLoading(true);
    try {
      await serviceHkService.orderService(selectedStay, selectedItem.code, quantity);
      notify({
        title: 'Đã gửi yêu cầu dịch vụ',
        message: `Phòng ${selectedStay.roomNumber} • ${quantity}× ${selectedItem.name}.`,
        type: 'success',
        addToCenter: true,
      });
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['invoices'] }),
        queryClient.invalidateQueries({ queryKey: ['interim-balance', selectedStay.id] }),
      ]);
    } catch (err: any) {
      void queryClient.invalidateQueries({ queryKey: serviceCatalogQueryKey });
      void queryClient.invalidateQueries({ queryKey: ['reservations'] });
      notify({ title: 'Lỗi khi gọi dịch vụ', message: err.message || 'Không thể thêm dịch vụ.', type: 'error' });
    } finally {
      submittingRef.current = false;
      setLoading(false);
    }
  };

  const handleRecordDamage = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submittingRef.current || !selectedStay || !damageNote.trim()) return;
    submittingRef.current = true;
    setLoading(true);
    try {
      await serviceHkService.recordDamage(selectedStay, damageAmount, damageNote.trim());
      notify({
        title: 'Đã gửi thông tin bồi thường',
        message: `Phòng ${selectedStay.roomNumber} • ${formatCurrencyVND(damageAmount)}.`,
        type: 'warning',
        addToCenter: true,
      });
      setDamageNote('');
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['invoices'] }),
        queryClient.invalidateQueries({ queryKey: ['interim-balance', selectedStay.id] }),
      ]);
    } catch (err: any) {
      void queryClient.invalidateQueries({ queryKey: ['reservations'] });
      notify({ title: 'Lỗi ghi nhận hư hao', message: err.message || 'Không thể ghi nhận hư hao.', type: 'error' });
    } finally {
      submittingRef.current = false;
      setLoading(false);
    }
  };

  const queryState = renderQueryState(catalogQuery, staysQuery);
  const header = (
    <PageHeader
      title="Gọi Dịch vụ Phòng & Báo hỏng Hư hại"
      subtitle="Ghi nhận dịch vụ minibar, giặt ủi và bồi thường hư hại tài sản phòng đang lưu trú."
    />
  );
  if (queryState) return <>{header}{queryState}</>;

  return (
    <div style={{ maxWidth: '1400px', margin: '0 auto' }}>
      {header}

      {/* Tabs synchronized with Royal Luxury palette */}
      <div style={{ display: 'flex', gap: '10px', marginBottom: '18px', flexWrap: 'wrap' }}>
        <button
          type="button"
          onClick={() => setActiveTab('CATALOG')}
          style={{
            padding: '9px 18px',
            borderRadius: '8px',
            border: activeTab === 'CATALOG' ? 'none' : '1px solid #ede8de',
            backgroundColor: activeTab === 'CATALOG' ? '#301910' : '#f5efe6',
            color: activeTab === 'CATALOG' ? '#ffffff' : '#482e24',
            fontWeight: 600,
            fontSize: '13px',
            cursor: 'pointer',
          }}
        >
          Minibar &amp; Giặt ủi
        </button>
        <button
          type="button"
          onClick={() => setActiveTab('DAMAGE')}
          style={{
            padding: '9px 18px',
            borderRadius: '8px',
            border: activeTab === 'DAMAGE' ? 'none' : '1px solid #ede8de',
            backgroundColor: activeTab === 'DAMAGE' ? '#ba1a1a' : '#f5efe6',
            color: activeTab === 'DAMAGE' ? '#ffffff' : '#482e24',
            fontWeight: 600,
            fontSize: '13px',
            cursor: 'pointer',
          }}
        >
          Bồi thường Hư hao
        </button>
      </div>

      {!stays.length && <p role="status">Chưa có phòng đang lưu trú.</p>}
      {activeTab === 'CATALOG' ? (
        <form
          onSubmit={handleOrderCatalog}
          className="hms-fade-up"
          style={{
            backgroundColor: '#ffffff',
            borderRadius: '14px',
            padding: '24px',
            border: '1px solid #ede8de',
            boxShadow: '0 2px 8px rgba(72, 46, 36, 0.04)',
            display: 'flex',
            flexDirection: 'column',
            gap: '16px',
          }}
        >
          <ModalSection title="Chi tiết gọi dịch vụ phòng">
            <div style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}>
              <LuxurySelect
                label="Chọn Phòng nhận dịch vụ"
                requiredMark
                required
                value={selectedStay?.id ?? ''}
                onChange={(e) => setSelectedStayId(e.target.value)}
                options={roomOptions}
                disabled={!stays.length}
              />

              <div style={{ display: 'flex', flexWrap: 'wrap', gap: '12px', alignItems: 'end' }}>
                <LuxurySelect
                  label="Mặt hàng dịch vụ trong danh mục"
                  requiredMark
                  required
                  value={selectedItem?.code ?? ''}
                  disabled={!catalog.length}
                  containerStyle={{ flex: '1 1 160px', minWidth: 0 }}
                  onChange={(e) => setSelectedServiceCode(e.target.value)}
                  options={catalog.map((item) => ({
                    value: item.code,
                    label: `${item.code} - ${item.name} - ${formatCurrencyVND(item.unitPrice)}`,
                  }))}
                />
                <QuantityStepper label="Số lượng" requiredMark value={quantity} min={1} max={99} onChange={setQuantity} />
              </div>
            </div>
          </ModalSection>

          {!catalog.length && <p role="status">Chưa có dịch vụ đang phục vụ.</p>}
          <Button type="submit" variant="primary" fullWidth isLoading={loading} disabled={!selectedStay || !selectedItem}>
            {loading ? 'Đang gửi...' : 'Thêm vào Hóa đơn Phòng'}
          </Button>
        </form>
      ) : (
        <form
          onSubmit={handleRecordDamage}
          className="hms-fade-up"
          style={{
            backgroundColor: '#ffffff',
            borderRadius: '14px',
            padding: '24px',
            border: '1px solid #ede8de',
            boxShadow: '0 2px 8px rgba(72, 46, 36, 0.04)',
            display: 'flex',
            flexDirection: 'column',
            gap: '16px',
          }}
        >
          <ModalSection title="Biên bản bồi thường hư hại tài sản">
            <div style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}>
              <LuxurySelect
                label="Chọn Phòng phát sinh hư hao"
                requiredMark
                required
                value={selectedStay?.id ?? ''}
                onChange={(e) => setSelectedStayId(e.target.value)}
                options={roomOptions}
                disabled={!stays.length}
              />

              <LuxuryInput
                label="Tiền bồi thường"
                requiredMark
                type="number"
                min={1}
                max={50000000}
                step={1}
                required
                value={damageAmount}
                onChange={(e) => setDamageAmount(Number(e.target.value))}
              />

              <div>
                <label htmlFor="room-service-damage-note" style={{ display: 'block', fontSize: '12px', fontWeight: 600, color: '#482e24', marginBottom: '5px' }}>
                  Ghi chú giải trình <span style={{ color: '#ba1a1a' }}>*</span>
                </label>
                <textarea
                  id="room-service-damage-note"
                  required
                  maxLength={200}
                  rows={3}
                  placeholder="Ví dụ: Vỡ ly rượu vang minibar, hỏng điều khiển TV..."
                  value={damageNote}
                  onChange={(e) => setDamageNote(e.target.value)}
                  style={{
                    width: '100%',
                    padding: '9px 12px',
                    borderRadius: '8px',
                    border: '1px solid #dfd5c5',
                    backgroundColor: '#ffffff',
                    fontSize: '13.5px',
                    color: '#362118',
                    outline: 'none',
                    boxSizing: 'border-box',
                  }}
                />
              </div>
            </div>
          </ModalSection>

          <Button type="submit" variant="danger" fullWidth isLoading={loading} disabled={!selectedStay || !damageNote.trim()}>
            {loading ? 'Đang ghi nhận...' : 'Ghi nhận Khoản bồi thường vào Hóa đơn'}
          </Button>
        </form>
      )}
    </div>
  );
};
