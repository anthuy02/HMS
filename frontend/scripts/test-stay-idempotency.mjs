import assert from 'node:assert/strict';
import { chromium, expect } from '@playwright/test';
import { createServer } from 'vite';

// Test the mounted production modals while replacing only the API boundary.
process.env.VITE_USE_MOCK ??= 'true';
const useMock = process.env.VITE_USE_MOCK !== 'false';
const server = await createServer({ server: { host: '127.0.0.1', port: 0, strictPort: true } });
await server.listen();
const address = server.httpServer.address();
const browser = await chromium.launch();
try {
  const page = await browser.newPage();
  await page.goto(`http://127.0.0.1:${address.port}/login`);
  await page.evaluate(async () => {
    const React = await import('/node_modules/.vite/deps/react.js');
    const client = await import('/node_modules/.vite/deps/react-dom_client.js');
    const createRoot = client.createRoot ?? client.default.createRoot;
    const { CheckInModal } = await import('/src/features/f04-check-in-out/components/CheckInModal.tsx');
    const { CheckOutModal } = await import('/src/features/f04-check-in-out/components/CheckOutModal.tsx');
    const { stayService } = await import('/src/api/services/stay.service.ts');
    const { BookingForm } = await import('/src/features/f03-reservations/components/BookingForm.tsx');
    const { NotificationProvider } = await import('/src/app/providers/NotificationProvider.tsx');
    const { reservationService } = await import('/src/api/services/reservation.service.ts');
    const host = document.createElement('div');
    document.body.replaceChildren(host);
    const root = createRoot(host);
    window.stayTestCalls = [];
    stayService.checkIn = async (id, roomId, key) => {
      window.stayTestCalls.push({ id, roomId, key });
      throw new Error('Thử lại check-in');
    };
    stayService.checkOut = async (id, time, key) => {
      window.stayTestCalls.push({ id, time, key });
      throw new Error('Thử lại check-out');
    };
    window.renderStayTest = (type, id, roomId = 'room-' + id) => {
      const reservation = {
        id, roomId, roomNumber: id,
        guestInfo: { fullName: 'Khách thử nghiệm' },
        checkInDate: '2026-12-15', checkOutDate: '2026-12-16',
        totalPrice: 1200000, snapNightlyRate: 600000,
      };
      root.render((React.createElement ?? React.default.createElement)(type === 'check-in' ? CheckInModal : CheckOutModal, {
        isOpen: true, reservation, onClose: () => {}, onSuccess: () => {},
      }));
    };
    window.bookingClosed = 0;
    window.cancelOnRealApi = async () => {
      try {
        await reservationService.cancelReservation('reservation-id', 'key');
        return 'unexpected-success';
      } catch (error) {
        return error.message;
      }
    };
    window.renderBookingTest = (editing = false, failure = 'mock') => {
      window.bookingCalls = [];
      reservationService.createReservation = async (_payload, key) => {
        window.bookingCalls.push(key);
        if (failure === 'partial' && window.bookingCalls.length === 1) return { id: 'created-first' };
        if (failure === 'mock') throw new Error('booking rejected');
        if (failure === 'network') throw { isAxiosError: true, message: 'booking rejected' };
        if (failure === 'server') throw { isAxiosError: true, message: 'booking rejected', response: { status: 500 } };
        const status = failure === 'bad-request' ? 400 : 409;
        const code = failure === 'full' || failure === 'partial' ? 'ROOM_NOT_AVAILABLE' : failure === 'conflict-no-code' ? undefined : 'CONCURRENT_CONFLICT';
        throw { isAxiosError: true, message: 'booking rejected', response: { status, data: { code } } };
      };
      const reservation = editing ? {
        id: 'reservation-1', reservationCode: 'R1', status: 'CONFIRMED', bookingType: 'NIGHTLY',
        roomType: 'DELUXE', guestInfo: { fullName: 'Guest', phone: '0901234567' },
        checkInDate: '2026-12-20', checkOutDate: '2026-12-22',
      } : null;
      root.render((React.createElement ?? React.default.createElement)(NotificationProvider, null,
        (React.createElement ?? React.default.createElement)(BookingForm, {
          key: failure + String(editing), rooms: [], isOpen: true, initialReservation: reservation,
          onClose: () => { window.bookingClosed++; }, onReservationsChanged: () => {},
        })));
    };
  });

  if (!useMock) {
    for (const type of ['check-in', 'check-out']) {
      await page.evaluate((value) => { window.stayTestCalls = []; window.renderStayTest(value, 'A'); }, type);
      const name = type === 'check-in' ? 'Xác nhận Check-in' : 'Xác nhận Check-out';
      const button = page.getByRole('button', { name });
      await button.waitFor();
      assert.equal(await button.isDisabled(), true, `${type} must be disabled for the real API`);
      assert.equal(await page.evaluate(() => window.stayTestCalls.length), 0);
    }
    await page.evaluate(() => window.renderBookingTest(true));
    const bookingForm = page.locator('#create-reservation-form');
    await bookingForm.waitFor();
    assert.equal(await bookingForm.locator('fieldset').getAttribute('disabled'), '', 'Editing must be disabled for the real API');
    assert.equal(await page.getByRole('button', { name: 'Lưu thay đổi' }).isDisabled(), true);
    await page.evaluate(() => window.renderBookingTest(false));
    assert.equal(await page.getByRole('button', { name: 'Tạo đặt phòng' }).isDisabled(), true, 'Creating must be disabled for the real API');
    assert.match(await page.evaluate(() => window.cancelOnRealApi()), /chưa khả dụng/);
    const servicePage = await browser.newPage();
    await servicePage.addInitScript(() => {
      localStorage.setItem('token', 'test-token');
      localStorage.setItem('currentUser', JSON.stringify({ id: 'receptionist', username: 'letan01', fullName: 'Lễ tân', role: 'RECEPTIONIST', isActive: true }));
    });
    await servicePage.route('**/api/reservations', (route) => route.fulfill({
      status: 200, headers: { 'access-control-allow-origin': '*', 'access-control-allow-headers': 'authorization,content-type' }, contentType: 'application/json',
      body: JSON.stringify([{ id: 'stay-1', reservationCode: 'R1', status: 'CHECKED_IN', roomNumber: '101', roomTypeName: 'STANDARD', guestName: 'Guest', guestPhone: '0901234567' }]),
    }));
    await servicePage.route('**/api/service-catalog', (route) => route.fulfill({
      status: 200, headers: { 'access-control-allow-origin': '*', 'access-control-allow-headers': 'authorization,content-type' }, contentType: 'application/json',
      body: JSON.stringify([{ code: 'MB01', name: 'Water', category: 'MINIBAR', unitPrice: 10000, active: true }]),
    }));
    await servicePage.goto(`http://127.0.0.1:${address.port}/service-orders`);
    const serviceButton = servicePage.getByRole('button', { name: 'Thêm vào Hóa đơn Phòng' });
    await expect(serviceButton).toBeDisabled();
    await servicePage.getByRole('button', { name: 'Bồi thường Hư hao' }).click();
    await expect(servicePage.getByRole('button', { name: 'Ghi nhận Khoản bồi thường vào Hóa đơn' })).toBeDisabled();
    await servicePage.close();
    console.log('PASS: check-in and check-out are disabled for the real API.');
  } else for (const type of ['check-in', 'check-out']) {
    const buttonName = type === 'check-in' ? 'Xác nhận Check-in' : 'Xác nhận Check-out';
    await page.evaluate((value) => { window.stayTestCalls = []; window.renderStayTest(value, 'A'); }, type);
    const button = page.getByRole('button', { name: buttonName });
    await button.click();
    await page.getByText(`Thử lại ${type}`).waitFor();
    await button.click();
    await page.waitForFunction(() => window.stayTestCalls.length === 2);
    await page.evaluate((value) => window.renderStayTest(value, 'B'), type);
    await page.getByRole('dialog', { name: type === 'check-in' ? 'Xác nhận Nhận Phòng B' : /Trả Phòng B/ }).waitFor();
    await button.click();
    await page.waitForFunction(() => window.stayTestCalls.length === 3);
    await button.click();
    await page.waitForFunction(() => window.stayTestCalls.length === 4);
    const calls = await page.evaluate(() => window.stayTestCalls);
    assert.deepEqual(calls.map((call) => call.id), ['A', 'A', 'B', 'B']);
    assert.match(calls[0].key, /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i);
    assert.equal(calls[0].key, calls[1].key, 'Retry of reservation A must reuse the key');
    assert.notEqual(calls[0].key, calls[2].key, 'A different reservation needs a different key');
    assert.equal(calls[2].key, calls[3].key, 'Retry of reservation B must reuse the key');
    if (type === 'check-in') {
      await page.evaluate(() => window.renderStayTest('check-in', 'B', 'other-room'));
      await button.click();
      await page.waitForFunction(() => window.stayTestCalls.length === 5);
      const updatedCalls = await page.evaluate(() => window.stayTestCalls);
      assert.equal(updatedCalls[4].roomId, 'other-room');
      assert.notEqual(updatedCalls[3].key, updatedCalls[4].key, 'Changing the room needs a new key');
    }
    if (type === 'check-out') {
      assert.equal(calls[0].time, calls[1].time);
      assert.equal(calls[2].time, calls[3].time);
      const input = page.locator('input[type="time"]');
      const updatedTime = (await input.inputValue()) === '10:10' ? '11:10' : '10:10';
      await input.fill(updatedTime);
      await button.click();
      await page.waitForFunction(() => window.stayTestCalls.length === 5);
      const updatedCalls = await page.evaluate(() => window.stayTestCalls);
      assert.notEqual(updatedCalls[3].key, updatedCalls[4].key, 'Changing the checkout time needs a new key');
      assert.notEqual(updatedCalls[3].time, updatedCalls[4].time);
    }
  }
  if (useMock) {
    for (const [index, failure] of ['mock', 'bad-request', 'full'].entries()) {
      await page.evaluate((value) => window.renderBookingTest(false, value), failure);
      await page.waitForFunction(() => document.querySelector('input[placeholder="Nguyễn Văn A"]')?.value === '');
      await page.getByPlaceholder('Nguyễn Văn A').fill('Guest');
      await page.getByPlaceholder('0901234567').fill('0901234567');
      await page.getByRole('button', { name: 'Tạo đặt phòng' }).click();
      await page.getByText('booking rejected').waitFor();
      assert.equal(await page.getByPlaceholder('Nguyễn Văn A').isEnabled(), true, `${failure} must unlock the form`);
      await page.getByRole('button', { name: 'Hủy', exact: true }).click();
      assert.equal(await page.evaluate(() => window.bookingClosed), index + 1, `${failure} must be closable`);
    }
    console.log('PASS: mock, HTTP 400 and room-unavailable 409 unlock the form.');
    for (const failure of ['network', 'server', 'conflict-no-code', 'partial']) {
      await page.evaluate((value) => window.renderBookingTest(false, value), failure);
      await page.waitForFunction(() => document.querySelector('input[placeholder="Nguyễn Văn A"]')?.value === '');
      await page.getByPlaceholder('Nguyễn Văn A').fill('Guest');
      await page.getByPlaceholder('0901234567').fill('0901234567');
      if (failure === 'partial') {
        await page.getByRole('button', { name: '1 phòng' }).click();
        await page.getByRole('option', { name: '2 phòng' }).click();
      }
      await page.getByRole('button', { name: 'Tạo đặt phòng' }).click();
      await page.getByText('booking rejected').waitFor();
      assert.equal(await page.getByPlaceholder('Nguyễn Văn A').isDisabled(), true);
      if (failure !== 'partial') {
        await page.getByRole('button', { name: 'Tạo đặt phòng' }).click();
        await page.waitForFunction(() => window.bookingCalls.length === 2);
        const keys = await page.evaluate(() => window.bookingCalls);
        assert.equal(keys[0], keys[1], 'An uncertain retry must use the original key');
      }
      await page.getByRole('button', { name: 'Hủy', exact: true }).click();
      const warning = page.getByRole('dialog', { name: 'Đóng khi đặt phòng chưa hoàn tất?' });
      await expect(warning).toContainText(failure === 'partial' ? 'Đã tạo 1/2 đơn' : 'chưa xác định kết quả');
      await warning.getByRole('button', { name: 'Đóng và kiểm tra đơn' }).click();
    }
    console.log('PASS: partial and uncertain bookings require confirmation before closing.');
  }
  if (useMock) console.log('PASS: check-in and check-out preserve retry keys and use a new key for another reservation.');
} finally {
  await browser.close();
  await server.close();
}
