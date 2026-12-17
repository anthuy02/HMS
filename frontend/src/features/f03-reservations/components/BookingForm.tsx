import React, { useEffect, useMemo, useRef, useState } from 'react';
import { useMockApi } from '../../../api/config';
import { generateIdempotencyKey } from '../../../api/idempotencyHelper';
import { User, Tag, Receipt, PlusCircle, CheckCircle2, Save } from 'lucide-react';
import { Modal, ModalSection } from '../../../components/common/Modal';
import { ConfirmModal } from '../../../components/common/ConfirmModal';
import { LuxuryInput, LuxurySelect, QuantityStepper } from '../../../components/common/FormControls';
import { LuxuryDatePicker } from '../../../components/common/CalendarPicker';
import { Button } from '../../../components/common/Button';
import { reservationService } from '../../../api/services/reservation.service';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { BookingType, Reservation } from '../../../types/reservation.types';
import { Room, RoomType } from '../../../types/room.types';
import axios from 'axios';

export interface BookingFormProps {
  rooms: Room[];
  isOpen?: boolean;
  initialReservation?: Reservation | null;
  onClose: () => void;
  onReservationsChanged: () => void;
}

const DEFAULT_RATES: Record<RoomType, number> = {
  STANDARD: 800000,
  DELUXE: 1500000,
  SUITE: 2500000,
};

function addDaysISO(baseDate: string, days: number): string {
  const dt = new Date(baseDate);
  if (Number.isNaN(dt.getTime())) return baseDate;
  dt.setDate(dt.getDate() + days);
  return dt.toISOString().slice(0, 10);
}

export const BookingForm: React.FC<BookingFormProps> = ({
  rooms,
  isOpen = true,
  initialReservation = null,
  onClose,
  onReservationsChanged,
}) => {
  const { notify } = useNotification();
  const isEditMode = Boolean(initialReservation);
  const today = useMemo(() => new Date().toISOString().slice(0, 10), []);
  const twoDaysLater = useMemo(() => addDaysISO(today, 2), [today]);

  // Customer info
  const [fullName, setFullName] = useState(initialReservation?.guestInfo.fullName || '');
  const [phone, setPhone] = useState(initialReservation?.guestInfo.phone || '');
  const [email, setEmail] = useState(initialReservation?.guestInfo.email || '');
  const [vipGuest, setVipGuest] = useState(Boolean(initialReservation?.vipGuest));

  // Booking config
  const [bookingType, setBookingType] = useState<BookingType>(initialReservation?.bookingType || 'NIGHTLY');
  const [roomType, setRoomType] = useState<RoomType>(
    initialReservation?.roomType ?? (useMockApi ? 'DELUXE' : rooms.find((room) => room.roomTypeId)?.type ?? '')
  );
  const [roomQuantity, setRoomQuantity] = useState<number>(1);
  const [checkInDate, setCheckInDate] = useState(initialReservation?.checkInDate || today);
  const [checkOutDate, setCheckOutDate] = useState(
    initialReservation
      ? initialReservation.bookingType === 'HOURLY'
        ? addDaysISO(initialReservation.checkInDate, 1)
        : initialReservation.checkOutDate
      : twoDaysLater
  );
  const [hourlyStartTime, setHourlyStartTime] = useState(initialReservation?.hourlyStartTime || '09:00');
  const [hourlyDurationHours, setHourlyDurationHours] = useState<number>(
    initialReservation?.hourlyDurationHours || 3
  );

  // Guests
  const [adultCount, setAdultCount] = useState(initialReservation?.adultCount ?? (useMockApi ? 2 : 1));
  const [child6to11Count, setChild6to11Count] = useState(initialReservation?.child6to11Count ?? 0);
  const [childUnder6Count, setChildUnder6Count] = useState(initialReservation?.childUnder6Count ?? 0);

  // Voucher & Notes
  const [voucherInput, setVoucherInput] = useState(initialReservation?.snapVoucherCode || '');
  const [appliedVoucher, setAppliedVoucher] = useState<{
    code: string;
    type: 'PERCENT' | 'FIXED';
    value: number;
    maxDiscount?: number;
  } | null>(
    initialReservation?.snapVoucherCode && initialReservation.snapVoucherValue
      ? {
          code: initialReservation.snapVoucherCode,
          type: initialReservation.snapVoucherType || 'PERCENT',
          value: initialReservation.snapVoucherValue,
          maxDiscount: initialReservation.snapVoucherMaxDiscount,
        }
      : null
  );
  const [voucherMessage, setVoucherMessage] = useState<{ text: string; ok: boolean } | null>(null);
  const [notes, setNotes] = useState(initialReservation?.notes || '');

  useEffect(() => {
    if (initialReservation) {
      setFullName(initialReservation.guestInfo.fullName || '');
      setPhone(initialReservation.guestInfo.phone || '');
      setEmail(initialReservation.guestInfo.email || '');
      setVipGuest(Boolean(initialReservation.vipGuest));
      setBookingType(initialReservation.bookingType || 'NIGHTLY');
      setRoomType(initialReservation.roomType || 'DELUXE');
      setRoomQuantity(1);
      setCheckInDate(initialReservation.checkInDate || today);
      setCheckOutDate(
        initialReservation.bookingType === 'HOURLY'
          ? addDaysISO(initialReservation.checkInDate || today, 1)
          : initialReservation.checkOutDate || twoDaysLater
      );
      setHourlyStartTime(initialReservation.hourlyStartTime || '09:00');
      setHourlyDurationHours(initialReservation.hourlyDurationHours || 3);
      setAdultCount(initialReservation.adultCount ?? 2);
      setChild6to11Count(initialReservation.child6to11Count ?? 0);
      setChildUnder6Count(initialReservation.childUnder6Count ?? 0);
      setVoucherInput(initialReservation.snapVoucherCode || '');
      setAppliedVoucher(
        initialReservation.snapVoucherCode && initialReservation.snapVoucherValue
          ? {
              code: initialReservation.snapVoucherCode,
              type: initialReservation.snapVoucherType || 'PERCENT',
              value: initialReservation.snapVoucherValue,
              maxDiscount: initialReservation.snapVoucherMaxDiscount,
            }
          : null
      );
      setVoucherMessage(null);
      setNotes(initialReservation.notes || '');
      setErrorMsg('');
    }
  }, [initialReservation, today, twoDaysLater]);

  // Rooms inventory for availability hint & rate
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState('');

  const roomRates = useMemo(() => {
    const rates = new Map(useMockApi ? Object.entries(DEFAULT_RATES) : []);
    rooms.forEach((room) => {
      if (room.pricePerNight > 0) rates.set(room.type, room.pricePerNight);
    });
    return rates;
  }, [rooms]);

  const nights = useMemo(() => {
    if (bookingType === 'HOURLY') return 1;
    const diff = Math.round(
      (new Date(checkOutDate).getTime() - new Date(checkInDate).getTime()) / (1000 * 60 * 60 * 24)
    );
    return diff > 0 ? diff : 1;
  }, [bookingType, checkInDate, checkOutDate]);

  const pricing = useMemo(() => {
    const unitRate = roomRates.get(roomType) ?? 0;
    let singleRoomBase = 0;
    if (bookingType === 'NIGHTLY') {
      singleRoomBase = unitRate * nights;
    } else {
      const ratio = hourlyDurationHours <= 3 ? 0.3 : Math.min(1.0, 0.3 + (hourlyDurationHours - 3) * 0.1);
      singleRoomBase = Math.round(unitRate * ratio);
    }
    const subtotal = singleRoomBase * roomQuantity;

    // VIP discount: 10% for Nightly >= 3 nights
    const vipDiscount = bookingType === 'NIGHTLY' && vipGuest && nights >= 3 ? Math.round(subtotal * 0.1) : 0;

    // Voucher discount
    let voucherDiscount = 0;
    if (appliedVoucher) {
      if (appliedVoucher.type === 'PERCENT') {
        const raw = Math.round((subtotal * appliedVoucher.value) / 100);
        voucherDiscount = appliedVoucher.maxDiscount ? Math.min(raw, appliedVoucher.maxDiscount) : raw;
      } else {
        voucherDiscount = Math.min(subtotal, appliedVoucher.value);
      }
    }

    const totalDiscount = Math.min(subtotal, vipDiscount + voucherDiscount);
    const afterDiscount = Math.max(0, subtotal - totalDiscount);
    const depositRequired = Math.round(afterDiscount * 0.3);

    return {
      subtotal,
      totalDiscount,
      depositRequired,
    };
  }, [roomRates, roomType, bookingType, nights, hourlyDurationHours, roomQuantity, vipGuest, appliedVoucher]);

  const handleApplyVoucher = () => {
    const code = voucherInput.trim().toUpperCase();
    if (!code) {
      setAppliedVoucher(null);
      setVoucherMessage({ text: 'Vui lòng nhập mã Voucher trước khi áp dụng.', ok: false });
      return;
    }
    if (code === 'SALE10' || code === 'WELCOME10') {
      if (bookingType === 'NIGHTLY' && nights < 2 && code === 'SALE10') {
        setVoucherMessage({ text: 'Mã SALE10 yêu cầu đặt tối thiểu 2 đêm.', ok: false });
        return;
      }
      setAppliedVoucher({ code, type: 'PERCENT', value: 10, maxDiscount: 200000 });
      setVoucherMessage({ text: `Đã áp dụng mã ${code}: Giảm 10% (tối đa 200.000đ).`, ok: true });
      return;
    }
    if (code === 'OFF300K') {
      setAppliedVoucher({ code, type: 'FIXED', value: 300000 });
      setVoucherMessage({ text: 'Đã áp dụng mã OFF300K: Giảm trực tiếp 300.000đ.', ok: true });
      return;
    }
    setAppliedVoucher(null);
    setVoucherMessage({ text: `Mã "${code}" không hợp lệ hoặc đã hết hạn. Thử SALE10 hoặc OFF300K.`, ok: false });
  };

  const pendingCreate = useRef<{ payload: string; key: string; uncertain: boolean } | null>(null);
  const completedPayload = useRef<string | null>(null);
  const [createdCount, setCreatedCount] = useState(0);
  const [confirmClose, setConfirmClose] = useState(false);
  const handleClose = () => {
    if (loading) return;
    if (createdCount > 0 || pendingCreate.current) {
      setConfirmClose(true);
      return;
    }
    onClose();
  };
  const changedDates = initialReservation && (
    checkInDate !== initialReservation.checkInDate ||
    (bookingType === 'NIGHTLY' && checkOutDate !== initialReservation.checkOutDate)
  );
  const hasOtherChanges = useMemo(() => {
    if (!isEditMode || !initialReservation) return true;
    return (
      fullName.trim() !== (initialReservation.guestInfo.fullName || '').trim() ||
      phone.trim() !== (initialReservation.guestInfo.phone || '').trim() ||
      email.trim() !== (initialReservation.guestInfo.email || '').trim() ||
      vipGuest !== Boolean(initialReservation.vipGuest) ||
      bookingType !== initialReservation.bookingType ||
      roomType !== initialReservation.roomType ||
      (bookingType === 'HOURLY' &&
        (hourlyStartTime !== (initialReservation.hourlyStartTime || '09:00') ||
          hourlyDurationHours !== (initialReservation.hourlyDurationHours || 3))) ||
      adultCount !== (initialReservation.adultCount ?? 2) ||
      child6to11Count !== (initialReservation.child6to11Count ?? 0) ||
      childUnder6Count !== (initialReservation.childUnder6Count ?? 0) ||
      (appliedVoucher?.code || '') !== (initialReservation.snapVoucherCode || '') ||
      notes.trim() !== (initialReservation.notes || '').trim()
    );
  }, [
    isEditMode,
    initialReservation,
    fullName,
    phone,
    email,
    vipGuest,
    bookingType,
    roomType,
    hourlyStartTime,
    hourlyDurationHours,
    adultCount,
    child6to11Count,
    childUnder6Count,
    appliedVoucher,
    notes,
  ]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (loading) return;
    if (!useMockApi) {
      setErrorMsg('Tạo và sửa đơn chưa khả dụng trên API thật.');
      return;
    }
    setErrorMsg('');
    setLoading(true);
    let completed = createdCount;

    try {
      const effectiveCheckOut = bookingType === 'HOURLY' ? checkInDate : checkOutDate;
      const payload = {
        bookingType,
        roomType,
        guestInfo: {
          fullName: fullName.trim(),
          phone: phone.trim(),
          email: email.trim() || undefined,
        },
        checkInDate,
        checkOutDate: effectiveCheckOut,
        hourlyStartTime: bookingType === 'HOURLY' ? hourlyStartTime : undefined,
        hourlyDurationHours: bookingType === 'HOURLY' ? hourlyDurationHours : undefined,
        adultCount,
        child6to11Count,
        childUnder6Count,
        guestCount: adultCount + child6to11Count,
        vipGuest,
        snapVoucherCode: appliedVoucher?.code,
        snapVoucherType: appliedVoucher?.type,
        snapVoucherValue: appliedVoucher?.value,
        snapVoucherMaxDiscount: appliedVoucher?.maxDiscount,
        notes: notes.trim() || undefined,
      };

      if (isEditMode && initialReservation) {
        await reservationService.updateReservation(initialReservation.id, payload);
        notify({
          title: 'Cập nhật đặt phòng thành công',
          message: `Đã lưu toàn bộ thông tin mới cho đơn ${initialReservation.reservationCode}.`,
          type: 'success',
          addToCenter: true,
          link: '/reservations',
        });
      } else {
        const roomTypeId = rooms.find((room) => room.type === roomType)?.roomTypeId;
        const request = { ...payload, roomTypeId };
        const signature = JSON.stringify(request);
        if (completedPayload.current && completedPayload.current !== signature) {
          throw new Error('Không thể thay đổi thông tin khi đang tiếp tục đặt nhiều phòng.');
        }
        // Each room is a separate booking. Resume at the first unconfirmed request.
        while (completed < roomQuantity) {
          if (pendingCreate.current?.payload !== signature) {
            pendingCreate.current = { payload: signature, key: generateIdempotencyKey(), uncertain: false };
          }
          await reservationService.createReservation(request, pendingCreate.current.key);
          completedPayload.current = signature;
          pendingCreate.current = null;
          completed++;
          setCreatedCount(completed);
        }

        notify({
          title: 'Tạo đặt phòng thành công',
          message: `Đã tạo ${roomQuantity} đơn đặt phòng cho khách ${fullName.trim()}.`,
          type: 'success',
          addToCenter: true,
          link: '/reservations',
        });
      }
      onReservationsChanged();
      onClose();
    } catch (err: any) {
      // Validation errors from the local mock or definite HTTP rejection did not create this request.
      if (pendingCreate.current) {
        const status = axios.isAxiosError<{ code?: string }>(err) ? err.response?.status : undefined;
        const code = axios.isAxiosError<{ code?: string }>(err) ? err.response?.data?.code : undefined;
        const rejectedMock = useMockApi && !axios.isAxiosError(err) && err instanceof Error && err.name === 'Error';
        const rejectedHttp = status !== undefined && status >= 400 && status < 500 && status !== 408 &&
          (status !== 409 || code === 'ROOM_NOT_AVAILABLE');
        if (!pendingCreate.current.uncertain && (rejectedMock || rejectedHttp)) {
          pendingCreate.current = null;
        } else {
          pendingCreate.current.uncertain = true;
        }
      }
      // Refresh the list even when only part of a multi-room booking succeeded.
      if (completed > createdCount) onReservationsChanged();
      setErrorMsg(
        err?.message ||
          (isEditMode
            ? 'Không thể cập nhật đơn đặt phòng. Vui lòng kiểm tra lại thông tin.'
            : 'Không thể tạo đơn đặt phòng. Vui lòng kiểm tra lại thông tin.')
      );
    } finally {
      setLoading(false);
    }
  };

  return (<>
    <Modal
      isOpen={isOpen}
      onClose={handleClose}
      title={isEditMode ? `Chỉnh sửa đặt phòng ${initialReservation?.reservationCode || ''}` : 'Tạo đặt phòng mới'}
      badge={isEditMode ? initialReservation?.reservationCode || 'EDIT' : 'SCR-RES-02'}
      subtitle={
        isEditMode
          ? 'Cập nhật đầy đủ thông tin khách hàng và cấu hình đặt phòng'
          : 'Nhập thông tin khách hàng và cấu hình đặt phòng theo quy chuẩn hệ thống'
      }
      maxWidth="660px"
      footer={
        <>
          <Button type="button" variant="outline" onClick={handleClose} disabled={loading}>
            Hủy
          </Button>
          <Button
            type="submit"
            form="create-reservation-form"
            variant="primary"
            isLoading={loading}
            disabled={loading || !useMockApi || (isEditMode && !changedDates && !hasOtherChanges)}
            icon={isEditMode ? <Save size={15} /> : <PlusCircle size={15} />}
          >
            {isEditMode ? 'Lưu thay đổi' : 'Tạo đặt phòng'}
          </Button>
        </>
      }
    >
      <form id="create-reservation-form" onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}>
        {errorMsg && (
          <div
            style={{
              padding: '10px 14px',
              backgroundColor: '#fef2f2',
              border: '1px solid #fecaca',
              borderRadius: '10px',
              color: '#991b1b',
              fontSize: '12.5px',
              fontWeight: 600,
            }}
          >
            {createdCount > 0 && <p>Đã tạo {createdCount}/{roomQuantity} đơn. Thử lại để tiếp tục với các đơn còn lại.</p>}
            {errorMsg}
          </div>
        )}
        {!useMockApi && <p role="status">Tạo và sửa đơn tạm thời chưa khả dụng trên API thật trong khi hệ thống hoàn thiện lưu thông tin và chống tạo trùng.</p>}

        <fieldset disabled={(!useMockApi && isEditMode) || createdCount > 0 || Boolean(pendingCreate.current) || loading} style={{ border: 0, margin: 0, padding: 0, minWidth: 0, display: 'flex', flexDirection: 'column', gap: '14px' }}>

        {/* Section 1: THÔNG TIN KHÁCH HÀNG (matches Figma 9-314) */}
        <ModalSection title="Thông tin khách hàng" icon={<User size={14} color="#5c4638" />}>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(160px, 1fr))', gap: '10px' }}>
            <LuxuryInput
              label="Họ và tên khách"
              requiredMark
              required
              placeholder="Nguyễn Văn A"
              value={fullName}
              onChange={(e) => setFullName(e.target.value)}
            />
            <LuxuryInput
              label="Số điện thoại"
              requiredMark
              required
              placeholder="0901234567"
              value={phone}
              onChange={(e) => setPhone(e.target.value)}
            />
            <LuxuryInput
              label="Email"
              type="email"
              placeholder="a@gmail.com"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
            />
          </div>

          <label
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              gap: '8px',
              marginTop: '11px',
              fontSize: '12px',
              color: '#482e24',
              cursor: 'pointer',
              userSelect: 'none',
            }}
          >
            <input
              type="checkbox"
              checked={vipGuest}
              onChange={(e) => setVipGuest(e.target.checked)}
              style={{ accentColor: '#482e24', width: '15px', height: '15px', cursor: 'pointer' }}
            />
            <span>
              <b>Khách hàng VIP</b>{' '}
              <span style={{ color: '#786c65' }}>Ưu đãi giảm 10% nếu đơn đêm ≥ 3 đêm &amp; không ngày lễ</span>
            </span>
          </label>
        </ModalSection>

        {/* Section 2: LOẠI HÌNH ĐẶT PHÒNG strip */}
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            flexWrap: 'wrap',
            gap: '12px',
            backgroundColor: '#ffffff',
            border: '1px solid #dfd5c5',
            borderRadius: '10px',
            padding: '10px 16px',
          }}
        >
          <span style={{ fontSize: '11.5px', fontWeight: 700, color: '#5c4638', letterSpacing: '0.4px' }}>
            LOẠI HÌNH ĐẶT PHÒNG:
          </span>

          <div style={{ display: 'flex', alignItems: 'center', gap: '18px', flexWrap: 'wrap' }}>
            <label
              style={{
                display: 'inline-flex',
                alignItems: 'center',
                gap: '7px',
                fontSize: '13px',
                fontWeight: bookingType === 'NIGHTLY' ? 700 : 500,
                color: bookingType === 'NIGHTLY' ? '#362118' : '#786c65',
                cursor: 'pointer',
              }}
            >
              <input
                type="radio"
                name="bookingType"
                value="NIGHTLY"
                checked={bookingType === 'NIGHTLY'}
                onChange={() => setBookingType('NIGHTLY')}
                style={{ accentColor: '#482e24', cursor: 'pointer' }}
              />
              Theo đêm
            </label>

            <label
              style={{
                display: 'inline-flex',
                alignItems: 'center',
                gap: '7px',
                fontSize: '13px',
                fontWeight: bookingType === 'HOURLY' ? 700 : 500,
                color: bookingType === 'HOURLY' ? '#362118' : '#786c65',
                cursor: 'pointer',
              }}
            >
              <input
                type="radio"
                name="bookingType"
                value="HOURLY"
                disabled={!useMockApi}
                checked={bookingType === 'HOURLY'}
                onChange={() => setBookingType('HOURLY')}
                style={{ accentColor: '#482e24', cursor: 'pointer' }}
              />
              Theo giờ
            </label>
          </div>
        </div>

        {/* Section 3: Room Type & Quantity */}
        <div style={{ display: 'grid', gridTemplateColumns: '1.6fr 1fr', gap: '12px' }}>
          <LuxurySelect
            label="Chọn loại phòng"
            requiredMark
            value={roomType}
            onChange={(e) => setRoomType(e.target.value as RoomType)}
            options={Array.from(roomRates, ([value, rate]) => ({
              value,
              label: value + ' - ' + rate.toLocaleString('vi-VN') + 'đ/đêm',
            }))}
          />

          <LuxurySelect
            label="Số lượng phòng"
            requiredMark
            disabled={isEditMode || createdCount > 0}
            value={String(roomQuantity)}
            onChange={(e) => setRoomQuantity(Number(e.target.value))}
            options={[
              { value: '1', label: '1 phòng' },
              { value: '2', label: '2 phòng' },
              { value: '3', label: '3 phòng' },
            ]}
          />
        </div>

        {/* Section 4: Check-in / Check-out Dates or Hourly Slots */}
        {bookingType === 'NIGHTLY' ? (
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px' }}>
            <LuxuryDatePicker
              label="Ngày nhận"
              disabled={!useMockApi && isEditMode}
              requiredMark
              value={checkInDate}
              onChange={(nextIn) => {
                setCheckInDate(nextIn);
                if (new Date(checkOutDate) <= new Date(nextIn)) {
                  setCheckOutDate(addDaysISO(nextIn, 1));
                }
              }}
            />
            <LuxuryDatePicker
              label="Ngày trả"
              disabled={!useMockApi && isEditMode}
              requiredMark
              min={addDaysISO(checkInDate, 1)}
              value={checkOutDate}
              onChange={(nextOut) => setCheckOutDate(nextOut)}
            />
          </div>
        ) : (
          <div style={{ display: 'grid', gridTemplateColumns: '1.2fr 1fr 1fr', gap: '12px' }}>
            <LuxuryDatePicker
              label="Ngày sử dụng"
              disabled={!useMockApi && isEditMode}
              requiredMark
              value={checkInDate}
              onChange={(nextDate) => setCheckInDate(nextDate)}
            />
            <LuxuryInput
              label="Giờ nhận phòng"
              requiredMark
              type="time"
              min="06:00"
              max="22:00"
              value={hourlyStartTime}
              onChange={(e) => setHourlyStartTime(e.target.value)}
            />
            <LuxurySelect
              label="Thời lượng thuê"
              requiredMark
              value={String(hourlyDurationHours)}
              onChange={(e) => setHourlyDurationHours(Number(e.target.value))}
              options={[1, 2, 3, 4, 5, 6, 8, 10].map((h) => ({
                value: String(h),
                label: `${h} giờ`,
              }))}
            />
          </div>
        )}

        {/* Section 5: 3 Guest QuantitySteppers */}
        <div>
          <label style={{ display: 'block', fontSize: '12px', fontWeight: 600, color: '#482e24', marginBottom: '6px' }}>
            Số lượng khách <span style={{ color: '#ba1a1a' }}>*</span>
          </label>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: '10px' }}>
            <QuantityStepper label="Người lớn" requiredMark value={adultCount} min={1} max={8} onChange={setAdultCount} />
            <QuantityStepper label="Trẻ em 6-11t" value={child6to11Count} min={0} max={6} onChange={setChild6to11Count} />
            <QuantityStepper label="Trẻ em <6t" value={childUnder6Count} min={0} max={4} onChange={setChildUnder6Count} />
          </div>
        </div>

        {/* Section 6: Voucher Input + Áp dụng */}
        <div>
          <label style={{ display: 'block', fontSize: '12px', fontWeight: 600, color: '#482e24', marginBottom: '5px' }}>
            Mã Voucher khuyến mãi
          </label>
          <div style={{ display: 'flex', gap: '8px', alignItems: 'center' }}>
            <div style={{ flex: 1 }}>
              <LuxuryInput
                placeholder="NHẬP MÃ VOUCHER"
                value={voucherInput}
                onChange={(e) => setVoucherInput(e.target.value.toUpperCase())}
                style={{ backgroundColor: '#faf7f2' }}
              />
            </div>
            <Button type="button" variant="primary" icon={<Tag size={14} />} onClick={handleApplyVoucher}>
              Áp dụng
            </Button>
          </div>
          {voucherMessage && (
            <div
              style={{
                display: 'flex',
                alignItems: 'center',
                gap: '5px',
                marginTop: '5px',
                fontSize: '11.5px',
                fontWeight: 600,
                color: voucherMessage.ok ? '#15803d' : '#ba1a1a',
              }}
            >
              {voucherMessage.ok && <CheckCircle2 size={13} />}
              {voucherMessage.text}
            </div>
          )}
        </div>

        {/* Section 7: Notes */}
        <LuxuryInput
          label="Ghi chú"
          placeholder="Yêu cầu phòng tầng cao, giường đơn/đôi..."
          value={notes}
          onChange={(e) => setNotes(e.target.value)}
          style={{ backgroundColor: '#faf7f2' }}
        />

        {/* Section 8: Deposit & Price Snapshot Summary */}
        <ModalSection
          title="Tóm tắt tiền cọc & Snapshot giá"
          icon={<Receipt size={14} color="#5c4638" />}
          rightLabel="Tạm tính"
        >
          <div style={{ display: 'flex', flexDirection: 'column', gap: '7px', fontSize: '12.5px' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', color: '#5c4638' }}>
              <span>Tiền phòng dự kiến:</span>
              <span style={{ fontWeight: 700, color: '#362118' }}>{pricing.subtotal.toLocaleString('vi-VN')}đ</span>
            </div>

            <div style={{ display: 'flex', justifyContent: 'space-between', color: '#15803d' }}>
              <span>Giảm giá voucher / VIP:</span>
              <span style={{ fontWeight: 600 }}>-{pricing.totalDiscount.toLocaleString('vi-VN')}đ</span>
            </div>

            <div style={{ borderTop: '1px solid #dfd5c5', margin: '3px 0' }} />

            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <span style={{ fontWeight: 700, color: '#362118', fontSize: '13.5px' }}>
                Tiền cọc yêu cầu:
              </span>
              <span style={{ fontWeight: 800, color: '#482e24', fontSize: '16px' }}>
                {pricing.depositRequired.toLocaleString('vi-VN')}đ
              </span>
            </div>
          </div>
        </ModalSection>
        </fieldset>
      </form>
    </Modal>
    <ConfirmModal
      isOpen={confirmClose}
      title="Đóng khi đặt phòng chưa hoàn tất?"
      message={`Đã tạo ${createdCount}/${roomQuantity} đơn.${pendingCreate.current ? ' Yêu cầu gần nhất chưa xác định kết quả. Hãy kiểm tra danh sách đơn và liên hệ quản lý trước khi đặt lại để tránh trùng.' : ' Các phòng còn lại chưa được đặt. Hãy kiểm tra danh sách đơn trước khi tạo thêm.'} Đóng cửa sổ sẽ không giữ tiến độ và mã thử lại.`}
      confirmText="Đóng và kiểm tra đơn"
      cancelText="Tiếp tục xử lý"
      onConfirm={() => { setConfirmClose(false); onReservationsChanged(); onClose(); }}
      onCancel={() => setConfirmClose(false)}
    />
  </>
  );
};
