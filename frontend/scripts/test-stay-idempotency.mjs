import assert from 'node:assert/strict';
import fs from 'node:fs';
import { chromium, expect } from '@playwright/test';
import { createServer } from 'vite';

// Test the mounted production modals while replacing only the API boundary.
process.env.VITE_USE_MOCK ??= 'true';
const useMock = process.env.VITE_USE_MOCK !== 'false';
const moneyOracles = JSON.parse(
  fs.readFileSync(new URL('../../e2e-tests/qa/oracles/money_oracles.json', import.meta.url), 'utf8'),
);
const UUID_V4_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

function oracleToInterimBalance(oracleId, reservationId, overrides = {}) {
  const entry = moneyOracles.invoices.find((item) => item.id === oracleId);
  assert.ok(entry, `Oracle ${oracleId} must exist in money_oracles.json`);
  const e = entry.expected;
  return {
    reservationId,
    asOf: '2026-12-21T07:00:00Z',
    roomCharge: e.roomCharge,
    holidaySurcharge: e.holiday,
    earlyCheckInSurcharge: e.early,
    lateCheckOutSurcharge: e.late,
    extraAdultSurcharge: e.extraAdult,
    extraChildSurcharge: e.extraChild,
    discount: e.discount,
    serviceFeeBase: e.serviceFeeBase,
    serviceFee: e.serviceFee,
    extraServicesTotal: e.services,
    taxableAmount: e.taxable,
    vatAmount: e.vat,
    totalAmount: e.total,
    depositPaid: e.depositPaid,
    amountDue: e.amountDue,
    ...overrides,
  };
}

function formatVnd(amount) {
  return `${new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 0 }).format(amount)} đ`;
}

const server = await createServer({ server: { host: '127.0.0.1', port: 0, strictPort: true } });
await server.listen();
const address = server.httpServer.address();
const browser = await chromium.launch();
const appUrl = `http://127.0.0.1:${address.port}`;

async function verifyFrontDesk() {
  const page = await browser.newPage({ viewport: { width: 360, height: 800 } });
  await page.addInitScript(() => {
    localStorage.setItem('token', 'test-token');
    localStorage.setItem('currentUser', JSON.stringify({ id: 'receptionist', username: 'letan01', fullName: 'Lễ tân', role: 'RECEPTIONIST', isActive: true }));
  });
  const date = '2026-12-20';
  const common = { bookingType: 'NIGHTLY', roomTypeId: 'standard', roomTypeName: 'Standard', guestPhone: '0901234567', checkInDate: date, checkOutDate: '2026-12-21', status: 'CONFIRMED' };
  const rejectedRetries = [
    { id: 'reassigned', reservationCode: 'A-03', status: 'CONFIRMED', code: 'INVALID_OPERATION_STATE', message: 'Đơn đã được gán phòng khác.' },
    { id: 'no-show', reservationCode: 'A-04', status: 'NO_SHOW', code: 'ILLEGAL_STATE_TRANSITION', message: 'Đơn đã chuyển sang no-show.' },
  ];
  const reservations = [
    { ...common, id: 'arrival', reservationCode: 'A-01', guestName: 'Khách chưa gán phòng' },
    { ...common, id: 'assigned', reservationCode: 'A-02', guestName: 'Khách đã gán phòng', roomId: 'held', roomNumber: '103' },
    ...rejectedRetries.map(({ id, reservationCode }) => ({
      ...common, id, reservationCode, guestName: 'Khách thử lại check-in', roomId: 'held', roomNumber: '103',
    })),
  ];
  const rooms = [
    { id: 'first', roomNumber: '101', roomTypeId: 'standard', status: 'AVAILABLE' },
    { id: 'cleaning', roomNumber: '102', roomTypeId: 'standard', status: 'CLEANING' },
    { id: 'held', roomNumber: '103', roomTypeId: 'standard', status: 'RESERVED' },
    { id: 'second', roomNumber: '104', roomTypeId: 'standard', status: 'AVAILABLE' },
    { id: 'suite', roomNumber: '301', roomTypeId: 'suite', status: 'AVAILABLE' },
  ];
  const calls = [];
  const committedKeys = new Map();
  let balance = { roomCharge: 3000000, amountDue: 2100000 };
  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request();
    const pathname = new URL(request.url()).pathname;
    const headers = {
      'access-control-allow-origin': '*',
      'access-control-allow-headers': 'authorization,content-type,idempotency-key',
      'access-control-allow-methods': 'GET,POST,OPTIONS',
    };
    const reply = (json, status = 200) => route.fulfill({ status, headers, json });
    if (request.method() === 'OPTIONS') return route.fulfill({ status: 204, headers });
    if (pathname.endsWith('/service-catalog')) return reply({}, 503);
    if (pathname.endsWith('/rooms')) return reply(rooms);
    if (pathname.endsWith('/room-types')) return reply([
      { id: 'standard', name: 'Standard', baseNightlyRate: 600000, maxCapacity: 2 },
      { id: 'suite', name: 'Suite', baseNightlyRate: 1800000, maxCapacity: 2 },
    ]);
    if (pathname.endsWith('/reservations')) return reply(reservations);
    if (pathname.endsWith('/interim-balance')) return reply(balance);
    assert.match(pathname, /\/reservations\/[^/]+\/check-in$/);
    const reservation = reservations.find(({ id }) => pathname.includes(`/${id}/`));
    assert.ok(reservation);
    const { roomId } = request.postDataJSON();
    const room = rooms.find(({ id }) => id === roomId);
    const key = request.headers()['idempotency-key'];
    const firstAttempt = !calls.some(({ reservationId }) => reservationId === reservation.id);
    calls.push({ reservationId: reservation.id, roomId, key });
    const rejected = rejectedRetries.find(({ id }) => id === reservation.id);
    if (rejected) {
      if (firstAttempt) return route.abort('failed');
      if (rejected.id === 'no-show' && calls.filter(({ reservationId }) => reservationId === rejected.id).length === 2) {
        return reply({ code: 'CONCURRENT_CONFLICT', message: 'Yêu cầu đang được xử lý.' }, 409);
      }
      reservation.status = rejected.status;
      if (rejected.id === 'reassigned') Object.assign(reservation, { roomId: 'first', roomNumber: '101' });
      return reply({ code: rejected.code, message: rejected.message }, 409);
    }
    if (reservation.id === 'arrival' && firstAttempt) {
      room.status = 'OCCUPIED';
      return reply({ code: 'CONCURRENT_CONFLICT', message: 'Phòng vừa được khách khác nhận.' }, 409);
    }
    if (reservation.id === 'assigned' && firstAttempt) {
      return reply({ code: 'CONCURRENT_CONFLICT', message: 'Phòng đã gán vừa thay đổi trạng thái.' }, 409);
    }
    if (committedKeys.has(reservation.id)) {
      return committedKeys.get(reservation.id) === key
        ? reply(reservation)
        : reply({ code: 'INVALID_OPERATION_STATE', message: 'Đơn đã được nhận phòng.' }, 409);
    }
    Object.assign(reservation, { status: 'CHECKED_IN', roomId, roomNumber: room.roomNumber });
    room.status = 'OCCUPIED';
    committedKeys.set(reservation.id, key);
    if (reservation.id === 'arrival') return route.abort('failed');
    return reply(reservation);
  });

  await page.goto(`${appUrl}/front-desk?date=${date}`);
  const arrival = page.getByRole('row').filter({ hasText: 'A-01' });
  await arrival.getByRole('button', { name: 'Check-in' }).click();
  const dialog = page.getByRole('dialog', { name: /Xác nhận Nhận Phòng/ });
  const confirm = dialog.getByRole('button', { name: 'Xác nhận Check-in' });
  await expect(confirm).toBeDisabled();
  await expect(dialog.getByRole('radio')).toHaveCount(2);
  await expect(dialog.getByText(/phụ thu nhận sớm/)).toBeVisible();
  await dialog.getByRole('radio', { name: 'Phòng 101' }).check();
  await confirm.click();
  await expect(dialog.getByRole('alert')).toHaveText('Phòng vừa được khách khác nhận.');
  await expect(dialog.getByRole('radio', { name: 'Phòng 101' })).toHaveCount(0);
  await expect(confirm).toBeDisabled();
  await dialog.getByRole('radio', { name: 'Phòng 104' }).check();
  await confirm.click();
  await expect(dialog.getByRole('alert')).toContainText('Không kết nối được máy chủ');
  await dialog.getByRole('button', { name: 'Hủy bỏ' }).click();
  await expect(dialog).toBeHidden();
  await page.reload();
  await arrival.getByRole('button', { name: 'Kiểm tra kết quả check-in' }).click();
  await expect(dialog.getByText(/Yêu cầu nhận phòng 104 chưa có kết quả/)).toBeVisible();
  await expect(dialog.getByRole('radio')).toHaveCount(0);
  await expect(confirm).toBeEnabled();
  await confirm.click();
  await expect(dialog).toBeHidden();
  await expect(arrival).toHaveCount(0);
  assert.deepEqual(calls.map(({ roomId }) => roomId), ['first', 'second', 'second']);
  assert.notEqual(calls[0].key, calls[1].key);
  assert.equal(calls[1].key, calls[2].key);
  assert.equal(await page.evaluate(() => sessionStorage.getItem('hms.pendingCheckIns.v1.receptionist')), null);

  await page.getByRole('row').filter({ hasText: 'A-02' }).getByRole('button', { name: 'Check-in' }).click();
  await expect(dialog.getByRole('radio')).toHaveCount(0);
  await expect(dialog).toHaveAccessibleName('Xác nhận Nhận Phòng 103');
  const roomsReloaded = page.waitForResponse((response) => new URL(response.url()).pathname === '/api/rooms');
  const reservationsReloaded = page.waitForResponse((response) => new URL(response.url()).pathname === '/api/reservations');
  await confirm.click();
  await expect(dialog.getByRole('alert')).toHaveText('Phòng đã gán vừa thay đổi trạng thái.');
  await Promise.all([roomsReloaded, reservationsReloaded]);
  await confirm.click();
  await expect(dialog).toBeHidden();
  assert.deepEqual(calls.slice(3).map(({ roomId }) => roomId), ['held', 'held']);

  for (const rejected of rejectedRetries) {
    const row = page.getByRole('row').filter({ hasText: rejected.reservationCode });
    await row.getByRole('button', { name: 'Check-in', exact: true }).click();
    await confirm.click();
    await expect(dialog.getByRole('status')).toContainText('chưa có kết quả xác nhận');
    if (rejected.id === 'no-show') {
      await confirm.click();
      await expect(dialog.getByRole('alert')).toHaveText('Yêu cầu đang được xử lý.');
      await expect(dialog.getByRole('status')).toContainText('chưa có kết quả xác nhận');
    }
    const refreshed = page.waitForResponse((response) => new URL(response.url()).pathname === '/api/reservations');
    await confirm.click();
    await expect(dialog).toBeHidden();
    await refreshed;
    await expect(page.getByText(rejected.message, { exact: true })).toBeVisible();
    if (rejected.status === 'CONFIRMED') await expect(row).toContainText('101');
    else await expect(row).toHaveCount(0);
    assert.equal(await page.evaluate(() => sessionStorage.getItem('hms.pendingCheckIns.v1.receptionist')), null);
    const retries = calls.filter(({ reservationId }) => reservationId === rejected.id);
    assert.deepEqual(retries, Array.from({ length: rejected.id === 'no-show' ? 3 : 2 }, () => retries[0]));
  }

  await page.goto(`${appUrl}/front-desk?tab=CHECK_OUT&date=2026-12-21`);
  const balanceButton = page.getByRole('row').filter({ hasText: 'A-01' }).getByRole('button', { name: 'Số dư tạm' });
  const balanceDialog = page.getByRole('dialog', { name: /Số dư tạm tính/ });
  await balanceButton.click();
  await expect(balanceDialog.getByRole('status')).toHaveText(/chưa cung cấp đủ dữ liệu/);
  await balanceDialog.getByRole('button', { name: 'Đóng', exact: true }).last().click();
  balance = {
    reservationId: 'arrival',
    asOf: '2026-12-21T05:00:00Z',
    roomCharge: 450000,
    holidaySurcharge: 0,
    earlyCheckInSurcharge: 0,
    lateCheckOutSurcharge: 0,
    extraAdultSurcharge: 0,
    extraChildSurcharge: 0,
    discount: 0,
    serviceFeeBase: 450000,
    serviceFee: 0,
    extraServicesTotal: 0,
    taxableAmount: 450000,
    vatAmount: 0,
    totalAmount: 450000,
    depositPaid: 600000,
    amountDue: -150000,
  };
  await balanceButton.click();
  await expect(balanceDialog.getByText('Hoàn lại khách: 150.000 đ')).toBeVisible();
  await expect(balanceDialog.locator('[data-breakdown-row="amountDue"]')).toContainText('-150.000 đ');
  await page.close();
  console.log('PASS: front-desk check-in and interim balance against the real API contract.');
}

async function runCheckOutScenario(name, config) {
  const page = await browser.newPage({ viewport: { width: 1280, height: 900 } });
  await page.addInitScript(() => {
    if (!localStorage.getItem('token')) {
      localStorage.setItem('token', 'test-token');
    }
    if (!localStorage.getItem('currentUser')) {
      localStorage.setItem('currentUser', JSON.stringify({
        id: 'receptionist', username: 'letan01', fullName: 'Lễ tân', role: 'RECEPTIONIST', isActive: true,
      }));
    }
  });

  const date = config.date ?? '2026-12-21';
  const reservation = {
    id: config.reservationId,
    reservationCode: config.reservationCode,
    bookingType: 'NIGHTLY',
    roomTypeId: 'deluxe',
    roomTypeName: 'Deluxe',
    roomId: 'room-201',
    roomNumber: '201',
    guestName: 'Nguyễn Văn A',
    guestPhone: '0901234567',
    checkInDate: '2026-12-18',
    checkOutDate: date,
    status: 'CHECKED_IN',
  };
  const allReservations = [
    reservation,
    ...(config.extraReservations ?? []).map((extra) => ({
      bookingType: 'NIGHTLY',
      roomTypeId: 'deluxe',
      roomTypeName: 'Deluxe',
      guestName: 'Khách khác',
      guestPhone: '0909876543',
      checkInDate: '2026-12-18',
      checkOutDate: date,
      status: 'CHECKED_IN',
      ...extra,
    })),
  ];
  const requests = {
    reservationsGet: 0,
    interimBalance: [],
    checkOut: [],
  };

  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request();
    const pathname = new URL(request.url()).pathname;
    const headers = {
      'access-control-allow-origin': '*',
      'access-control-allow-headers': 'authorization,content-type,idempotency-key',
      'access-control-allow-methods': 'GET,POST,OPTIONS',
    };
    const reply = (json, status = 200) => route.fulfill({ status, headers, json });
    if (request.method() === 'OPTIONS') return route.fulfill({ status: 204, headers });
    if (pathname.endsWith('/auth/login') && request.method() === 'POST') {
      return reply({
        token: 'test-token-relogin',
        user: {
          id: 'receptionist',
          username: 'letan01',
          fullName: 'Lễ tân',
          role: 'RECEPTIONIST',
          isActive: true,
        },
      });
    }
    if (pathname.endsWith('/service-catalog')) return reply([]);
    if (pathname.endsWith('/rooms')) return reply([{ id: 'room-201', roomNumber: '201', roomTypeId: 'deluxe', status: 'OCCUPIED' }]);
    if (pathname.endsWith('/room-types')) return reply([{ id: 'deluxe', name: 'Deluxe', baseNightlyRate: 1000000, maxCapacity: 3 }]);
    if (pathname.endsWith('/cleaning-tasks')) return reply([]);
    if (pathname.endsWith('/invoices')) return reply([]);
    if (pathname.endsWith('/reservations')) {
      requests.reservationsGet += 1;
      return reply(allReservations);
    }
    const interimMatch = pathname.match(/\/reservations\/([^/]+)\/interim-balance$/);
    if (interimMatch) {
      const targetId = interimMatch[1];
      const attempt = requests.interimBalance.filter((item) => item.reservationId === targetId).length + 1;
      requests.interimBalance.push({ reservationId: targetId, pathname, method: request.method(), attempt });
      const res = await config.onInterimBalance(attempt, targetId);
      return reply(res.json, res.status ?? 200);
    }
    if (pathname.endsWith(`/reservations/${config.reservationId}/check-out`)) {
      const attempt = requests.checkOut.length + 1;
      const rawBody = request.postData() ?? '';
      const body = request.postDataJSON();
      const key = request.headers()['idempotency-key'];
      requests.checkOut.push({ pathname, method: request.method(), key, body, rawBody, attempt });
      const res = await config.onCheckOut(attempt, { key, body, rawBody });
      if (res.delayMs) {
        await new Promise((resolve) => setTimeout(resolve, res.delayMs));
      }
      if (res.applied) {
        // Máy chủ đã check-out xong (phản hồi có thể bị mất trên đường về, CO-22).
        reservation.status = 'CHECKED_OUT';
      }
      if (res.abort) {
        // Giả lập mất kết nối giữa chừng: trình duyệt không nhận được phản hồi.
        return route.abort('failed').catch(() => {});
      }
      return reply(res.json, res.status ?? 200).catch(() => {});
    }
    return reply({}, 404);
  });

  const openCheckOutModal = async (code = config.reservationCode, roomNumber = '201') => {
    const targetRow = page.getByRole('row').filter({ hasText: code });
    await targetRow.getByRole('button', { name: 'Check-out' }).click();
    const targetDialog = page.getByRole('dialog', { name: new RegExp(`Trả Phòng ${roomNumber}`) });
    await expect(targetDialog).toBeVisible();
    return targetDialog;
  };

  await page.goto(`${appUrl}/front-desk?tab=CHECK_OUT&date=${date}`);
  const dialog = await openCheckOutModal(config.reservationCode, '201');

  await config.verify({ page, dialog, requests, openCheckOutModal });
  await page.close();
  console.log(`PASS: ${name}`);
}

async function verifyCheckOutRealApi() {
  // FE07-01 (oracle A: amountDue > 0)
  const oracleA = oracleToInterimBalance('A', 'res-a');
  await runCheckOutScenario('FE07-01 (Oracle A: thu thêm)', {
    reservationId: 'res-a',
    reservationCode: 'FE07-A',
    onInterimBalance: () => ({ status: 200, json: oracleA }),
    onCheckOut: () => ({
      status: 200,
      json: {
        reservationCode: 'FE07-A',
        status: 'CHECKED_OUT',
        invoiceId: 'inv-fe07-a',
        invoiceNumber: 'INV-202612-A',
        totalAmount: oracleA.totalAmount,
        amountDue: oracleA.amountDue,
        roomStatus: 'CLEANING',
      },
    }),
    verify: async ({ dialog, requests }) => {
      await expect(dialog.locator('[data-breakdown-row="roomCharge"]')).toContainText(formatVnd(oracleA.roomCharge));
      await expect(dialog.locator('[data-breakdown-row="holidaySurcharge"]')).toContainText(formatVnd(oracleA.holidaySurcharge));
      await expect(dialog.locator('[data-breakdown-row="earlyCheckInSurcharge"]')).toContainText(formatVnd(oracleA.earlyCheckInSurcharge));
      await expect(dialog.locator('[data-breakdown-row="lateCheckOutSurcharge"]')).toContainText(formatVnd(oracleA.lateCheckOutSurcharge));
      await expect(dialog.locator('[data-breakdown-row="extraAdultSurcharge"]')).toContainText(formatVnd(oracleA.extraAdultSurcharge));
      await expect(dialog.locator('[data-breakdown-row="extraChildSurcharge"]')).toContainText(formatVnd(oracleA.extraChildSurcharge));
      await expect(dialog.locator('[data-breakdown-row="discount"]')).toContainText(`- ${formatVnd(oracleA.discount)}`);
      await expect(dialog.locator('[data-breakdown-row="serviceFeeBase"]')).toContainText(formatVnd(oracleA.serviceFeeBase));
      await expect(dialog.locator('[data-breakdown-row="serviceFee"]')).toContainText(formatVnd(oracleA.serviceFee));
      await expect(dialog.locator('[data-breakdown-row="extraServicesTotal"]')).toContainText(formatVnd(oracleA.extraServicesTotal));
      await expect(dialog.locator('[data-breakdown-row="taxableAmount"]')).toContainText(formatVnd(oracleA.taxableAmount));
      await expect(dialog.locator('[data-breakdown-row="vatAmount"]')).toContainText(formatVnd(oracleA.vatAmount));
      await expect(dialog.locator('[data-breakdown-row="totalAmount"]')).toContainText(formatVnd(oracleA.totalAmount));
      await expect(dialog.locator('[data-breakdown-row="depositPaid"]')).toContainText(formatVnd(oracleA.depositPaid));
      await expect(dialog.locator('[data-breakdown-row="amountDue"]')).toContainText(formatVnd(oracleA.amountDue));
      await expect(dialog.getByText('Thu thêm của khách: 3.247.000 đ')).toBeVisible();

      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      const successDialog = dialog.page().getByRole('dialog', { name: /Check-out thành công/ });
      await expect(successDialog).toBeVisible();
      await expect(successDialog).toContainText('INV-202612-A');
      const invoiceLink = successDialog.getByRole('link', { name: 'Xem hóa đơn' });
      await expect(invoiceLink).toHaveAttribute('href', '/billing/inv-fe07-a');

      assert.equal(requests.checkOut.length, 1);
      assert.match(requests.checkOut[0].key, UUID_V4_RE);
      assert.deepEqual(requests.checkOut[0].body, { paymentAmount: 3247000 });
    },
  });

  // FE07-02 (oracle B: amountDue = 0)
  const oracleB = oracleToInterimBalance('B', 'res-b');
  await runCheckOutScenario('FE07-02 (Oracle B: không phát sinh thanh toán)', {
    reservationId: 'res-b',
    reservationCode: 'FE07-B',
    onInterimBalance: () => ({ status: 200, json: oracleB }),
    onCheckOut: () => ({
      status: 200,
      json: {
        reservationCode: 'FE07-B',
        status: 'CHECKED_OUT',
        invoiceId: 'inv-fe07-b',
        invoiceNumber: 'INV-202612-B',
        totalAmount: oracleB.totalAmount,
        amountDue: oracleB.amountDue,
        roomStatus: 'CLEANING',
      },
    }),
    verify: async ({ dialog, requests }) => {
      await expect(dialog.getByText('Không phát sinh thanh toán')).toBeVisible();
      await dialog.getByRole('button', { name: 'Check-out', exact: true }).click();
      await expect(dialog.page().getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
      assert.equal(requests.checkOut.length, 1);
      assert.match(requests.checkOut[0].key, UUID_V4_RE);
      assert.equal('paymentAmount' in (requests.checkOut[0].body ?? {}), false);
    },
  });

  // FE07-03 (oracle C: amountDue < 0)
  const oracleC = oracleToInterimBalance('C', 'res-c');
  await runCheckOutScenario('FE07-03 (Oracle C: hoàn lại khách)', {
    reservationId: 'res-c',
    reservationCode: 'FE07-C',
    onInterimBalance: () => ({ status: 200, json: oracleC }),
    onCheckOut: () => ({
      status: 200,
      json: {
        reservationCode: 'FE07-C',
        status: 'CHECKED_OUT',
        invoiceId: 'inv-fe07-c',
        invoiceNumber: 'INV-202612-C',
        totalAmount: oracleC.totalAmount,
        amountDue: oracleC.amountDue,
        roomStatus: 'CLEANING',
      },
    }),
    verify: async ({ dialog, requests }) => {
      await expect(dialog.getByText('Hoàn lại khách: 300.000 đ')).toBeVisible();
      await dialog.getByRole('button', { name: 'Hoàn 300.000 đ và check-out' }).click();
      await expect(dialog.page().getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
      assert.equal(requests.checkOut.length, 1);
      assert.match(requests.checkOut[0].key, UUID_V4_RE);
      assert.equal('paymentAmount' in (requests.checkOut[0].body ?? {}), false);
    },
  });

  // FE07-04 (502 -> 200 retry same key, no interim-balance refetch)
  await runCheckOutScenario('FE07-04 (502 -> Thử lại cùng khóa & body)', {
    reservationId: 'res-502',
    reservationCode: 'FE07-502',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-502') }),
    onCheckOut: (attempt) => (attempt === 1
      ? { status: 502, json: { code: 'PAYMENT_GATEWAY_ERROR', message: 'Cổng thanh toán từ chối giao dịch.' } }
      : {
        status: 200,
        json: {
          reservationCode: 'FE07-502',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-502',
          invoiceNumber: 'INV-202612-502',
          totalAmount: oracleA.totalAmount,
          amountDue: oracleA.amountDue,
          roomStatus: 'CLEANING',
        },
      }),
    verify: async ({ dialog, requests }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('alert')).toContainText('Cổng thanh toán từ chối giao dịch.');
      const retryBtn = dialog.getByRole('button', { name: 'Thử lại' });
      await expect(retryBtn).toBeVisible();
      await retryBtn.click();
      await expect(dialog.page().getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.equal(requests.interimBalance.length, 1, 'interim-balance must only be called once on 502 retry');
      assert.equal(requests.checkOut.length, 2);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.deepEqual(requests.checkOut[0].body, requests.checkOut[1].body);
    },
  });

  // FE07-10 (review FE07-F01): lỗi mạng -> mất mạng rồi có lại -> "Thử lại" vẫn cùng khóa, cùng body,
  // không tự tải lại interim-balance khi mạng có lại (BR-90, BR-91).
  await runCheckOutScenario('FE07-10 (mất mạng rồi có lại -> Thử lại vẫn cùng khóa & body)', {
    reservationId: 'res-offline',
    reservationCode: 'FE07-OFFLINE',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-offline') }),
    onCheckOut: (attempt) => (attempt === 1
      ? { abort: true }
      : {
        status: 200,
        json: {
          reservationCode: 'FE07-OFFLINE',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-offline',
          invoiceNumber: 'INV-202612-OFF',
          totalAmount: oracleA.totalAmount,
          amountDue: oracleA.amountDue,
          roomStatus: 'CLEANING',
        },
      }),
    verify: async ({ page, dialog, requests }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      const retryBtn = dialog.getByRole('button', { name: 'Thử lại' });
      await expect(retryBtn).toBeVisible();

      // Mạng rớt rồi có lại: TanStack phát sự kiện online, query số dư không được tự tải lại.
      await page.context().setOffline(true);
      await page.waitForTimeout(200);
      await page.context().setOffline(false);
      await page.evaluate(() => window.dispatchEvent(new Event('online')));
      await page.waitForTimeout(500);

      assert.equal(requests.interimBalance.length, 1, 'interim-balance must not refetch on reconnect while a retry is pending');
      await retryBtn.click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.equal(requests.interimBalance.length, 1, 'interim-balance must only be called once');
      assert.equal(requests.checkOut.length, 2);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key, 'retry after reconnect must reuse the same Idempotency-Key');
      assert.deepEqual(requests.checkOut[0].body, requests.checkOut[1].body);
      assert.deepEqual(requests.checkOut[1].body, { paymentAmount: oracleA.amountDue });
    },
  });

  // FE07-05 (504 -> 200 retry same key, no interim-balance refetch)
  await runCheckOutScenario('FE07-05 (504 -> Thử lại cùng khóa & body)', {
    reservationId: 'res-504',
    reservationCode: 'FE07-504',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-504') }),
    onCheckOut: (attempt) => (attempt === 1
      ? { status: 504, json: { code: 'PAYMENT_GATEWAY_TIMEOUT', message: 'Cổng thanh toán hết thời gian chờ.' } }
      : {
        status: 200,
        json: {
          reservationCode: 'FE07-504',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-504',
          invoiceNumber: 'INV-202612-504',
          totalAmount: oracleA.totalAmount,
          amountDue: oracleA.amountDue,
          roomStatus: 'CLEANING',
        },
      }),
    verify: async ({ dialog, requests }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('alert')).toContainText('Cổng thanh toán hết thời gian chờ.');
      const retryBtn = dialog.getByRole('button', { name: 'Thử lại' });
      await expect(retryBtn).toBeVisible();
      await retryBtn.click();
      await expect(dialog.page().getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.equal(requests.interimBalance.length, 1, 'interim-balance must only be called once on 504 retry');
      assert.equal(requests.checkOut.length, 2);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.deepEqual(requests.checkOut[0].body, requests.checkOut[1].body);
    },
  });

  // FE07-06 (422 -> refetch interim-balance -> new key & new paymentAmount only after user re-confirms)
  const oracleAUpdated = oracleToInterimBalance('A', 'res-422', {
    extraServicesTotal: 250000,
    taxableAmount: 3820000,
    vatAmount: 382000,
    totalAmount: 4202000,
    amountDue: 3302000,
  });
  await runCheckOutScenario('FE07-06 (422 -> tải lại số dư & sinh khóa mới)', {
    reservationId: 'res-422',
    reservationCode: 'FE07-422',
    onInterimBalance: (attempt) => ({
      status: 200,
      json: attempt === 1 ? oracleToInterimBalance('A', 'res-422') : oracleAUpdated,
    }),
    onCheckOut: (attempt) => (attempt === 1
      ? { status: 422, json: { code: 'INVALID_PAYMENT_AMOUNT', message: 'Số tiền không khớp số dư hiện tại.' } }
      : {
        status: 200,
        json: {
          reservationCode: 'FE07-422',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-422',
          invoiceNumber: 'INV-202612-422',
          totalAmount: oracleAUpdated.totalAmount,
          amountDue: oracleAUpdated.amountDue,
          roomStatus: 'CLEANING',
        },
      }),
    verify: async ({ dialog, requests }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('alert')).toContainText('Số tiền không khớp số dư hiện tại.');
      await expect(dialog.getByText('Thu thêm của khách: 3.302.000 đ')).toBeVisible();
      assert.equal(requests.interimBalance.length, 2);
      assert.equal(requests.checkOut.length, 1, 'Must wait for user confirmation before re-submitting after 422');

      await dialog.getByRole('button', { name: 'Thu 3.302.000 đ và check-out' }).click();
      await expect(dialog.page().getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
      assert.equal(requests.checkOut.length, 2);
      assert.notEqual(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.deepEqual(requests.checkOut[1].body, { paymentAmount: 3302000 });
    },
  });

  // FE07-07 (409 on check-out -> show message, close modal, refresh front-desk list)
  await runCheckOutScenario('FE07-07 (409 -> hiện thông báo, đóng modal, tải lại bàn lễ tân)', {
    reservationId: 'res-409',
    reservationCode: 'FE07-409',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-409') }),
    onCheckOut: () => ({
      status: 409,
      json: { code: 'INVALID_OPERATION_STATE', message: 'Đơn đã check-out hoặc đang có giao dịch khác.' },
    }),
    verify: async ({ page, dialog, requests }) => {
      const getCountBefore = requests.reservationsGet;
      const reloadPromise = page.waitForResponse((response) => new URL(response.url()).pathname === '/api/reservations');
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog).toBeHidden();
      await expect(page.getByText('Đơn đã check-out hoặc đang có giao dịch khác.')).toBeVisible();
      await reloadPromise;
      assert.ok(requests.reservationsGet > getCountBefore, 'Front desk reservations must be reloaded after 409');
    },
  });

  // FE07-08 (double-click guard: 1s slow check-out, 3 rapid clicks -> only 1 POST)
  await runCheckOutScenario('FE07-08 (chống bấm đúp khi check-out chậm 1 giây)', {
    reservationId: 'res-slow',
    reservationCode: 'FE07-SLOW',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-slow') }),
    onCheckOut: () => ({
      status: 200,
      delayMs: 1000,
      json: {
        reservationCode: 'FE07-SLOW',
        status: 'CHECKED_OUT',
        invoiceId: 'inv-fe07-slow',
        invoiceNumber: 'INV-202612-SLOW',
        totalAmount: oracleA.totalAmount,
        amountDue: oracleA.amountDue,
        roomStatus: 'CLEANING',
      },
    }),
    verify: async ({ dialog, requests }) => {
      const btn = dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' });
      await btn.click();
      await btn.click({ force: true }).catch(() => {});
      await btn.click({ force: true }).catch(() => {});
      await expect(dialog.page().getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible({ timeout: 5000 });
      assert.equal(requests.checkOut.length, 1, 'Only 1 check-out POST must be sent across 3 rapid clicks');
    },
  });

  // FE07-09 (409 on interim-balance -> show message, check-out button disabled)
  await runCheckOutScenario('FE07-09 (interim-balance 409 -> hiện thông báo, nút check-out vô hiệu)', {
    reservationId: 'res-ib409',
    reservationCode: 'FE07-IB409',
    onInterimBalance: () => ({
      status: 409,
      json: { code: 'INVALID_OPERATION_STATE', message: 'Đơn không ở trạng thái CHECKED_IN.' },
    }),
    onCheckOut: () => ({ status: 500, json: { message: 'Should not be called' } }),
    verify: async ({ dialog, requests }) => {
      await expect(dialog.getByRole('alert')).toContainText('Đơn không ở trạng thái CHECKED_IN.');
      await expect(dialog.getByRole('button', { name: 'Check-out' })).toBeDisabled();
      assert.equal(requests.checkOut.length, 0);
    },
  });

  // FE07-11 (PR33-R1, 5xx -> đóng modal -> mở lại cùng đơn vẫn giữ key/body; đơn khác không có thông báo)
  await runCheckOutScenario('FE07-11 (R1: 502 -> đóng/mở lại modal vẫn giữ key & body; đơn khác sạch)', {
    reservationId: 'res-r1-502',
    reservationCode: 'FE07-R1A',
    extraReservations: [
      { id: 'res-r1-other', reservationCode: 'FE07-R1B', roomId: 'room-202', roomNumber: '202' },
    ],
    onInterimBalance: (_attempt, targetId) => ({
      status: 200,
      json: oracleToInterimBalance('A', targetId),
    }),
    onCheckOut: (attempt) => (attempt === 1
      ? { status: 502, json: { code: 'PAYMENT_GATEWAY_ERROR', message: 'Cổng thanh toán từ chối giao dịch.' } }
      : {
        status: 200,
        json: {
          reservationCode: 'FE07-R1A',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-r1a',
          invoiceNumber: 'INV-202612-R1A',
          totalAmount: oracleA.totalAmount,
          amountDue: oracleA.amountDue,
          roomStatus: 'CLEANING',
        },
      }),
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('alert')).toContainText('Cổng thanh toán từ chối giao dịch.');
      await dialog.getByRole('button', { name: 'Hủy' }).click();
      await expect(dialog).toBeHidden();

      const reopened = await openCheckOutModal('FE07-R1A', '201');
      await expect(reopened).toContainText('chưa có kết quả xác nhận');
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      const successDialog = page.getByRole('dialog', { name: /Check-out thành công/ });
      await expect(successDialog).toBeVisible();
      assert.equal(requests.checkOut.length, 2);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.deepEqual(requests.checkOut[0].body, requests.checkOut[1].body);

      await successDialog.getByRole('button', { name: 'Đóng', exact: true }).click();
      await expect(successDialog).toBeHidden();

      const otherDialog = await openCheckOutModal('FE07-R1B', '202');
      await expect(otherDialog.getByText(/chưa có kết quả xác nhận/)).toHaveCount(0);
    },
  });

  // FE07-12 (PR33-R1, lỗi mạng -> đóng/mở lại khi interim-balance đổi sang 3.302.000 -> vẫn gửi body 3.247.000 & cùng key)
  await runCheckOutScenario('FE07-12 (R1: lỗi mạng + số dư đổi khi mở lại -> vẫn gửi key & body cũ)', {
    reservationId: 'res-r1-net',
    reservationCode: 'FE07-R1NET',
    onInterimBalance: (attempt) => ({
      status: 200,
      json: attempt === 1
        ? oracleToInterimBalance('A', 'res-r1-net')
        : oracleToInterimBalance('A', 'res-r1-net', {
          extraServicesTotal: 250000,
          taxableAmount: 3820000,
          vatAmount: 382000,
          totalAmount: 4202000,
          amountDue: 3302000,
        }),
    }),
    onCheckOut: (attempt) => (attempt === 1
      ? { abort: true }
      : {
        status: 200,
        json: {
          reservationCode: 'FE07-R1NET',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-r1net',
          invoiceNumber: 'INV-202612-R1NET',
          totalAmount: oracleA.totalAmount,
          amountDue: oracleA.amountDue,
          roomStatus: 'CLEANING',
        },
      }),
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
      await dialog.getByRole('button', { name: 'Hủy' }).click();
      await expect(dialog).toBeHidden();

      const reopened = await openCheckOutModal('FE07-R1NET', '201');
      await expect(reopened).toContainText('chưa có kết quả xác nhận');
      await expect(reopened.getByText('Thu thêm của khách: 3.302.000 đ')).toBeVisible();
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.equal(requests.checkOut.length, 2);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.deepEqual(requests.checkOut[1].body, { paymentAmount: 3247000 });
    },
  });

  // FE07-17 (thẩm định PR #33): lần gửi đầu đã thành công ở máy chủ nhưng mất phản hồi. Mở lại modal thì
  // interim-balance trả 409 (đơn đã CHECKED_OUT); "Thử lại" vẫn phải bấm được và nhận lại kết quả cũ cùng key (BR-90).
  await runCheckOutScenario('FE07-17 (mất phản hồi sau khi đã thành công -> số dư 409 -> Thử lại cùng khóa nhận kết quả cũ)', {
    reservationId: 'res-lost-ok',
    reservationCode: 'FE07-LOSTOK',
    onInterimBalance: (attempt) => (attempt === 1
      ? { status: 200, json: oracleToInterimBalance('A', 'res-lost-ok') }
      : {
        status: 409,
        json: { status: 409, code: 'INVALID_OPERATION_STATE', message: 'Chỉ được xem số dư tạm tính khi đơn đang ở trạng thái CHECKED_IN' },
      }),
    onCheckOut: (attempt) => (attempt === 1
      ? { abort: true }
      : {
        status: 200,
        json: {
          reservationCode: 'FE07-LOSTOK',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-lostok',
          invoiceNumber: 'INV-202612-LOSTOK',
          totalAmount: oracleA.totalAmount,
          amountDue: oracleA.amountDue,
          roomStatus: 'CLEANING',
        },
      }),
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
      await dialog.getByRole('button', { name: 'Hủy' }).click();
      await expect(dialog).toBeHidden();

      const reopened = await openCheckOutModal('FE07-LOSTOK', '201');
      await expect(reopened).toContainText('chưa có kết quả xác nhận');
      const retry = reopened.getByRole('button', { name: 'Thử lại' });
      await expect(retry).toBeEnabled();
      await retry.click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.equal(requests.interimBalance.length, 2, 'interim-balance is read again on reopen and returns 409');
      assert.equal(requests.checkOut.length, 2);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.deepEqual(requests.checkOut[1].body, { paymentAmount: oracleA.amountDue });
    },
  });

  // FE07-13 (PR33-R2: 504 -> 409 CONCURRENT_CONFLICT -> "Kiểm tra lại" -> 200; cả 3 cùng key & body; không reload reservations trước 200)
  await runCheckOutScenario('FE07-13 (R2: 504 -> 409 CONCURRENT_CONFLICT -> Kiểm tra lại -> 200)', {
    reservationId: 'res-r2-cc',
    reservationCode: 'FE07-R2CC',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-r2-cc') }),
    onCheckOut: (attempt) => {
      if (attempt === 1) return { status: 504, json: { code: 'PAYMENT_GATEWAY_TIMEOUT', message: 'Cổng thanh toán hết thời gian chờ.' } };
      if (attempt === 2) return { status: 409, json: { status: 409, code: 'CONCURRENT_CONFLICT', message: 'Giao dịch cùng khóa đang được xử lý.' } };
      return {
        status: 200,
        json: {
          reservationCode: 'FE07-R2CC',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-r2cc',
          invoiceNumber: 'INV-202612-R2CC',
          totalAmount: oracleA.totalAmount,
          amountDue: oracleA.amountDue,
          roomStatus: 'CLEANING',
        },
      };
    },
    verify: async ({ page, dialog, requests }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();

      const reservationsBefore409 = requests.reservationsGet;
      await dialog.getByRole('button', { name: 'Thử lại' }).click();
      await expect(dialog).toBeVisible();
      await expect(dialog.getByRole('alert')).toContainText('vẫn đang được xử lý');
      const checkAgainBtn = dialog.getByRole('button', { name: 'Kiểm tra lại' });
      await expect(checkAgainBtn).toBeVisible();
      assert.equal(
        requests.reservationsGet,
        reservationsBefore409,
        'Must not reload GET /reservations after 409 CONCURRENT_CONFLICT while retrying',
      );

      await checkAgainBtn.click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
      assert.equal(requests.checkOut.length, 3);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.equal(requests.checkOut[1].key, requests.checkOut[2].key);
      assert.deepEqual(requests.checkOut[0].body, requests.checkOut[1].body);
      assert.deepEqual(requests.checkOut[1].body, requests.checkOut[2].body);
    },
  });

  // FE07-14 (PR33-R2 + R1: 502 -> 409 CONCURRENT_CONFLICT -> đóng/mở lại modal -> 200 cùng key & body)
  await runCheckOutScenario('FE07-14 (R2 + R1: 502 -> 409 CONCURRENT_CONFLICT -> đóng/mở lại -> 200)', {
    reservationId: 'res-r2-r1',
    reservationCode: 'FE07-R2R1',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-r2-r1') }),
    onCheckOut: (attempt) => {
      if (attempt === 1) return { status: 502, json: { code: 'PAYMENT_GATEWAY_ERROR', message: 'Cổng thanh toán lỗi.' } };
      if (attempt === 2) return { status: 409, json: { status: 409, code: 'CONCURRENT_CONFLICT', message: 'Giao dịch đang xử lý.' } };
      return {
        status: 200,
        json: {
          reservationCode: 'FE07-R2R1',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-r2r1',
          invoiceNumber: 'INV-202612-R2R1',
          totalAmount: oracleA.totalAmount,
          amountDue: oracleA.amountDue,
          roomStatus: 'CLEANING',
        },
      };
    },
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await dialog.getByRole('button', { name: 'Thử lại' }).click();
      await expect(dialog.getByRole('button', { name: 'Kiểm tra lại' })).toBeVisible();

      await dialog.getByRole('button', { name: 'Hủy' }).click();
      await expect(dialog).toBeHidden();

      const reopened = await openCheckOutModal('FE07-R2R1', '201');
      await expect(reopened).toContainText('chưa có kết quả xác nhận');
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.equal(requests.checkOut.length, 3);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.equal(requests.checkOut[1].key, requests.checkOut[2].key);
      assert.deepEqual(requests.checkOut[0].body, requests.checkOut[2].body);
    },
  });

  // FE07-15 (quy tắc PR #37: 502 -> Thử lại -> 409 INVALID_OPERATION_STATE -> giữ pending, có hướng đối soát; Thử lại -> 200 cùng key)
  await runCheckOutScenario('FE07-15 (R2: 502 -> 409 INVALID_OPERATION_STATE -> giữ pending & đối soát -> 200 cùng key)', {
    reservationId: 'res-r2-ios',
    reservationCode: 'FE07-R2IOS',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-r2-ios') }),
    onCheckOut: (attempt) => {
      if (attempt === 1) return { status: 502, json: { code: 'PAYMENT_GATEWAY_ERROR', message: 'Cổng thanh toán lỗi.' } };
      if (attempt === 2) return { status: 409, json: { status: 409, code: 'INVALID_OPERATION_STATE', message: 'Đơn không còn ở trạng thái CHECKED_IN.' } };
      return {
        status: 200,
        json: {
          reservationCode: 'FE07-R2IOS',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-r2ios',
          invoiceNumber: 'INV-202612-R2IOS',
          totalAmount: oracleA.totalAmount,
          amountDue: oracleA.amountDue,
          roomStatus: 'CLEANING',
        },
      };
    },
    verify: async ({ page, dialog, requests }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();

      await dialog.getByRole('button', { name: 'Thử lại' }).click();
      await expect(dialog).toBeVisible();
      await expect(dialog.getByRole('alert')).toContainText('Đơn không còn ở trạng thái CHECKED_IN.');
      await expect(dialog.getByRole('alert')).toContainText('đối soát');
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
      const storedAfter409 = await page.evaluate(() => sessionStorage.getItem('hms.pendingCheckOuts.v1.receptionist'));
      assert.ok(storedAfter409, '409 INVALID_OPERATION_STATE on retry must keep sessionStorage');

      await dialog.getByRole('button', { name: 'Thử lại' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.equal(requests.checkOut.length, 3);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.equal(requests.checkOut[1].key, requests.checkOut[2].key, 'Retry after 409 INVALID_OPERATION_STATE must reuse the same key');
      const storedAfter200 = await page.evaluate(() => sessionStorage.getItem('hms.pendingCheckOuts.v1.receptionist'));
      assert.equal(storedAfter200, null);
    },
  });

  // FE07-16 (quy tắc PR #37: lần đầu 409 CONCURRENT_CONFLICT -> giữ pending, nút "Kiểm tra lại" -> 200 cùng key)
  await runCheckOutScenario('FE07-16 (lần đầu 409 CONCURRENT_CONFLICT -> giữ pending, Kiểm tra lại -> 200 cùng key)', {
    reservationId: 'res-first-cc',
    reservationCode: 'FE07-1STCC',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-first-cc') }),
    onCheckOut: (attempt) => (attempt === 1
      ? {
          status: 409,
          json: { status: 409, code: 'CONCURRENT_CONFLICT', message: 'Xung đột phiên bản đơn đặt phòng.' },
        }
      : {
          status: 200,
          json: {
            reservationCode: 'FE07-1STCC',
            status: 'CHECKED_OUT',
            invoiceId: 'inv-fe07-1stcc',
            invoiceNumber: 'INV-202612-1STCC',
            totalAmount: oracleA.totalAmount,
            amountDue: oracleA.amountDue,
            roomStatus: 'CLEANING',
          },
        }),
    verify: async ({ page, dialog, requests }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog).toBeVisible();
      await expect(dialog.getByRole('button', { name: 'Kiểm tra lại' })).toBeVisible();
      const storedAfter409 = await page.evaluate(() => sessionStorage.getItem('hms.pendingCheckOuts.v1.receptionist'));
      assert.ok(storedAfter409, 'First-send 409 CONCURRENT_CONFLICT must keep pending attempt');

      await dialog.getByRole('button', { name: 'Kiểm tra lại' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
      assert.equal(requests.checkOut.length, 2);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      const storedAfter200 = await page.evaluate(() => sessionStorage.getItem('hms.pendingCheckOuts.v1.receptionist'));
      assert.equal(storedAfter200, null);
    },
  });

  // FE07-18 (PR33-R3: điều hướng trong ứng dụng sang /billing rồi quay lại bàn lễ tân qua sidebar)
  const todayVn = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Ho_Chi_Minh' }).format(new Date());
  await runCheckOutScenario('FE07-18 (R3: rời sang /billing rồi quay lại bàn lễ tân qua sidebar)', {
    reservationId: 'res-r3-nav',
    reservationCode: 'FE07-R3NAV',
    date: todayVn,
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-r3-nav') }),
    onCheckOut: (attempt) => (attempt === 1
      ? { status: 502, json: { code: 'PAYMENT_GATEWAY_ERROR', message: 'Cổng thanh toán lỗi.' } }
      : {
        status: 200,
        json: {
          reservationCode: 'FE07-R3NAV',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-r3nav',
          invoiceNumber: 'INV-202612-R3NAV',
          totalAmount: oracleA.totalAmount,
          amountDue: oracleA.amountDue,
          roomStatus: 'CLEANING',
        },
      }),
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
      await dialog.getByRole('button', { name: 'Hủy' }).click();
      await expect(dialog).toBeHidden();

      await page.getByRole('link', { name: 'Hóa đơn / Quyết toán' }).click();
      await expect(page).toHaveURL(/\/billing$/);
      await page.getByRole('link', { name: 'Check-in & Check-out' }).click();
      await expect(page).toHaveURL(/\/front-desk/);
      await page.getByRole('button', { name: 'Check-out', exact: true }).click();

      const reopened = await openCheckOutModal('FE07-R3NAV', '201');
      await expect(reopened).toContainText('chưa có kết quả xác nhận');
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.equal(requests.checkOut.length, 2);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.deepEqual(requests.checkOut[1].body, { paymentAmount: 3247000 });
      const storedAfter = await page.evaluate(() => sessionStorage.getItem('hms.pendingCheckOuts.v1.receptionist'));
      assert.equal(storedAfter, null, 'sessionStorage must not keep the attempt after 200');
    },
  });

  // FE07-19 (PR33-R3: F5 reload sau lỗi mạng)
  await runCheckOutScenario('FE07-19 (R3: F5 reload sau lỗi mạng vẫn giữ key & body)', {
    reservationId: 'res-r3-f5',
    reservationCode: 'FE07-R3F5',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-r3-f5') }),
    onCheckOut: (attempt) => (attempt === 1
      ? { abort: true }
      : {
        status: 200,
        json: {
          reservationCode: 'FE07-R3F5',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-r3f5',
          invoiceNumber: 'INV-202612-R3F5',
          totalAmount: oracleA.totalAmount,
          amountDue: oracleA.amountDue,
          roomStatus: 'CLEANING',
        },
      }),
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();

      await page.reload();
      const reopened = await openCheckOutModal('FE07-R3F5', '201');
      await expect(reopened).toContainText('chưa có kết quả xác nhận');
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.equal(requests.checkOut.length, 2);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.deepEqual(requests.checkOut[1].body, { paymentAmount: 3247000 });
      const storedAfter = await page.evaluate(() => sessionStorage.getItem('hms.pendingCheckOuts.v1.receptionist'));
      assert.equal(storedAfter, null, 'sessionStorage must not keep the attempt after 200');
    },
  });

  // FE07-20 (PR33-R3: tải lại trang khi request đang chạy -> chứng minh write-ahead trước khi gửi)
  let firstRequestReceived;
  const firstRequestStarted = new Promise((resolve) => {
    firstRequestReceived = resolve;
  });
  await runCheckOutScenario('FE07-20 (R3: F5 khi request đang chạy -> write-ahead giữ key & body)', {
    reservationId: 'res-r3-inflight',
    reservationCode: 'FE07-R3FLY',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-r3-inflight') }),
    onCheckOut: (attempt) => {
      if (attempt === 1) {
        firstRequestReceived();
        return { delayMs: 3000, abort: true };
      }
      return {
        status: 200,
        json: {
          reservationCode: 'FE07-R3FLY',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-r3fly',
          invoiceNumber: 'INV-202612-R3FLY',
          totalAmount: oracleA.totalAmount,
          amountDue: oracleA.amountDue,
          roomStatus: 'CLEANING',
        },
      };
    },
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await firstRequestStarted;

      await page.reload();
      const reopened = await openCheckOutModal('FE07-R3FLY', '201');
      await expect(reopened).toContainText('chưa có kết quả xác nhận');
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.equal(requests.checkOut.length, 2);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.deepEqual(requests.checkOut[0].body, requests.checkOut[1].body);
      assert.deepEqual(requests.checkOut[1].body, { paymentAmount: 3247000 });
    },
  });

  // FE07-21 (PR33-R3: đã xong 200 -> F5 không còn bản ghi trong sessionStorage hay thông báo)
  await runCheckOutScenario('FE07-21 (R3: sau 200 và F5 không còn bản ghi sessionStorage)', {
    reservationId: 'res-r3-done',
    reservationCode: 'FE07-R3OK',
    extraReservations: [
      { id: 'res-r3-other', reservationCode: 'FE07-R3O2', roomId: 'room-202', roomNumber: '202' },
    ],
    onInterimBalance: (_attempt, targetId) => ({ status: 200, json: oracleToInterimBalance('A', targetId) }),
    onCheckOut: () => ({
      status: 200,
      json: {
        reservationCode: 'FE07-R3OK',
        status: 'CHECKED_OUT',
        invoiceId: 'inv-fe07-r3ok',
        invoiceNumber: 'INV-202612-R3OK',
        totalAmount: oracleA.totalAmount,
        amountDue: oracleA.amountDue,
        roomStatus: 'CLEANING',
      },
    }),
    verify: async ({ page, dialog, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      await page.reload();
      const stored = await page.evaluate(() => sessionStorage.getItem('hms.pendingCheckOuts.v1.receptionist'));
      assert.equal(stored, null, 'sessionStorage must have no record after successful check-out');

      const otherDialog = await openCheckOutModal('FE07-R3O2', '202');
      await expect(otherDialog.getByText(/chưa có kết quả xác nhận/)).toHaveCount(0);
    },
  });

  // FE07-22 (PR33-R3: phân tách theo người dùng đang đăng nhập)
  await runCheckOutScenario('FE07-22 (R3: phân tách sessionStorage theo userId)', {
    reservationId: 'res-r3-user',
    reservationCode: 'FE07-R3USR',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-r3-user') }),
    onCheckOut: (attempt) => (attempt === 1
      ? { status: 502, json: { code: 'PAYMENT_GATEWAY_ERROR', message: 'Cổng thanh toán lỗi.' } }
      : { status: 502, json: { code: 'PAYMENT_GATEWAY_ERROR', message: 'Cổng thanh toán lỗi lần 2.' } }),
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();

      // Đổi sang lễ tân khác -> không thấy pending của letan01, gửi với key mới.
      await page.evaluate(() => {
        localStorage.setItem('currentUser', JSON.stringify({
          id: 'receptionist-2', username: 'letan02', fullName: 'Lễ tân 2', role: 'RECEPTIONIST', isActive: true,
        }));
      });
      await page.reload();
      const otherUserDialog = await openCheckOutModal('FE07-R3USR', '201');
      await expect(otherUserDialog.getByText(/chưa có kết quả xác nhận/)).toHaveCount(0);
      await otherUserDialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(otherUserDialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
      assert.equal(requests.checkOut.length, 2);
      assert.notEqual(requests.checkOut[0].key, requests.checkOut[1].key, 'Different user must generate a new key');

      // Đổi lại letan01 -> thông báo của letan01 xuất hiện trở lại.
      await page.evaluate(() => {
        localStorage.setItem('currentUser', JSON.stringify({
          id: 'receptionist', username: 'letan01', fullName: 'Lễ tân', role: 'RECEPTIONIST', isActive: true,
        }));
      });
      await page.reload();
      const originalUserDialog = await openCheckOutModal('FE07-R3USR', '201');
      await expect(originalUserDialog).toContainText('chưa có kết quả xác nhận');
    },
  });

  // FE07-23 (PR33-R3: bỏ qua JSON hỏng và bản ghi hết hạn quá 24 giờ, không lỗi console)
  await runCheckOutScenario('FE07-23 (R3: dữ liệu sessionStorage hỏng hoặc hết hạn 25 giờ)', {
    reservationId: 'res-r3-bad',
    reservationCode: 'FE07-R3BAD',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-r3-bad') }),
    onCheckOut: () => ({
      status: 200,
      json: {
        reservationCode: 'FE07-R3BAD',
        status: 'CHECKED_OUT',
        invoiceId: 'inv-fe07-r3bad',
        invoiceNumber: 'INV-202612-R3BAD',
        totalAmount: oracleA.totalAmount,
        amountDue: oracleA.amountDue,
        roomStatus: 'CLEANING',
      },
    }),
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      const uncaughtErrors = [];
      page.on('pageerror', (err) => uncaughtErrors.push(err.message));

      // (a) JSON hỏng
      await dialog.getByRole('button', { name: 'Hủy' }).click();
      await page.evaluate(() => {
        sessionStorage.setItem('hms.pendingCheckOuts.v1.receptionist', '{not-valid-json');
      });
      await page.reload();
      const dialogAfterCorrupt = await openCheckOutModal('FE07-R3BAD', '201');
      await expect(dialogAfterCorrupt.getByText(/chưa có kết quả xác nhận/)).toHaveCount(0);
      await dialogAfterCorrupt.getByRole('button', { name: 'Hủy' }).click();

      // (b) Bản ghi hợp lệ nhưng savedAt cách đây 25 giờ (quá TTL 24 giờ)
      const expiredKey = '11111111-1111-4111-8111-111111111111';
      await page.evaluate((key) => {
        sessionStorage.setItem('hms.pendingCheckOuts.v1.receptionist', JSON.stringify([{
          reservationId: 'res-r3-bad',
          key,
          payload: { paymentAmount: 3247000 },
          amountDue: 3247000,
          savedAt: Date.now() - 25 * 60 * 60 * 1000,
        }]));
      }, expiredKey);
      await page.reload();
      const dialogAfterExpired = await openCheckOutModal('FE07-R3BAD', '201');
      await expect(dialogAfterExpired.getByText(/chưa có kết quả xác nhận/)).toHaveCount(0);
      await dialogAfterExpired.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.deepEqual(uncaughtErrors, [], 'Corrupted or expired sessionStorage must not throw uncaught errors');
      assert.equal(requests.checkOut.length, 1);
      assert.notEqual(requests.checkOut[0].key, expiredKey, 'Expired attempt must be discarded and replaced by a new key');
    },
  });

  // FE07-25 (thẩm định PR #33 vòng 2): thử lại cùng key không làm mới savedAt (hạn 24 giờ tính từ lần gửi đầu, BR-90).
  await runCheckOutScenario('FE07-25 (thử lại cùng key giữ nguyên savedAt của lần gửi đầu)', {
    reservationId: 'res-r3-ttl',
    reservationCode: 'FE07-R3TTL',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-r3-ttl') }),
    onCheckOut: () => ({ status: 502, json: { code: 'PAYMENT_GATEWAY_ERROR', message: 'Cổng thanh toán lỗi.' } }),
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Hủy' }).click();
      const pinnedKey = '22222222-2222-4222-8222-222222222222';
      const savedAt = await page.evaluate((key) => {
        const value = Date.now() - 23 * 60 * 60 * 1000;
        sessionStorage.setItem('hms.pendingCheckOuts.v1.receptionist', JSON.stringify([{
          reservationId: 'res-r3-ttl',
          key,
          payload: { paymentAmount: 3247000 },
          amountDue: 3247000,
          savedAt: value,
        }]));
        return value;
      }, pinnedKey);
      await page.reload();
      const reopened = await openCheckOutModal('FE07-R3TTL', '201');
      await expect(reopened).toContainText('chưa có kết quả xác nhận');
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(reopened.getByRole('button', { name: 'Thử lại' })).toBeVisible();

      assert.equal(requests.checkOut.length, 1);
      assert.equal(requests.checkOut[0].key, pinnedKey);
      const stored = await page.evaluate(() => JSON.parse(sessionStorage.getItem('hms.pendingCheckOuts.v1.receptionist')));
      assert.equal(stored.length, 1);
      assert.equal(stored[0].key, pinnedKey);
      assert.equal(stored[0].savedAt, savedAt, 'retrying with the same key must keep the original savedAt');
    },
  });

  // FE07-26 (review PR #33 vòng 3, ý 1): modal mở lâu, kiểm hạn 24 giờ ngay trước khi thử lại.
  // 24 giờ - 1 ms: vẫn gửi cùng key. Đúng 24 giờ: không gửi, bỏ key cũ, không lưu lại với mốc mới, lần sau dùng key mới.
  await runCheckOutScenario('FE07-26 (mốc 24 giờ: 24h-1ms còn thử lại cùng khóa, đúng 24h thì bỏ khóa cũ)', {
    reservationId: 'res-ttl-edge',
    reservationCode: 'FE07-TTLEDGE',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-ttl-edge') }),
    onCheckOut: () => ({ status: 502, json: { code: 'PAYMENT_GATEWAY_ERROR', message: 'Cổng thanh toán lỗi.' } }),
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Hủy' }).click();
      const t0 = Date.parse('2026-12-21T03:00:00Z');
      const dayMs = 24 * 60 * 60 * 1000;
      const pinnedKey = '33333333-3333-4333-8333-333333333333';
      await page.evaluate(({ key, savedAt }) => {
        sessionStorage.setItem('hms.pendingCheckOuts.v1.receptionist', JSON.stringify([{
          reservationId: 'res-ttl-edge',
          key,
          payload: { paymentAmount: 3247000 },
          amountDue: 3247000,
          savedAt,
        }]));
      }, { key: pinnedKey, savedAt: t0 });
      await page.clock.install({ time: t0 + 1000 });
      await page.reload();
      const reopened = await openCheckOutModal('FE07-TTLEDGE', '201');
      await expect(reopened).toContainText('chưa có kết quả xác nhận');

      // 24 giờ - 1 ms: còn hạn, gửi lại cùng key; savedAt giữ nguyên t0.
      await page.clock.setFixedTime(t0 + dayMs - 1);
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(reopened.getByRole('button', { name: 'Thử lại' })).toBeVisible();
      assert.equal(requests.checkOut.length, 1);
      assert.equal(requests.checkOut[0].key, pinnedKey);
      const storedBefore = await page.evaluate(() => JSON.parse(sessionStorage.getItem('hms.pendingCheckOuts.v1.receptionist')));
      assert.equal(storedBefore[0].savedAt, t0, 'retry before expiry must keep savedAt = t0');

      // Đúng 24 giờ: hết hạn (cùng quy ước máy chủ), không gửi, xóa bản ghi, tải lại số dư.
      const interimBefore = requests.interimBalance.length;
      await page.clock.setFixedTime(t0 + dayMs);
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(reopened.getByText(/đã quá 24 giờ/)).toBeVisible();
      assert.equal(requests.checkOut.length, 1, 'expired key must not be sent');
      const storedAfter = await page.evaluate(() => sessionStorage.getItem('hms.pendingCheckOuts.v1.receptionist'));
      assert.equal(storedAfter, null, 'expired attempt must be removed, not re-saved with a new savedAt');
      await expect.poll(() => requests.interimBalance.length).toBeGreaterThan(interimBefore);

      // Lần gửi tiếp theo dùng key mới.
      await reopened.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(reopened.getByRole('button', { name: 'Thử lại' })).toBeVisible();
      assert.equal(requests.checkOut.length, 2);
      assert.notEqual(requests.checkOut[1].key, pinnedKey, 'after expiry a new Idempotency-Key must be generated');
    },
  });

  // FE07-27 (review PR #33 vòng 3, ý 2): không ghi được sessionStorage thì không gửi lần check-out mới.
  await runCheckOutScenario('FE07-27 (sessionStorage lỗi ghi -> báo lỗi, không gửi; ghi được lại thì gửi)', {
    reservationId: 'res-store-fail',
    reservationCode: 'FE07-STOREFAIL',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-store-fail') }),
    onCheckOut: () => ({
      status: 200,
      json: {
        reservationCode: 'FE07-STOREFAIL',
        status: 'CHECKED_OUT',
        invoiceId: 'inv-fe07-storefail',
        invoiceNumber: 'INV-202612-STOREFAIL',
        totalAmount: oracleA.totalAmount,
        amountDue: oracleA.amountDue,
        roomStatus: 'CLEANING',
      },
    }),
    verify: async ({ page, dialog, requests }) => {
      await page.evaluate(() => {
        window.__origSetItem = Storage.prototype.setItem;
        Storage.prototype.setItem = function () {
          throw new DOMException('Quota exceeded', 'QuotaExceededError');
        };
      });
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByText(/Không lưu được thông tin lần check-out/)).toBeVisible();
      assert.equal(requests.checkOut.length, 0, 'no request may be sent when the attempt cannot be persisted');

      // Review PR #33 vòng 4: storage vẫn lỗi, bấm lần hai cũng phải bị chặn. Lần gửi chưa từng đi không được
      // biến thành "chưa rõ kết quả" (không có thông báo, nút không chuyển sang "Thử lại").
      await expect(dialog.getByText(/chưa có kết quả xác nhận/)).toHaveCount(0);
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toHaveCount(0);
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByText(/Không lưu được thông tin lần check-out/)).toBeVisible();
      await page.waitForTimeout(300);
      assert.equal(requests.checkOut.length, 0, 'second click must also be blocked while storage keeps failing');
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toHaveCount(0);

      await page.evaluate(() => { Storage.prototype.setItem = window.__origSetItem; });
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
      assert.equal(requests.checkOut.length, 1);
      assert.deepEqual(requests.checkOut[0].body, { paymentAmount: oracleA.amountDue });
    },
  });

  // FE07-24 (quy tắc PR #37: 502 -> F5 -> 409 INVALID_OPERATION_STATE -> giữ sessionStorage; sau đó 200 cùng key mới xóa)
  await runCheckOutScenario('FE07-24 (R3: 502 -> F5 -> 409 INVALID_OPERATION_STATE giữ sessionStorage -> 200 cùng key)', {
    reservationId: 'res-r3-409',
    reservationCode: 'FE07-R3409',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-r3-409') }),
    onCheckOut: (attempt) => {
      if (attempt === 1) return { status: 502, json: { code: 'PAYMENT_GATEWAY_ERROR', message: 'Cổng thanh toán lỗi.' } };
      if (attempt === 2) return { status: 409, json: { status: 409, code: 'INVALID_OPERATION_STATE', message: 'Đơn không còn ở trạng thái CHECKED_IN.' } };
      return {
        status: 200,
        json: {
          reservationCode: 'FE07-R3409',
          status: 'CHECKED_OUT',
          invoiceId: 'inv-fe07-r3409',
          invoiceNumber: 'INV-202612-R3409',
          totalAmount: oracleA.totalAmount,
          amountDue: oracleA.amountDue,
          roomStatus: 'CLEANING',
        },
      };
    },
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();

      await page.reload();
      const reopened = await openCheckOutModal('FE07-R3409', '201');
      await expect(reopened).toContainText('chưa có kết quả xác nhận');
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(reopened).toBeVisible();
      await expect(reopened.getByRole('alert')).toContainText('Đơn không còn ở trạng thái CHECKED_IN.');
      const storedAfter409 = await page.evaluate(() => sessionStorage.getItem('hms.pendingCheckOuts.v1.receptionist'));
      assert.ok(storedAfter409, 'sessionStorage must keep attempt after 409 INVALID_OPERATION_STATE on retry');

      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
      assert.equal(requests.checkOut.length, 3);
      assert.equal(new Set(requests.checkOut.map((r) => r.key)).size, 1);
      const storedAfter200 = await page.evaluate(() => sessionStorage.getItem('hms.pendingCheckOuts.v1.receptionist'));
      assert.equal(storedAfter200, null, 'sessionStorage must be cleared after 200');
    },
  });

  // =========================================================================
  // CO-T1 (lần gửi đầu) & CO-T2 (thử lại sau 502): bảng phân loại lỗi check-out
  // =========================================================================
  const CO_STORAGE_KEY = 'hms.pendingCheckOuts.v1.receptionist';
  const readCoStored = async (page, id) => {
    const list = JSON.parse(await page.evaluate((k) => sessionStorage.getItem(k), CO_STORAGE_KEY) || '[]');
    return list.find((item) => item.reservationId === id) ?? null;
  };
  const CO_TABLE_RESPONSES = [
    { label: '400 INVALID_REQUEST_BODY', status: 400, code: 'INVALID_REQUEST_BODY', firstKeeps: false, retryKeeps: true },
    { label: '403 (không code)', status: 403, firstKeeps: false, retryKeeps: true },
    { label: '404 ENTITY_NOT_FOUND', status: 404, code: 'ENTITY_NOT_FOUND', firstKeeps: false, retryKeeps: true },
    { label: '409 INVALID_OPERATION_STATE', status: 409, code: 'INVALID_OPERATION_STATE', firstKeeps: false, retryKeeps: true },
    { label: '409 CONCURRENT_CONFLICT', status: 409, code: 'CONCURRENT_CONFLICT', firstKeeps: true, retryKeeps: true, inProgress: true },
    { label: '409 ILLEGAL_STATE_TRANSITION', status: 409, code: 'ILLEGAL_STATE_TRANSITION', firstKeeps: true, retryKeeps: true },
    { label: '409 DUPLICATE_ENTITY', status: 409, code: 'DUPLICATE_ENTITY', firstKeeps: true, retryKeeps: true },
    { label: '409 thiếu code', status: 409, firstKeeps: true, retryKeeps: true },
    { label: '422 INVALID_PAYMENT_AMOUNT', status: 422, code: 'INVALID_PAYMENT_AMOUNT', firstKeeps: false, retryKeeps: false },
    { label: '422 IDEMPOTENCY_PAYLOAD_MISMATCH', status: 422, code: 'IDEMPOTENCY_PAYLOAD_MISMATCH', firstKeeps: false, retryKeeps: true },
    { label: '422 thiếu code', status: 422, firstKeeps: true, retryKeeps: true },
    { label: '500', status: 500, firstKeeps: true, retryKeeps: true },
    { label: '502 PAYMENT_GATEWAY_FAILED', status: 502, code: 'PAYMENT_GATEWAY_FAILED', firstKeeps: true, retryKeeps: true },
    { label: '504 PAYMENT_GATEWAY_TIMEOUT', status: 504, code: 'PAYMENT_GATEWAY_TIMEOUT', firstKeeps: true, retryKeeps: true },
    { label: 'Mất mạng', abort: true, firstKeeps: true, retryKeeps: true },
  ];

  async function runCheckOutTable(tableCode, phase) {
    const errorAt = phase === 'first' ? 1 : 2;
    const mismatches = [];

    for (const [idx, row] of CO_TABLE_RESPONSES.entries()) {
      const expectKeep = phase === 'first' ? row.firstKeeps : row.retryKeeps;
      const is422Amount = row.status === 422 && row.code === 'INVALID_PAYMENT_AMOUNT';
      const is409IosFirst = phase === 'first' && row.status === 409 && row.code === 'INVALID_OPERATION_STATE';
      const resId = `${tableCode.toLowerCase()}-${idx + 1}`;
      const resCode = `${tableCode.replace('-', '')}-${String(idx + 1).padStart(2, '0')}`;
      const page = await browser.newPage({ viewport: { width: 1280, height: 900 } });
      await page.addInitScript(() => {
        if (!localStorage.getItem('token')) localStorage.setItem('token', 'test-token');
        if (!localStorage.getItem('currentUser')) {
          localStorage.setItem('currentUser', JSON.stringify({
            id: 'receptionist', username: 'letan01', fullName: 'Lễ tân', role: 'RECEPTIONIST', isActive: true,
          }));
        }
      });

      const date = '2026-12-21';
      const reservation = {
        id: resId, reservationCode: resCode, bookingType: 'NIGHTLY',
        roomTypeId: 'deluxe', roomTypeName: 'Deluxe', roomId: 'room-201', roomNumber: '201',
        guestName: 'Nguyễn Văn A', guestPhone: '0901234567',
        checkInDate: '2026-12-18', checkOutDate: date, status: 'CHECKED_IN',
      };
      const requests = { reservationsGet: 0, interimBalance: [], checkOut: [] };
      const oracleUpdated = oracleToInterimBalance('A', resId, {
        extraServicesTotal: 250000, taxableAmount: 3820000, vatAmount: 382000, totalAmount: 4202000, amountDue: 3302000,
      });

      await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
        const request = route.request();
        const pathname = new URL(request.url()).pathname;
        const headers = {
          'access-control-allow-origin': '*',
          'access-control-allow-headers': 'authorization,content-type,idempotency-key',
          'access-control-allow-methods': 'GET,POST,OPTIONS',
        };
        const reply = (json, status = 200) => route.fulfill({ status, headers, json });
        if (request.method() === 'OPTIONS') return route.fulfill({ status: 204, headers });
        if (pathname.endsWith('/service-catalog')) return reply([]);
        if (pathname.endsWith('/rooms')) return reply([{ id: 'room-201', roomNumber: '201', roomTypeId: 'deluxe', status: 'OCCUPIED' }]);
        if (pathname.endsWith('/room-types')) return reply([{ id: 'deluxe', name: 'Deluxe', baseNightlyRate: 1000000, maxCapacity: 3 }]);
        if (pathname.endsWith('/cleaning-tasks')) return reply([]);
        if (pathname.endsWith('/invoices')) return reply([]);
        if (pathname.endsWith('/reservations')) {
          requests.reservationsGet += 1;
          return reply([reservation]);
        }
        if (pathname.endsWith(`/reservations/${resId}/interim-balance`)) {
          const n = requests.interimBalance.length + 1;
          requests.interimBalance.push({ n });
          const useUpdated = is422Amount && n >= 2;
          return reply(useUpdated ? oracleUpdated : oracleToInterimBalance('A', resId));
        }
        if (pathname.endsWith(`/reservations/${resId}/check-out`)) {
          const n = requests.checkOut.length + 1;
          const rawBody = request.postData() ?? '';
          const body = request.postDataJSON();
          const key = request.headers()['idempotency-key'];
          requests.checkOut.push({ n, key, body, rawBody });
          if (phase === 'retry' && n === 1) {
            return reply({ code: 'PAYMENT_GATEWAY_FAILED', message: 'Cổng thanh toán lỗi.' }, 502);
          }
          if (n === errorAt) {
            if (row.abort) return route.abort('failed').catch(() => {});
            const message = `Lỗi ${tableCode} ${row.label}.`;
            return reply(row.code ? { code: row.code, message } : { message }, row.status);
          }
          const finalDue = is422Amount ? oracleUpdated.amountDue : oracleA.amountDue;
          const finalTotal = is422Amount ? oracleUpdated.totalAmount : oracleA.totalAmount;
          return reply({
            reservationCode: resCode, status: 'CHECKED_OUT',
            invoiceId: `inv-${resId}`, invoiceNumber: `INV-${resCode}`,
            totalAmount: finalTotal, amountDue: finalDue, roomStatus: 'CLEANING',
          });
        }
        return reply({}, 404);
      });

      const openModal = async () => {
        const targetRow = page.getByRole('row').filter({ hasText: resCode });
        await targetRow.getByRole('button', { name: 'Check-out' }).click();
        const dlg = page.getByRole('dialog', { name: /Trả Phòng 201/ });
        await expect(dlg).toBeVisible();
        return dlg;
      };
      const waitSettled = async (dlg) => {
        const btnRe = /^(Thử lại|Kiểm tra lại|Thu .* và check-out|Check-out)$/;
        await expect.poll(async () => {
          if (!(await dlg.isVisible())) return true;
          const btn = dlg.getByRole('button', { name: btnRe });
          return (await btn.count()) > 0 && (await btn.first().isEnabled());
        }, { timeout: 5000 }).toBe(true);
      };

      try {
        await page.goto(`${appUrl}/front-desk?tab=CHECK_OUT&date=${date}`);
        let dlg = await openModal();
        await expect(dlg.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' })).toBeEnabled();
        const resGetBefore = requests.reservationsGet;

        await dlg.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
        let savedAtBefore = null;
        if (phase === 'retry') {
          await expect(dlg.getByRole('button', { name: 'Thử lại' })).toBeVisible();
          savedAtBefore = (await readCoStored(page, resId))?.savedAt ?? null;
          const ibCountBeforeError = requests.interimBalance.length;
          await dlg.getByRole('button', { name: 'Thử lại' }).click();
          await expect.poll(() => requests.checkOut.length).toBe(2);
          await waitSettled(dlg);

          const stored = await readCoStored(page, resId);
          if ((stored !== null) !== expectKeep) {
            mismatches.push(`${tableCode} ${row.label}: expected ${expectKeep ? 'keep' : 'clear'}, got ${stored ? 'keep' : 'clear'}`);
            continue;
          }
          if (expectKeep) {
            const first = requests.checkOut[0];
            if (stored.key !== first.key) mismatches.push(`${tableCode} ${row.label}: key changed`);
            if (savedAtBefore !== null && stored.savedAt !== savedAtBefore) mismatches.push(`${tableCode} ${row.label}: savedAt changed`);
            if (JSON.stringify(stored.payload) !== first.rawBody) mismatches.push(`${tableCode} ${row.label}: payload mismatch`);
            if (!(await dlg.isVisible())) {
              mismatches.push(`${tableCode} ${row.label}: modal closed unexpectedly`);
              continue;
            }
            const expectedBtn = row.inProgress ? 'Kiểm tra lại' : 'Thử lại';
            if ((await dlg.getByRole('button', { name: expectedBtn }).count()) === 0) {
              mismatches.push(`${tableCode} ${row.label}: expected button "${expectedBtn}"`);
            }
            if (requests.interimBalance.length !== ibCountBeforeError) {
              mismatches.push(`${tableCode} ${row.label}: unexpected interim-balance refetch`);
            }
            await dlg.getByRole('button', { name: 'Hủy', exact: true }).click();
            await expect(dlg).toBeHidden();
            dlg = await openModal();
            await dlg.getByRole('button', { name: /^(Thử lại|Kiểm tra lại)$/ }).click();
            await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
            if (new Set(requests.checkOut.map((r) => r.key)).size !== 1) mismatches.push(`${tableCode} ${row.label}: replay used different key`);
            if (new Set(requests.checkOut.map((r) => r.rawBody)).size !== 1) mismatches.push(`${tableCode} ${row.label}: replay used different body`);
            if (await readCoStored(page, resId)) mismatches.push(`${tableCode} ${row.label}: storage not cleared after 200`);
          } else if (is422Amount) {
            await expect(dlg.getByText('Thu thêm của khách: 3.302.000 đ')).toBeVisible();
            if (requests.checkOut.length !== 2) mismatches.push(`${tableCode} ${row.label}: auto-sent after 422`);
            await dlg.getByRole('button', { name: 'Thu 3.302.000 đ và check-out' }).click();
            await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
            if (requests.checkOut[2].key === requests.checkOut[0].key) mismatches.push(`${tableCode} ${row.label}: reused old key after 422`);
            if (requests.checkOut[2].rawBody !== '{"paymentAmount":3302000}') mismatches.push(`${tableCode} ${row.label}: wrong new body ${requests.checkOut[2].rawBody}`);
          }
        } else {
          const ibCountBeforeError = requests.interimBalance.length;
          await expect.poll(() => requests.checkOut.length).toBe(1);
          await waitSettled(dlg);

          const stored = await readCoStored(page, resId);
          if ((stored !== null) !== expectKeep) {
            mismatches.push(`${tableCode} ${row.label}: expected ${expectKeep ? 'keep' : 'clear'}, got ${stored ? 'keep' : 'clear'}`);
            continue;
          }
          if (expectKeep) {
            const first = requests.checkOut[0];
            if (stored.key !== first.key) mismatches.push(`${tableCode} ${row.label}: key changed`);
            if (JSON.stringify(stored.payload) !== first.rawBody) mismatches.push(`${tableCode} ${row.label}: payload mismatch`);
            if (!(await dlg.isVisible())) {
              mismatches.push(`${tableCode} ${row.label}: modal closed unexpectedly`);
              continue;
            }
            const expectedBtn = row.inProgress ? 'Kiểm tra lại' : 'Thử lại';
            if ((await dlg.getByRole('button', { name: expectedBtn }).count()) === 0) {
              mismatches.push(`${tableCode} ${row.label}: expected button "${expectedBtn}"`);
            }
            if (requests.interimBalance.length !== ibCountBeforeError) {
              mismatches.push(`${tableCode} ${row.label}: unexpected interim-balance refetch`);
            }
            await dlg.getByRole('button', { name: 'Hủy', exact: true }).click();
            await expect(dlg).toBeHidden();
            dlg = await openModal();
            await dlg.getByRole('button', { name: /^(Thử lại|Kiểm tra lại)$/ }).click();
            await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
            if (new Set(requests.checkOut.map((r) => r.key)).size !== 1) mismatches.push(`${tableCode} ${row.label}: replay used different key`);
            if (new Set(requests.checkOut.map((r) => r.rawBody)).size !== 1) mismatches.push(`${tableCode} ${row.label}: replay used different body`);
            if (await readCoStored(page, resId)) mismatches.push(`${tableCode} ${row.label}: storage not cleared after 200`);
          } else {
            if (is409IosFirst) {
              if (await dlg.isVisible()) mismatches.push(`${tableCode} ${row.label}: modal did not close`);
              await expect.poll(() => requests.reservationsGet).toBeGreaterThan(resGetBefore);
              dlg = await openModal();
              await expect(dlg.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' })).toBeEnabled();
              await dlg.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
              await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
              if (requests.checkOut[1].key === requests.checkOut[0].key) mismatches.push(`${tableCode} ${row.label}: next send reused old key`);
            } else if (is422Amount) {
              await expect(dlg.getByText('Thu thêm của khách: 3.302.000 đ')).toBeVisible();
              if (requests.checkOut.length !== 1) mismatches.push(`${tableCode} ${row.label}: auto-sent after 422`);
              await dlg.getByRole('button', { name: 'Thu 3.302.000 đ và check-out' }).click();
              await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
              if (requests.checkOut[1].key === requests.checkOut[0].key) mismatches.push(`${tableCode} ${row.label}: next send reused old key`);
              if (requests.checkOut[1].rawBody !== '{"paymentAmount":3302000}') mismatches.push(`${tableCode} ${row.label}: wrong new body ${requests.checkOut[1].rawBody}`);
            } else {
              // 400, 403, 404, 422 IDEMPOTENCY_PAYLOAD_MISMATCH: cleared, next send uses new key
              if (!(await dlg.isVisible())) {
                dlg = await openModal();
              }
              await expect(dlg.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' })).toBeEnabled();
              await dlg.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
              await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
              if (requests.checkOut[1].key === requests.checkOut[0].key) mismatches.push(`${tableCode} ${row.label}: next send reused old key`);
            }
          }
        }
      } catch (err) {
        mismatches.push(`${tableCode} ${row.label}: ${err instanceof Error ? err.message.split('\n')[0] : String(err)}`);
      } finally {
        await page.close();
      }
    }

    if (mismatches.length > 0) {
      throw new Error(`${tableCode} failed (${mismatches.length}):\n  - ${mismatches.join('\n  - ')}`);
    }
    console.log(`PASS ${tableCode}`);
  }

  await runCheckOutTable('CO-T1', 'first');
  await runCheckOutTable('CO-T2', 'retry');

  const reloginCheckOut = async (page) => {
    await page.waitForURL(/\/login/);
    await page.locator('input[name="username"]').fill('letan01');
    await page.locator('input[type="password"]').fill('Hotel@2026');
    await page.locator('button[type="submit"]').click();
    await page.waitForURL(/\/front-desk/);
  };

  // CO-22 (review PR #38): máy chủ đã check-out nhưng phản hồi mất -> Thử lại nhận 401 -> đăng nhập lại ->
  // GET /reservations trả CHECKED_OUT. Đơn đó phải có nút "Kiểm tra kết quả check-out" gửi lại đúng key và payload cũ
  // (BR-90: máy chủ trả lại kết quả cũ); đơn CHECKED_OUT không có lần gửi chờ thì không có nút.
  await runCheckOutScenario('CO-22 (đã check-out, mất phản hồi -> 401 -> đăng nhập lại -> Kiểm tra kết quả check-out -> 200)', {
    reservationId: 'res-co-22',
    reservationCode: 'CO22',
    extraReservations: [
      { id: 'res-cx-22', reservationCode: 'CX22', roomId: 'room-202', roomNumber: '202', status: 'CHECKED_OUT' },
    ],
    onInterimBalance: (attempt) => (attempt === 1
      ? { status: 200, json: oracleToInterimBalance('A', 'res-co-22') }
      : { status: 409, json: { code: 'INVALID_OPERATION_STATE', message: 'Đơn đã check-out.' } }),
    onCheckOut: (attempt) => {
      if (attempt === 1) return { abort: true, applied: true };
      if (attempt === 2) return { status: 401, json: { code: 'UNAUTHORIZED', message: 'Phiên đăng nhập đã hết hạn.' } };
      return {
        status: 200,
        json: {
          reservationCode: 'CO22', status: 'CHECKED_OUT',
          invoiceId: 'inv-co-22', invoiceNumber: 'INV-CO22',
          totalAmount: oracleA.totalAmount, amountDue: oracleA.amountDue, roomStatus: 'CLEANING',
        },
      };
    },
    verify: async ({ page, dialog, requests }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
      await dialog.getByRole('button', { name: 'Thử lại' }).click();
      await page.waitForURL(/\/login/);
      const stored = await readCoStored(page, 'res-co-22');
      assert.ok(stored, '401 on retry must keep the pending check-out');

      await reloginCheckOut(page);
      const row = page.getByRole('row').filter({ hasText: 'CO22' });
      await expect(row).toContainText('Đã check-out');
      const otherRow = page.getByRole('row').filter({ hasText: 'CX22' });
      await expect(otherRow).toBeVisible();
      await expect(otherRow.getByRole('button', { name: 'Kiểm tra kết quả check-out' })).toHaveCount(0);

      await row.getByRole('button', { name: 'Kiểm tra kết quả check-out' }).click();
      const reopened = page.getByRole('dialog', { name: /Trả Phòng 201/ });
      await expect(reopened).toBeVisible();
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.equal(requests.checkOut.length, 3);
      assert.equal(new Set(requests.checkOut.map((r) => r.key)).size, 1, 'Result check must reuse the stored key');
      assert.equal(new Set(requests.checkOut.map((r) => r.rawBody)).size, 1, 'Result check must reuse the stored payload');
      assert.equal(await readCoStored(page, 'res-co-22'), null, '200 must clear the pending check-out');
      await expect(row.getByRole('button', { name: 'Kiểm tra kết quả check-out' })).toHaveCount(0);
    },
  });

  // CO-16: 502 -> Thử lại -> 401 -> đăng nhập lại cùng tài khoản -> mở lại modal -> Thử lại -> 200
  await runCheckOutScenario('CO-16 (502 -> Thử lại -> 401 -> đăng nhập lại -> Thử lại -> 200)', {
    reservationId: 'res-co-16',
    reservationCode: 'CO16',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-co-16') }),
    onCheckOut: (attempt) => {
      if (attempt === 1) return { status: 502, json: { code: 'PAYMENT_GATEWAY_FAILED', message: 'Cổng thanh toán lỗi.' } };
      if (attempt === 2) return { status: 401, json: { code: 'UNAUTHORIZED', message: 'Phiên đăng nhập đã hết hạn.' } };
      return {
        status: 200,
        json: {
          reservationCode: 'CO16', status: 'CHECKED_OUT',
          invoiceId: 'inv-co-16', invoiceNumber: 'INV-CO16',
          totalAmount: oracleA.totalAmount, amountDue: oracleA.amountDue, roomStatus: 'CLEANING',
        },
      };
    },
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
      const savedBefore401 = await readCoStored(page, 'res-co-16');
      assert.ok(savedBefore401, 'Pending attempt must be stored after 502');

      await dialog.getByRole('button', { name: 'Thử lại' }).click();
      await page.waitForURL(/\/login/);
      const storedAfter401 = await readCoStored(page, 'res-co-16');
      assert.ok(storedAfter401, '401 on retry must keep pending attempt');
      assert.equal(storedAfter401.key, savedBefore401.key);
      assert.equal(storedAfter401.savedAt, savedBefore401.savedAt);
      assert.deepEqual(storedAfter401.payload, savedBefore401.payload);

      await reloginCheckOut(page);
      const reopened = await openCheckOutModal('CO16', '201');
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.equal(requests.checkOut.length, 3);
      assert.equal(new Set(requests.checkOut.map((r) => r.key)).size, 1);
      assert.equal(new Set(requests.checkOut.map((r) => r.rawBody)).size, 1);
      assert.equal(await readCoStored(page, 'res-co-16'), null);
    },
  });

  // CO-17: 401 ngay lần gửi đầu -> đăng nhập lại -> mở lại modal -> Thử lại -> 200
  await runCheckOutScenario('CO-17 (401 lần đầu -> awaitingAuth: true -> đăng nhập lại -> Thử lại -> 200)', {
    reservationId: 'res-co-17',
    reservationCode: 'CO17',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-co-17') }),
    onCheckOut: (attempt) => (attempt === 1
      ? { status: 401, json: { code: 'UNAUTHORIZED', message: 'Phiên đăng nhập đã hết hạn.' } }
      : {
          status: 200,
          json: {
            reservationCode: 'CO17', status: 'CHECKED_OUT',
            invoiceId: 'inv-co-17', invoiceNumber: 'INV-CO17',
            totalAmount: oracleA.totalAmount, amountDue: oracleA.amountDue, roomStatus: 'CLEANING',
          },
        }),
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await page.waitForURL(/\/login/);
      const storedAfter401 = await readCoStored(page, 'res-co-17');
      assert.ok(storedAfter401, 'First-send 401 must keep pending attempt');
      assert.equal(storedAfter401.awaitingAuth, true, 'First-send 401 must set awaitingAuth: true');

      await reloginCheckOut(page);
      const reopened = await openCheckOutModal('CO17', '201');
      await expect(reopened).toContainText('phiên đăng nhập đã hết');
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();

      assert.equal(requests.checkOut.length, 2);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.equal(requests.checkOut[0].rawBody, requests.checkOut[1].rawBody);
      assert.equal(await readCoStored(page, 'res-co-17'), null);
    },
  });

  // CO-20: 401 lần đầu -> đăng nhập lại -> Thử lại -> 409 INVALID_OPERATION_STATE -> xóa, đóng modal, tải lại bàn lễ tân
  await runCheckOutScenario('CO-20 (401 lần đầu -> đăng nhập lại -> 409 INVALID_OPERATION_STATE xóa như lần đầu)', {
    reservationId: 'res-co-20',
    reservationCode: 'CO20',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-co-20') }),
    onCheckOut: (attempt) => (attempt === 1
      ? { status: 401, json: { code: 'UNAUTHORIZED', message: 'Phiên đăng nhập đã hết hạn.' } }
      : { status: 409, json: { code: 'INVALID_OPERATION_STATE', message: 'Đơn đã được check-out trước đó.' } }),
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await reloginCheckOut(page);
      const reopened = await openCheckOutModal('CO20', '201');
      const getBefore = requests.reservationsGet;
      const retryBtn = reopened.getByRole('button', { name: 'Thử lại' });
      await expect(retryBtn).toBeVisible();
      const reloadPromise = page.waitForResponse((response) => new URL(response.url()).pathname === '/api/reservations');
      await retryBtn.click();
      await expect(reopened).toBeHidden();
      await reloadPromise;
      assert.ok(requests.reservationsGet > getBefore);
      assert.equal(requests.checkOut.length, 2);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.equal(requests.checkOut[0].rawBody, requests.checkOut[1].rawBody);
      assert.equal(await readCoStored(page, 'res-co-20'), null);
    },
  });

  // CO-21: 401 lần đầu -> đăng nhập lại -> Thử lại mất mạng -> Thử lại 409 INVALID_OPERATION_STATE (giữ) -> Thử lại -> 200
  await runCheckOutScenario('CO-21 (401 lần đầu -> đăng nhập lại -> mất mạng -> 409 INVALID_OPERATION_STATE giữ -> 200)', {
    reservationId: 'res-co-21',
    reservationCode: 'CO21',
    onInterimBalance: () => ({ status: 200, json: oracleToInterimBalance('A', 'res-co-21') }),
    onCheckOut: (attempt) => {
      if (attempt === 1) return { status: 401, json: { code: 'UNAUTHORIZED', message: 'Hết phiên.' } };
      if (attempt === 2) return { abort: true };
      if (attempt === 3) return { status: 409, json: { code: 'INVALID_OPERATION_STATE', message: 'Trạng thái đơn thay đổi.' } };
      return {
        status: 200,
        json: {
          reservationCode: 'CO21', status: 'CHECKED_OUT',
          invoiceId: 'inv-co-21', invoiceNumber: 'INV-CO21',
          totalAmount: oracleA.totalAmount, amountDue: oracleA.amountDue, roomStatus: 'CLEANING',
        },
      };
    },
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await reloginCheckOut(page);
      const reopened = await openCheckOutModal('CO21', '201');
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(reopened.getByRole('alert')).toContainText('Không kết nối được máy chủ');
      const storedAfterAbort = await readCoStored(page, 'res-co-21');
      assert.ok(storedAfterAbort, 'Must keep attempt after network abort');
      assert.equal(storedAfterAbort.awaitingAuth, undefined, 'awaitingAuth must be cleared once uncertain');

      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(reopened).toBeVisible();
      await expect(reopened.getByRole('button', { name: 'Thử lại' })).toBeVisible();
      assert.ok(await readCoStored(page, 'res-co-21'), '409 after network abort must keep attempt');

      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
      assert.equal(requests.checkOut.length, 4);
      assert.equal(new Set(requests.checkOut.map((r) => r.key)).size, 1);
      assert.equal(new Set(requests.checkOut.map((r) => r.rawBody)).size, 1);
      assert.equal(await readCoStored(page, 'res-co-21'), null);
    },
  });

  // CO-18: Timeout trước bước (2) -> số dư đổi 3.302.000 -> Thử lại -> 422 INVALID_PAYMENT_AMOUNT -> tải số dư mới -> lễ tân xác nhận -> 200
  const oracleCo18Updated = oracleToInterimBalance('A', 'res-co-18', {
    extraServicesTotal: 250000, taxableAmount: 3820000, vatAmount: 382000, totalAmount: 4202000, amountDue: 3302000,
  });
  await runCheckOutScenario('CO-18 (504 -> Thử lại -> 422 INVALID_PAYMENT_AMOUNT -> tải số dư mới -> xác nhận -> 200)', {
    reservationId: 'res-co-18',
    reservationCode: 'CO18',
    onInterimBalance: (attempt) => ({
      status: 200,
      json: attempt === 1 ? oracleToInterimBalance('A', 'res-co-18') : oracleCo18Updated,
    }),
    onCheckOut: (attempt) => {
      if (attempt === 1) return { status: 504, json: { code: 'PAYMENT_GATEWAY_TIMEOUT', message: 'Timeout.' } };
      if (attempt === 2) return { status: 422, json: { code: 'INVALID_PAYMENT_AMOUNT', message: 'Số tiền không khớp số dư mới.' } };
      return {
        status: 200,
        json: {
          reservationCode: 'CO18', status: 'CHECKED_OUT',
          invoiceId: 'inv-co-18', invoiceNumber: 'INV-CO18',
          totalAmount: oracleCo18Updated.totalAmount, amountDue: oracleCo18Updated.amountDue, roomStatus: 'CLEANING',
        },
      };
    },
    verify: async ({ page, dialog, requests }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();

      const ibBefore422 = requests.interimBalance.length;
      await dialog.getByRole('button', { name: 'Thử lại' }).click();
      await expect(dialog.getByText('Thu thêm của khách: 3.302.000 đ')).toBeVisible();
      assert.equal(await readCoStored(page, 'res-co-18'), null, '422 INVALID_PAYMENT_AMOUNT must clear storage');
      assert.equal(requests.interimBalance.length, ibBefore422 + 1, 'Must refetch interim-balance exactly once');
      assert.equal(requests.checkOut.length, 2, 'Must not auto-send after 422');
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.equal(requests.checkOut[0].rawBody, '{"paymentAmount":3247000}');
      assert.equal(requests.checkOut[1].rawBody, '{"paymentAmount":3247000}');

      await dialog.getByRole('button', { name: 'Thu 3.302.000 đ và check-out' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
      assert.equal(requests.checkOut.length, 3);
      assert.notEqual(requests.checkOut[2].key, requests.checkOut[0].key);
      assert.equal(requests.checkOut[2].rawBody, '{"paymentAmount":3302000}');
      assert.equal(await readCoStored(page, 'res-co-18'), null);
    },
  });

  // CO-19: Hồi quy đã thu tiền nhưng bước (4) lỗi 500 -> số dư đổi 3.302.000 -> đóng & mở lại -> Thử lại vẫn gửi 3.247.000 -> 200
  const oracleCo19Updated = oracleToInterimBalance('A', 'res-co-19', {
    extraServicesTotal: 250000, taxableAmount: 3820000, vatAmount: 382000, totalAmount: 4202000, amountDue: 3302000,
  });
  await runCheckOutScenario('CO-19 (500 sau khi thu 3.247.000 -> đóng/mở lại khi số dư đổi -> vẫn gửi 3.247.000 -> 200)', {
    reservationId: 'res-co-19',
    reservationCode: 'CO19',
    onInterimBalance: (attempt) => ({
      status: 200,
      json: attempt === 1 ? oracleToInterimBalance('A', 'res-co-19') : oracleCo19Updated,
    }),
    onCheckOut: (attempt) => (attempt === 1
      ? { status: 500, json: { message: 'Lỗi ghi hóa đơn.' } }
      : {
          status: 200,
          json: {
            reservationCode: 'CO19', status: 'CHECKED_OUT',
            invoiceId: 'inv-co-19', invoiceNumber: 'INV-CO19',
            totalAmount: oracleA.totalAmount, amountDue: oracleA.amountDue, roomStatus: 'CLEANING',
          },
        }),
    verify: async ({ page, dialog, requests, openCheckOutModal }) => {
      await dialog.getByRole('button', { name: 'Thu 3.247.000 đ và check-out' }).click();
      await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
      await dialog.getByRole('button', { name: 'Hủy', exact: true }).click();
      await expect(dialog).toBeHidden();

      const reopened = await openCheckOutModal('CO19', '201');
      await expect(reopened).toContainText('3.247.000 đ');
      await reopened.getByRole('button', { name: 'Thử lại' }).click();
      await expect(page.getByRole('dialog', { name: /Check-out thành công/ })).toBeVisible();
      assert.equal(requests.checkOut.length, 2);
      assert.equal(requests.checkOut[0].key, requests.checkOut[1].key);
      assert.equal(requests.checkOut[1].rawBody, '{"paymentAmount":3247000}');
      assert.equal(requests.checkOut.some((r) => r.rawBody.includes('3302000')), false);
      assert.equal(await readCoStored(page, 'res-co-19'), null);
    },
  });
}

try {
  const page = await browser.newPage();
  await page.goto(`${appUrl}/login`);
  await page.evaluate(async () => {
    const React = await import('/node_modules/.vite/deps/react.js');
    const client = await import('/node_modules/.vite/deps/react-dom_client.js');
    const createRoot = client.createRoot ?? client.default.createRoot;
    const { CheckInModal } = await import('/src/features/f04-check-in-out/components/CheckInModal.tsx');
    const { CheckOutModal } = await import('/src/features/f04-check-in-out/components/CheckOutModal.tsx');
    const { stayService } = await import('/src/api/services/stay.service.ts');
    const { BookingForm } = await import('/src/features/f03-reservations/components/BookingForm.tsx');
    const { NotificationProvider } = await import('/src/app/providers/NotificationProvider.tsx');
    const { AuthProvider } = await import('/src/app/providers/AuthProvider.tsx');
    const { QueryProvider } = await import('/src/app/providers/QueryProvider.tsx');
    const { reservationService } = await import('/src/api/services/reservation.service.ts');
    const host = document.createElement('div');
    document.body.replaceChildren(host);
    const root = createRoot(host);
    window.stayTestCalls = [];
    stayService.checkIn = async (id, roomId, key) => {
      window.stayTestCalls.push({ id, roomId, key });
      throw new Error('Thử lại check-in');
    };
    stayService.getInterimBalance = async (id) => ({
      reservationId: id,
      asOf: '2026-12-21T07:00:00Z',
      roomCharge: 1200000,
      holidaySurcharge: 0,
      earlyCheckInSurcharge: 0,
      lateCheckOutSurcharge: 0,
      extraAdultSurcharge: 0,
      extraChildSurcharge: 0,
      discount: 0,
      serviceFeeBase: 1200000,
      serviceFee: 60000,
      extraServicesTotal: 0,
      taxableAmount: 1260000,
      vatAmount: 126000,
      totalAmount: 1386000,
      depositPaid: 360000,
      amountDue: 1026000,
    });
    stayService.checkOut = async (id, payload, key) => {
      window.stayTestCalls.push({ id, payload, key });
      const err = new Error('Thử lại check-out');
      err.status = 502;
      throw err;
    };
    const createElement = React.createElement ?? React.default.createElement;
    function CheckInHarness(props) {
      const [pendingAttempts, setPendingAttempts] = (React.useState ?? React.default.useState)([]);
      return createElement(CheckInModal, {
        ...props,
        pendingAttempts,
        onAttemptChange: (attempt, keep) => {
          setPendingAttempts(keep ? [attempt] : []);
          return true;
        },
      });
    }
    window.renderStayTest = (type, id, roomId = 'room-' + id) => {
      const reservation = {
        id, roomId, roomNumber: id, status: 'CONFIRMED',
        guestInfo: { fullName: 'Khách thử nghiệm' },
        checkInDate: '2026-12-15', checkOutDate: '2026-12-16',
        totalPrice: 1200000, snapNightlyRate: 600000,
      };
      root.render(
        createElement(
          QueryProvider,
          null,
          createElement(
            NotificationProvider,
            null,
            createElement(type === 'check-in' ? CheckInHarness : CheckOutModal, {
              key: `${type}-${id}-${roomId}`,
              isOpen: true, reservation, onClose: () => {}, onSuccess: () => {},
            }),
          ),
        ),
      );
    };
    window.bookingClosed = 0;
    window.cancelOnRealApi = async () => {
      try {
        return JSON.stringify(await reservationService.cancelReservation('reservation-id', 'key'));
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
      const createElement = React.createElement ?? React.default.createElement;
      root.render(createElement(QueryProvider, null, createElement(NotificationProvider, null,
        createElement(AuthProvider, null, createElement(BookingForm, {
          key: failure + String(editing), rooms: [], isOpen: true, initialReservation: reservation,
          onClose: () => { window.bookingClosed++; }, onReservationsChanged: () => {},
        })))));
    };
  });

  if (!useMock) {
    await verifyFrontDesk();
    await verifyCheckOutRealApi();
    await page.evaluate(() => window.renderBookingTest(true));
    const bookingForm = page.locator('#create-reservation-form');
    await bookingForm.waitFor();
    assert.equal(await bookingForm.locator('fieldset').getAttribute('disabled'), '', 'Editing must be disabled for the real API');
    assert.equal(await page.getByRole('button', { name: 'Lưu thay đổi' }).isDisabled(), true);
    // FE-05 bật hủy đơn với API thật: request mang Idempotency-Key, phản hồi được ánh xạ nguyên số tiền từ API.
    const cancelHeaders = [];
    await page.route('**/api/reservations/reservation-id/cancel', (route) => {
      const cors = { 'access-control-allow-origin': '*', 'access-control-allow-headers': 'authorization,content-type,idempotency-key' };
      if (route.request().method() === 'OPTIONS') return route.fulfill({ status: 204, headers: cors });
      cancelHeaders.push(route.request().headers()['idempotency-key']);
      return route.fulfill({
        status: 200, headers: cors, contentType: 'application/json',
        body: JSON.stringify({ reservationId: 'reservation-id', status: 'CANCELLED', refundAmount: 185186, depositPaid: 185185, depositForfeited: true, cancelledAt: '2026-12-21T03:00:00Z' }),
      });
    });
    assert.deepEqual(JSON.parse(await page.evaluate(() => window.cancelOnRealApi())), {
      reservationId: 'reservation-id', status: 'CANCELLED', refundAmount: 185186, depositPaid: 185185, depositForfeited: true, cancelledAt: '2026-12-21T03:00:00Z',
    });
    assert.deepEqual(cancelHeaders, ['key'], 'Cancel must send the Idempotency-Key once');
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
    console.log('PASS: real API check-out FE07-01..09 and remaining guardrails verified.');

    // =========================================================================
    // PR #37 (FE-05) Review: Cancel & Reschedule Idempotency (RA-01 .. RA-11)
    // =========================================================================
    const raFilter = process.env.RA_ONLY
      ? new Set(process.env.RA_ONLY.split(',').map((s) => s.trim()).filter(Boolean))
      : null;

    async function runReservationActionScenario(code, config) {
      if (raFilter && !raFilter.has(code)) return;
      const raPage = await browser.newPage({ viewport: { width: 1280, height: 900 } });
      const baseTime = config.clockStartMs;
      if (typeof baseTime === 'number') {
        await raPage.clock.install({ time: baseTime });
      }
      await raPage.addInitScript(() => {
        if (!localStorage.getItem('token')) {
          localStorage.setItem('token', 'test-token');
        }
        if (!localStorage.getItem('currentUser')) {
          localStorage.setItem('currentUser', JSON.stringify({
            id: 'receptionist',
            username: 'letan01',
            fullName: 'Lễ tân',
            role: 'RECEPTIONIST',
            isActive: true,
          }));
        }
      });

      const reservations = config.reservations.map((item) => ({
        bookingType: 'NIGHTLY',
        roomTypeId: 'rt-standard',
        roomTypeName: 'Standard',
        roomId: null,
        assignedRoomId: null,
        roomNumber: null,
        guestName: 'Nguyễn Văn Khách',
        guestPhone: '0901234567',
        guestEmail: 'khach@example.com',
        checkInDate: '2027-06-15',
        checkOutDate: '2027-06-17',
        status: 'CONFIRMED',
        totalPrice: 1200000,
        depositRequired: 360000,
        depositPaid: 360000,
        snapNightlyRate: 600000,
        snapDepositRatePercent: 30,
        snapServiceFeeRatePercent: 5,
        snapVatRatePercent: 10,
        ...item,
      }));

      const requests = { cancel: [], reschedule: [] };

      await raPage.route((url) => url.pathname.startsWith('/api/'), async (route) => {
        const request = route.request();
        const pathname = new URL(request.url()).pathname;
        const headers = {
          'access-control-allow-origin': '*',
          'access-control-allow-headers': 'authorization,content-type,idempotency-key',
          'access-control-allow-methods': 'GET,POST,PUT,DELETE,OPTIONS',
        };
        const reply = (json, status = 200) => route.fulfill({ status, headers, json });
        if (request.method() === 'OPTIONS') return route.fulfill({ status: 204, headers });
        if (pathname.endsWith('/auth/login') && request.method() === 'POST') {
          // Đăng nhập lại cùng tài khoản sau 401 (RA-16, RA-17).
          return reply({
            token: 'test-token-relogin',
            user: { id: 'receptionist', username: 'letan01', fullName: 'Lễ tân', role: 'RECEPTIONIST', active: true },
          });
        }
        if (pathname.endsWith('/rooms')) return reply([]);
        if (pathname.endsWith('/room-types')) {
          return reply([{ id: 'rt-standard', name: 'Standard', baseNightlyRate: 600000, maxCapacity: 2 }]);
        }
        if (pathname.endsWith('/reservations') && request.method() === 'GET') {
          return reply(reservations);
        }

        const cancelMatch = pathname.match(/\/reservations\/([^/]+)\/cancel$/);
        if (cancelMatch && request.method() === 'POST') {
          const targetId = cancelMatch[1];
          const key = request.headers()['idempotency-key'] ?? '';
          const rawBody = request.postData() ?? '';
          requests.cancel.push({ reservationId: targetId, key, rawBody });
          const outcome = config.onCancel?.(requests.cancel.length, targetId, key);
          if (outcome?.abort) {
            // applied: máy chủ đã hủy xong nhưng phản hồi bị mất trên đường về (RA-13).
            if (outcome.applied) {
              const target = reservations.find((r) => r.id === targetId);
              if (target) target.status = 'CANCELLED';
            }
            return route.abort('failed');
          }
          if ((outcome?.status ?? 200) >= 200 && (outcome?.status ?? 200) < 300) {
            const target = reservations.find((r) => r.id === targetId);
            if (target) target.status = 'CANCELLED';
          }
          return reply(outcome?.json ?? {}, outcome?.status ?? 200);
        }

        const rescheduleMatch = pathname.match(/\/reservations\/([^/]+)\/reschedule$/);
        if (rescheduleMatch && request.method() === 'PUT') {
          const targetId = rescheduleMatch[1];
          const key = request.headers()['idempotency-key'] ?? '';
          const rawBody = request.postData() ?? '';
          requests.reschedule.push({ reservationId: targetId, key, rawBody });
          const outcome = config.onReschedule?.(requests.reschedule.length, targetId, key, rawBody);
          if (outcome?.abort) return route.abort('failed');
          return reply(outcome?.json ?? {}, outcome?.status ?? 200);
        }

        return reply({}, 200);
      });

      const openRowAction = async (reservationCode, actionLabel) => {
        const row = raPage.locator('tbody tr').filter({ hasText: reservationCode });
        await expect(row).toBeVisible();
        await row.getByRole('button', { name: actionLabel }).click();
      };

      try {
        await raPage.goto(`${appUrl}/reservations`);
        await expect(raPage.getByRole('heading', { name: 'Quản lý đặt phòng' })).toBeVisible();
        const summary = await config.verify({ page: raPage, requests, openRowAction });
        console.log(`PASS: ${code} (${summary})`);
      } finally {
        await raPage.close();
      }
    }

    const RA_STORAGE_KEY = 'hms.pendingReservationActions.v1.receptionist';

    // RA-01: Hủy 504 -> đóng -> mở lại -> Thử lại -> 200
    await runReservationActionScenario('RA-01', {
      reservations: [{ id: 'ra-01', reservationCode: 'RA01' }],
      onCancel: (attempt) => (attempt === 1
        ? { status: 504, json: { code: 'GATEWAY_TIMEOUT', message: 'Cổng thanh toán hết thời gian chờ.' } }
        : {
            status: 200,
            json: {
              reservationId: 'ra-01',
              status: 'CANCELLED',
              refundAmount: 185186,
              depositPaid: 185185,
              depositForfeited: true,
              cancelledAt: '2026-12-21T04:00:00Z',
            },
          }),
      verify: async ({ page, requests, openRowAction }) => {
        await openRowAction('RA01', 'Hủy đơn');
        let dialog = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn RA01/ });
        await dialog.getByRole('button', { name: 'Xác nhận Hủy phòng' }).click();
        await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
        await dialog.getByRole('button', { name: 'Giữ đơn' }).click();
        await expect(dialog).toBeHidden();

        await openRowAction('RA01', 'Hủy đơn');
        dialog = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn RA01/ });
        await expect(dialog).toContainText('Lần hủy trước chưa có kết quả xác nhận');
        await dialog.getByRole('button', { name: 'Thử lại' }).click();
        await expect(dialog).toBeHidden();
        await expect(page.getByText(/185\.186 đ/)).toBeVisible();

        assert.equal(requests.cancel.length, 2);
        assert.match(requests.cancel[0].key, UUID_V4_RE);
        assert.equal(requests.cancel[0].key, requests.cancel[1].key);
        const stored = await page.evaluate((k) => sessionStorage.getItem(k), RA_STORAGE_KEY);
        assert.equal(stored, null);
        return `2 cancel requests, key=${requests.cancel[0].key}`;
      },
    });

    // RA-02: Đổi lịch "Gỡ mã": 502 -> đóng -> mở lại (khóa ô & hiện đúng body) -> Thử lại -> 200
    await runReservationActionScenario('RA-02', {
      reservations: [{
        id: 'ra-02',
        reservationCode: 'RA02',
        snapVoucherCode: 'SALE10',
        snapVoucherType: 'PERCENT',
        snapVoucherValue: 10,
      }],
      onReschedule: (attempt) => (attempt === 1
        ? { status: 502, json: { code: 'PAYMENT_GATEWAY_FAILED', message: 'Cổng thanh toán lỗi.' } }
        : {
            status: 200,
            json: {
              id: 'ra-02',
              reservationCode: 'RA02',
              bookingType: 'NIGHTLY',
              roomTypeId: 'rt-standard',
              roomTypeName: 'Standard',
              guestName: 'Nguyễn Văn Khách',
              guestPhone: '0901234567',
              checkInDate: '2027-06-15',
              checkOutDate: '2027-06-18',
              status: 'CONFIRMED',
              depositRequired: 540000,
              depositPaid: 540000,
              assignedRoomId: null,
              snapVoucherCode: null,
            },
          }),
      verify: async ({ page, requests, openRowAction }) => {
        await openRowAction('RA02', 'Đổi lịch');
        let dialog = page.getByRole('dialog', { name: /Đổi lịch đặt phòng - RA02/ });
        await dialog.locator('button[aria-haspopup="dialog"]').nth(1).click();
        await dialog.getByRole('dialog', { name: 'Chọn ngày' }).getByRole('button', { name: '18', exact: true }).click();
        await dialog.getByRole('radio', { name: 'Gỡ mã' }).check();
        await dialog.getByRole('button', { name: 'Xác nhận đổi lịch' }).click();
        await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
        await dialog.getByRole('button', { name: 'Hủy', exact: true }).click();
        await expect(dialog).toBeHidden();

        await openRowAction('RA02', 'Đổi lịch');
        dialog = page.getByRole('dialog', { name: /Đổi lịch đặt phòng - RA02/ });
        await expect(dialog).toContainText('Lần đổi lịch trước chưa có kết quả xác nhận');
        await expect(dialog.locator('button[aria-haspopup="dialog"]').nth(0)).toBeDisabled();
        await expect(dialog.locator('button[aria-haspopup="dialog"]').nth(1)).toBeDisabled();
        await expect(dialog.locator('button[aria-haspopup="dialog"]').nth(1)).toContainText('18/06/2027');
        const removeRadio = dialog.getByRole('radio', { name: 'Gỡ mã' });
        await expect(removeRadio).toBeChecked();
        await expect(removeRadio).toBeDisabled();
        await dialog.getByRole('button', { name: 'Thử lại' }).click();
        await expect(dialog).toBeHidden();

        assert.equal(requests.reschedule.length, 2);
        assert.match(requests.reschedule[0].key, UUID_V4_RE);
        assert.equal(requests.reschedule[0].key, requests.reschedule[1].key);
        assert.equal(requests.reschedule[0].rawBody, requests.reschedule[1].rawBody);
        assert.ok(requests.reschedule[0].rawBody.includes('"voucherCode":""'), `Expected "voucherCode":"", got ${requests.reschedule[0].rawBody}`);
        return `2 reschedule requests, key=${requests.reschedule[0].key}, body=${requests.reschedule[0].rawBody}`;
      },
    });

    // RA-03: Đổi lịch lỗi mạng -> Thử lại -> 409 CONCURRENT_CONFLICT -> Kiểm tra lại -> 200
    await runReservationActionScenario('RA-03', {
      reservations: [{ id: 'ra-03', reservationCode: 'RA03' }],
      onReschedule: (attempt) => {
        if (attempt === 1) return { abort: true };
        if (attempt === 2) return { status: 409, json: { code: 'CONCURRENT_CONFLICT', message: 'Yêu cầu đang được xử lý.' } };
        return {
          status: 200,
          json: {
            id: 'ra-03',
            reservationCode: 'RA03',
            bookingType: 'NIGHTLY',
            roomTypeId: 'rt-standard',
            roomTypeName: 'Standard',
            guestName: 'Nguyễn Văn Khách',
            guestPhone: '0901234567',
            checkInDate: '2027-06-15',
            checkOutDate: '2027-06-18',
            status: 'CONFIRMED',
            depositRequired: 540000,
            depositPaid: 540000,
            assignedRoomId: null,
          },
        };
      },
      verify: async ({ page, requests, openRowAction }) => {
        await openRowAction('RA03', 'Đổi lịch');
        const dialog = page.getByRole('dialog', { name: /Đổi lịch đặt phòng - RA03/ });
        await dialog.locator('button[aria-haspopup="dialog"]').nth(1).click();
        await dialog.getByRole('dialog', { name: 'Chọn ngày' }).getByRole('button', { name: '18', exact: true }).click();
        await dialog.getByRole('button', { name: 'Xác nhận đổi lịch' }).click();
        await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();

        await dialog.getByRole('button', { name: 'Thử lại' }).click();
        await expect(dialog).toBeVisible();
        await expect(dialog.getByRole('button', { name: 'Kiểm tra lại' })).toBeVisible();

        await dialog.getByRole('button', { name: 'Kiểm tra lại' }).click();
        await expect(dialog).toBeHidden();

        assert.equal(requests.reschedule.length, 3);
        assert.equal(requests.reschedule[0].key, requests.reschedule[1].key);
        assert.equal(requests.reschedule[1].key, requests.reschedule[2].key);
        assert.equal(requests.reschedule[0].rawBody, requests.reschedule[1].rawBody);
        assert.equal(requests.reschedule[1].rawBody, requests.reschedule[2].rawBody);
        return `3 reschedule requests, key=${requests.reschedule[0].key}`;
      },
    });

    // RA-04: Hủy 504 -> Thử lại -> 409 CONCURRENT_CONFLICT -> Kiểm tra lại -> 200
    await runReservationActionScenario('RA-04', {
      reservations: [{ id: 'ra-04', reservationCode: 'RA04' }],
      onCancel: (attempt) => {
        if (attempt === 1) return { status: 504, json: { code: 'GATEWAY_TIMEOUT', message: 'Timeout.' } };
        if (attempt === 2) return { status: 409, json: { code: 'CONCURRENT_CONFLICT', message: 'Đang xử lý yêu cầu hủy trước.' } };
        return {
          status: 200,
          json: {
            reservationId: 'ra-04',
            status: 'CANCELLED',
            refundAmount: 360000,
            depositPaid: 0,
            depositForfeited: false,
            cancelledAt: '2026-12-21T04:00:00Z',
          },
        };
      },
      verify: async ({ page, requests, openRowAction }) => {
        await openRowAction('RA04', 'Hủy đơn');
        const dialog = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn RA04/ });
        await dialog.getByRole('button', { name: 'Xác nhận Hủy phòng' }).click();
        await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();

        await dialog.getByRole('button', { name: 'Thử lại' }).click();
        await expect(dialog).toBeVisible();
        await expect(dialog.getByRole('button', { name: 'Kiểm tra lại' })).toBeVisible();

        await dialog.getByRole('button', { name: 'Kiểm tra lại' }).click();
        await expect(dialog).toBeHidden();

        assert.equal(requests.cancel.length, 3);
        assert.equal(requests.cancel[0].key, requests.cancel[1].key);
        assert.equal(requests.cancel[1].key, requests.cancel[2].key);
        return `3 cancel requests, key=${requests.cancel[0].key}`;
      },
    });

    // RA-05: Hủy, lần gửi đầu nhận 409 CONCURRENT_CONFLICT -> đóng modal, xóa bản ghi, gửi lại dùng key mới
    await runReservationActionScenario('RA-05', {
      reservations: [{ id: 'ra-05', reservationCode: 'RA05' }],
      onCancel: (attempt) => (attempt === 1
        ? { status: 409, json: { code: 'CONCURRENT_CONFLICT', message: 'Đơn đang bị thao tác đồng thời.' } }
        : {
            status: 200,
            json: {
              reservationId: 'ra-05',
              status: 'CANCELLED',
              refundAmount: 360000,
              depositPaid: 0,
              depositForfeited: false,
              cancelledAt: '2026-12-21T04:00:00Z',
            },
          }),
      verify: async ({ page, requests, openRowAction }) => {
        // Quy tắc chốt ở PR #37: 409 CONCURRENT_CONFLICT ngay lần đầu vẫn giữ key (lỗi khóa lạc quan ở bước lưu có thể
        // xảy ra sau khi đã ghi giao dịch tiền), modal không đóng, "Kiểm tra lại" gửi cùng key.
        await openRowAction('RA05', 'Hủy đơn');
        const dialog = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn RA05/ });
        await dialog.getByRole('button', { name: 'Xác nhận Hủy phòng' }).click();
        await expect(dialog.getByRole('button', { name: 'Kiểm tra lại' })).toBeVisible();
        const storedAfter409 = JSON.parse(await page.evaluate((k) => sessionStorage.getItem(k), RA_STORAGE_KEY) || '[]');
        assert.equal(storedAfter409.length, 1);
        assert.equal(storedAfter409[0].key, requests.cancel[0].key);

        await dialog.getByRole('button', { name: 'Kiểm tra lại' }).click();
        await expect(dialog).toBeHidden();

        assert.equal(requests.cancel.length, 2);
        assert.equal(requests.cancel[0].key, requests.cancel[1].key);
        assert.equal(await page.evaluate((k) => sessionStorage.getItem(k), RA_STORAGE_KEY), null);
        return `2 cancel requests, same key=${requests.cancel[0].key}`;
      },
    });

    // RA-06: Đổi lịch lỗi mạng -> F5 -> mở lại -> Thử lại -> 200
    await runReservationActionScenario('RA-06', {
      reservations: [{ id: 'ra-06', reservationCode: 'RA06' }],
      onReschedule: (attempt) => (attempt === 1
        ? { abort: true }
        : {
            status: 200,
            json: {
              id: 'ra-06',
              reservationCode: 'RA06',
              bookingType: 'NIGHTLY',
              roomTypeId: 'rt-standard',
              roomTypeName: 'Standard',
              guestName: 'Nguyễn Văn Khách',
              guestPhone: '0901234567',
              checkInDate: '2027-06-15',
              checkOutDate: '2027-06-18',
              status: 'CONFIRMED',
              depositRequired: 540000,
              depositPaid: 540000,
              assignedRoomId: null,
            },
          }),
      verify: async ({ page, requests, openRowAction }) => {
        await openRowAction('RA06', 'Đổi lịch');
        let dialog = page.getByRole('dialog', { name: /Đổi lịch đặt phòng - RA06/ });
        await dialog.locator('button[aria-haspopup="dialog"]').nth(1).click();
        await dialog.getByRole('dialog', { name: 'Chọn ngày' }).getByRole('button', { name: '18', exact: true }).click();
        await dialog.getByRole('button', { name: 'Xác nhận đổi lịch' }).click();
        await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();

        await page.reload();
        await expect(page.getByRole('heading', { name: 'Quản lý đặt phòng' })).toBeVisible();
        await openRowAction('RA06', 'Đổi lịch');
        dialog = page.getByRole('dialog', { name: /Đổi lịch đặt phòng - RA06/ });
        await expect(dialog).toContainText('Lần đổi lịch trước chưa có kết quả xác nhận');
        await dialog.getByRole('button', { name: 'Thử lại' }).click();
        await expect(dialog).toBeHidden();

        assert.equal(requests.reschedule.length, 2);
        assert.equal(requests.reschedule[0].key, requests.reschedule[1].key);
        assert.equal(requests.reschedule[0].rawBody, requests.reschedule[1].rawBody);
        return `2 reschedule requests across F5, key=${requests.reschedule[0].key}`;
      },
    });

    // RA-07: Hủy 502 -> Thử lại -> 409 INVALID_OPERATION_STATE -> xóa bản ghi, hiện message, lần sau key mới
    await runReservationActionScenario('RA-07', {
      reservations: [{ id: 'ra-07', reservationCode: 'RA07' }],
      onCancel: (attempt) => {
        if (attempt === 1) return { status: 502, json: { code: 'PAYMENT_GATEWAY_FAILED', message: 'Gateway lỗi.' } };
        if (attempt === 2) return { status: 409, json: { code: 'INVALID_OPERATION_STATE', message: 'Đơn đang có giao dịch tiền chưa hoàn tất; hãy thử lại thao tác đó trước.' } };
        return {
          status: 200,
          json: {
            reservationId: 'ra-07',
            status: 'CANCELLED',
            refundAmount: 360000,
            depositPaid: 0,
            depositForfeited: false,
            cancelledAt: '2026-12-21T04:00:00Z',
          },
        };
      },
      verify: async ({ page, requests, openRowAction }) => {
        await openRowAction('RA07', 'Hủy đơn');
        let dialog = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn RA07/ });
        await dialog.getByRole('button', { name: 'Xác nhận Hủy phòng' }).click();
        await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();

        // Quy tắc chốt ở PR #37 (đổi kỳ vọng RA-07): thử lại nhận 409 INVALID_OPERATION_STATE vẫn giữ key, body, savedAt.
        await dialog.getByRole('button', { name: 'Thử lại' }).click();
        await expect(dialog).toBeVisible();
        await expect(dialog).toContainText('Đơn đang có giao dịch tiền chưa hoàn tất');
        await expect(dialog).toContainText(/đối soát/);
        const storedAfter409 = JSON.parse(await page.evaluate((k) => sessionStorage.getItem(k), RA_STORAGE_KEY) || '[]');
        assert.equal(storedAfter409.length, 1);
        assert.equal(storedAfter409[0].key, requests.cancel[0].key);
        await dialog.getByRole('button', { name: 'Giữ đơn' }).click();

        await openRowAction('RA07', 'Hủy đơn');
        dialog = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn RA07/ });
        await dialog.getByRole('button', { name: 'Thử lại' }).click();
        await expect(dialog).toBeHidden();

        assert.equal(requests.cancel.length, 3);
        assert.equal(new Set(requests.cancel.map((r) => r.key)).size, 1, 'All three cancel requests must share the key');
        return `3 cancel requests, same key=${requests.cancel[0].key}`;
      },
    });

    // RA-08: Đổi lịch 502, biên trong +24h - 1ms vẫn gửi cùng key, biên đúng +24h chặn gửi & xóa bản ghi
    const RA08_START = Date.UTC(2026, 11, 21, 10, 0, 0, 0);
    const TTL_24H_MS = 24 * 60 * 60 * 1000;
    await runReservationActionScenario('RA-08', {
      clockStartMs: RA08_START,
      reservations: [{ id: 'ra-08', reservationCode: 'RA08' }],
      onReschedule: () => ({ status: 502, json: { code: 'PAYMENT_GATEWAY_FAILED', message: 'Gateway lỗi.' } }),
      verify: async ({ page, requests, openRowAction }) => {
        await openRowAction('RA08', 'Đổi lịch');
        const dialog = page.getByRole('dialog', { name: /Đổi lịch đặt phòng - RA08/ });
        await dialog.getByRole('button', { name: 'Xác nhận đổi lịch' }).click();
        await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
        assert.equal(requests.reschedule.length, 1);

        const savedAt = await page.evaluate((k) => {
          const list = JSON.parse(sessionStorage.getItem(k) || '[]');
          return list[0]?.savedAt;
        }, RA_STORAGE_KEY);
        assert.equal(typeof savedAt, 'number', 'savedAt must be persisted');

        // Biên trong: savedAt + 24h - 1ms -> vẫn gửi cùng key
        await page.clock.setFixedTime(savedAt + TTL_24H_MS - 1);
        await dialog.getByRole('button', { name: 'Thử lại' }).click();
        await expect.poll(() => requests.reschedule.length).toBe(2);
        assert.equal(requests.reschedule[0].key, requests.reschedule[1].key);

        // Đúng mốc savedAt + 24h -> không gửi request mới, báo quá 24 giờ, xóa bản ghi
        await page.clock.setFixedTime(savedAt + TTL_24H_MS);
        await dialog.getByRole('button', { name: 'Thử lại' }).click();
        await expect(dialog.getByRole('alert')).toContainText('quá 24 giờ');
        assert.equal(requests.reschedule.length, 2, 'Expired attempt must not send a new request');
        const storedAfter = await page.evaluate((k) => sessionStorage.getItem(k), RA_STORAGE_KEY);
        assert.equal(storedAfter, null);
        return `2 requests before 24h, 0 at +24h, key=${requests.reschedule[0].key}`;
      },
    });

    // RA-09: sessionStorage.setItem ném lỗi, bấm xác nhận hủy 2 lần -> 0 request; khôi phục -> gửi 1 request
    await runReservationActionScenario('RA-09', {
      reservations: [{ id: 'ra-09', reservationCode: 'RA09' }],
      onCancel: () => ({
        status: 200,
        json: {
          reservationId: 'ra-09',
          status: 'CANCELLED',
          refundAmount: 360000,
          depositPaid: 0,
          depositForfeited: false,
          cancelledAt: '2026-12-21T04:00:00Z',
        },
      }),
      verify: async ({ page, requests, openRowAction }) => {
        await openRowAction('RA09', 'Hủy đơn');
        const dialog = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn RA09/ });

        await page.evaluate(() => {
          window.__origSetItem = Storage.prototype.setItem;
          Storage.prototype.setItem = function patchedSetItem(k, v) {
            if (this === window.sessionStorage) {
              throw new DOMException('QuotaExceededError', 'QuotaExceededError');
            }
            return window.__origSetItem.call(this, k, v);
          };
        });

        await dialog.getByRole('button', { name: 'Xác nhận Hủy phòng' }).click();
        await expect(dialog.getByRole('alert')).toContainText('Không lưu được');
        await dialog.getByRole('button', { name: 'Xác nhận Hủy phòng' }).click();
        assert.equal(requests.cancel.length, 0, 'Must not send when sessionStorage write fails');

        await page.evaluate(() => {
          if (window.__origSetItem) {
            Storage.prototype.setItem = window.__origSetItem;
          }
        });

        await dialog.getByRole('button', { name: 'Xác nhận Hủy phòng' }).click();
        await expect(dialog).toBeHidden();
        assert.equal(requests.cancel.length, 1);
        return `0 requests while storage blocked, 1 after restore, key=${requests.cancel[0].key}`;
      },
    });

    // RA-10: Đơn A có cancel pending; mở Đổi lịch của A bị chặn; đơn B hủy bình thường với key riêng
    await runReservationActionScenario('RA-10', {
      reservations: [
        { id: 'ra-10-a', reservationCode: 'RA10A' },
        { id: 'ra-10-b', reservationCode: 'RA10B' },
      ],
      onCancel: (_attempt, targetId) => (targetId === 'ra-10-a'
        ? { status: 504, json: { code: 'GATEWAY_TIMEOUT', message: 'Timeout A.' } }
        : {
            status: 200,
            json: {
              reservationId: 'ra-10-b',
              status: 'CANCELLED',
              refundAmount: 360000,
              depositPaid: 0,
              depositForfeited: false,
              cancelledAt: '2026-12-21T04:00:00Z',
            },
          }),
      verify: async ({ page, requests, openRowAction }) => {
        await openRowAction('RA10A', 'Hủy đơn');
        const cancelA = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn RA10A/ });
        await cancelA.getByRole('button', { name: 'Xác nhận Hủy phòng' }).click();
        await expect(cancelA.getByRole('button', { name: 'Thử lại' })).toBeVisible();
        await cancelA.getByRole('button', { name: 'Giữ đơn' }).click();

        // Mở Đổi lịch của A -> báo đang chờ, không gửi reschedule
        await openRowAction('RA10A', 'Đổi lịch');
        const rescheduleA = page.getByRole('dialog', { name: /Đổi lịch đặt phòng - RA10A/ });
        await expect(rescheduleA.getByRole('alert')).toContainText('Đơn đang có lần hủy chưa rõ kết quả');
        await expect(rescheduleA.getByRole('button', { name: 'Mở lại hủy đơn' })).toBeVisible();
        await expect(rescheduleA.getByRole('button', { name: 'Xác nhận đổi lịch' })).toHaveCount(0);
        await rescheduleA.getByRole('button', { name: 'Hủy', exact: true }).click();
        assert.equal(requests.reschedule.length, 0);

        // Mở Hủy của đơn B -> hủy bình thường với key riêng
        await openRowAction('RA10B', 'Hủy đơn');
        const cancelB = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn RA10B/ });
        await cancelB.getByRole('button', { name: 'Xác nhận Hủy phòng' }).click();
        await expect(cancelB).toBeHidden();

        assert.equal(requests.cancel.length, 2);
        assert.notEqual(requests.cancel[0].key, requests.cancel[1].key);
        return `A blocked reschedule (0), B cancelled with own key=${requests.cancel[1].key}`;
      },
    });

    // RA-11: Đổi lịch 422 IDEMPOTENCY_PAYLOAD_MISMATCH -> xóa bản ghi, lần sau dùng key mới
    await runReservationActionScenario('RA-11', {
      reservations: [{ id: 'ra-11', reservationCode: 'RA11' }],
      onReschedule: (attempt) => (attempt === 1
        ? { status: 422, json: { code: 'IDEMPOTENCY_PAYLOAD_MISMATCH', message: 'Khóa idempotency đã dùng cho nội dung khác.' } }
        : {
            status: 200,
            json: {
              id: 'ra-11',
              reservationCode: 'RA11',
              bookingType: 'NIGHTLY',
              roomTypeId: 'rt-standard',
              roomTypeName: 'Standard',
              guestName: 'Nguyễn Văn Khách',
              guestPhone: '0901234567',
              checkInDate: '2027-06-15',
              checkOutDate: '2027-06-17',
              status: 'CONFIRMED',
              depositRequired: 360000,
              depositPaid: 360000,
              assignedRoomId: null,
            },
          }),
      verify: async ({ page, requests, openRowAction }) => {
        await openRowAction('RA11', 'Đổi lịch');
        const dialog = page.getByRole('dialog', { name: /Đổi lịch đặt phòng - RA11/ });
        await dialog.getByRole('button', { name: 'Xác nhận đổi lịch' }).click();
        await expect(dialog.getByRole('alert')).toContainText('Khóa idempotency đã dùng cho nội dung khác');
        const storedAfter422 = await page.evaluate((k) => sessionStorage.getItem(k), RA_STORAGE_KEY);
        assert.equal(storedAfter422, null);

        await dialog.getByRole('button', { name: 'Xác nhận đổi lịch' }).click();
        await expect(dialog).toBeHidden();
        assert.equal(requests.reschedule.length, 2);
        assert.notEqual(requests.reschedule[0].key, requests.reschedule[1].key);
        return `2 reschedule requests, keys=${requests.reschedule[0].key} -> ${requests.reschedule[1].key}`;
      },
    });

    // RA-12 (review PR #37 vòng 2, P1): thử lại đổi lịch nhận 409 ROOM_NOT_AVAILABLE. Theo OPEN-47 tiền có thể đã
    // được xử lý; key mới sẽ bị OPEN-49 chặn, nên phải giữ key và body cũ để thử lại.
    await runReservationActionScenario('RA-12', {
      reservations: [{ id: 'ra-12', reservationCode: 'RA12' }],
      onReschedule: (attempt) => {
        if (attempt === 1) return { abort: true };
        if (attempt === 2) return { status: 409, json: { code: 'ROOM_NOT_AVAILABLE', message: 'Không còn phòng trống khả dụng cho khoảng ngày đổi lịch' } };
        return {
          status: 200,
          json: {
            id: 'ra-12', reservationCode: 'RA12', bookingType: 'NIGHTLY', roomTypeId: 'rt-standard', roomTypeName: 'Standard',
            guestName: 'Nguyễn Văn Khách', guestPhone: '0901234567', checkInDate: '2027-06-15', checkOutDate: '2027-06-18',
            status: 'CONFIRMED', depositRequired: 540000, depositPaid: 540000, assignedRoomId: null,
          },
        };
      },
      verify: async ({ page, requests, openRowAction }) => {
        await openRowAction('RA12', 'Đổi lịch');
        const dialog = page.getByRole('dialog', { name: /Đổi lịch đặt phòng - RA12/ });
        await dialog.locator('button[aria-haspopup="dialog"]').nth(1).click();
        await dialog.getByRole('dialog', { name: 'Chọn ngày' }).getByRole('button', { name: '18', exact: true }).click();
        await dialog.getByRole('button', { name: 'Xác nhận đổi lịch' }).click();
        await dialog.getByRole('button', { name: 'Thử lại' }).click();

        await expect(dialog).toBeVisible();
        await expect(dialog).toContainText('Không còn phòng trống khả dụng cho khoảng ngày đổi lịch');
        await expect(dialog).toContainText(/đối soát/);
        await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
        await expect(dialog.locator('button[aria-haspopup="dialog"]').nth(1)).toBeDisabled();
        const stored = JSON.parse(await page.evaluate((k) => sessionStorage.getItem(k), RA_STORAGE_KEY) || '[]');
        assert.equal(stored.length, 1, 'ROOM_NOT_AVAILABLE on retry must keep the pending attempt');
        assert.equal(stored[0].key, requests.reschedule[0].key);

        await dialog.getByRole('button', { name: 'Thử lại' }).click();
        await expect(dialog).toBeHidden();
        assert.equal(requests.reschedule.length, 3);
        assert.equal(new Set(requests.reschedule.map((r) => r.key)).size, 1, 'All three reschedule requests must share the key');
        assert.equal(new Set(requests.reschedule.map((r) => r.rawBody)).size, 1, 'All three reschedule requests must share the body');
        assert.equal(await page.evaluate((k) => sessionStorage.getItem(k), RA_STORAGE_KEY), null);
        return `3 reschedule requests, key=${requests.reschedule[0].key}`;
      },
    });

    // RA-13 (review PR #37 vòng 2, P2): máy chủ đã hủy nhưng phản hồi mất; F5 thấy đơn CANCELLED. Phải còn nút
    // "Kiểm tra kết quả hủy" gửi lại bằng key đã lưu để lấy số tiền hoàn (BR-90 replay). Đơn CANCELLED khác thì không có nút.
    await runReservationActionScenario('RA-13', {
      reservations: [
        { id: 'ra-13', reservationCode: 'RA13' },
        { id: 'ra-13b', reservationCode: 'RB13', status: 'CANCELLED', depositPaid: 0 },
      ],
      onCancel: (attempt) => (attempt === 1
        ? { abort: true, applied: true }
        : {
            status: 200,
            json: {
              reservationId: 'ra-13', status: 'CANCELLED', refundAmount: 185186, depositPaid: 185185,
              depositForfeited: true, cancelledAt: '2026-12-21T04:00:00Z',
            },
          }),
      verify: async ({ page, requests, openRowAction }) => {
        await openRowAction('RA13', 'Hủy đơn');
        let dialog = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn RA13/ });
        await dialog.getByRole('button', { name: 'Xác nhận Hủy phòng' }).click();
        await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();

        await page.reload();
        await expect(page.getByRole('heading', { name: 'Quản lý đặt phòng' })).toBeVisible();
        const row = page.locator('tbody tr').filter({ hasText: 'RA13' });
        await expect(row).toContainText('Đã hủy');
        const otherRow = page.locator('tbody tr').filter({ hasText: 'RB13' });
        await expect(otherRow.getByRole('button', { name: 'Kiểm tra kết quả hủy' })).toHaveCount(0);

        await openRowAction('RA13', 'Kiểm tra kết quả hủy');
        dialog = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn RA13/ });
        await expect(dialog).toContainText('Lần hủy trước chưa có kết quả xác nhận');
        await dialog.getByRole('button', { name: 'Thử lại' }).click();
        await expect(dialog).toBeHidden();
        await expect(page.getByText(/Đã hoàn 185\.186 đ/)).toBeVisible();

        assert.equal(requests.cancel.length, 2);
        assert.equal(requests.cancel[0].key, requests.cancel[1].key, 'Result check must reuse the stored key');
        assert.equal(await page.evaluate((k) => sessionStorage.getItem(k), RA_STORAGE_KEY), null);
        await expect(row.getByRole('button', { name: 'Kiểm tra kết quả hủy' })).toHaveCount(0);
        return `2 cancel requests across F5, key=${requests.cancel[0].key}`;
      },
    });

    // =========================================================================
    // RA-T1..T4 (quy tắc chốt với An Thùy ở PR #37): bảng phân loại phản hồi lỗi × {lần gửi đầu, thử lại}
    // cho hủy và đổi lịch. Thử lại: mọi lỗi đều giữ key, body, savedAt. Lần đầu: chỉ xóa khi hợp đồng BE xác định
    // lỗi xảy ra trước bước tiền. 401 kiểm riêng ở RA-16, RA-17 vì nó đưa về trang đăng nhập.
    // =========================================================================
    const RA_TABLE_RESPONSES = [
      { label: '400', status: 400, code: 'INVALID_REQUEST_BODY', firstKeeps: false },
      { label: '403', status: 403, code: 'FORBIDDEN_ACTION', firstKeeps: false },
      { label: '404', status: 404, code: 'ENTITY_NOT_FOUND', firstKeeps: false },
      { label: '409 INVALID_OPERATION_STATE', status: 409, code: 'INVALID_OPERATION_STATE', firstKeeps: false },
      { label: '409 ROOM_NOT_AVAILABLE', status: 409, code: 'ROOM_NOT_AVAILABLE', firstKeeps: false },
      { label: '409 thiếu code', status: 409, firstKeeps: true },
      { label: '409 CONCURRENT_CONFLICT', status: 409, code: 'CONCURRENT_CONFLICT', firstKeeps: true },
      { label: '409 DUPLICATE_ENTITY', status: 409, code: 'DUPLICATE_ENTITY', firstKeeps: true },
      { label: '422 INVALID_VOUCHER', status: 422, code: 'INVALID_VOUCHER', firstKeeps: false },
      { label: '422 IDEMPOTENCY_PAYLOAD_MISMATCH', status: 422, code: 'IDEMPOTENCY_PAYLOAD_MISMATCH', firstKeeps: false },
      { label: '422 INVALID_PAYMENT_AMOUNT', status: 422, code: 'INVALID_PAYMENT_AMOUNT', firstKeeps: true },
      { label: '422 thiếu code', status: 422, firstKeeps: true },
      { label: '500', status: 500, firstKeeps: true },
      { label: 'mất mạng', abort: true, firstKeeps: true },
    ];

    const raSuccessJson = (action, id, resCode) => (action === 'cancel'
      ? { reservationId: id, status: 'CANCELLED', refundAmount: 360000, depositPaid: 0, depositForfeited: false, cancelledAt: '2026-12-21T04:00:00Z' }
      : {
          id, reservationCode: resCode, bookingType: 'NIGHTLY', roomTypeId: 'rt-standard', roomTypeName: 'Standard',
          guestName: 'Nguyễn Văn Khách', guestPhone: '0901234567', checkInDate: '2027-06-15', checkOutDate: '2027-06-17',
          status: 'CONFIRMED', depositRequired: 360000, depositPaid: 360000, assignedRoomId: null,
        });
    const raLabels = (action) => (action === 'cancel'
      ? { rowButton: 'Hủy đơn', confirm: 'Xác nhận Hủy phòng', close: 'Giữ đơn', dialog: (c) => new RegExp(`Xác Nhận Hủy Đơn ${c}`) }
      : { rowButton: 'Đổi lịch', confirm: 'Xác nhận đổi lịch', close: 'Hủy', dialog: (c) => new RegExp(`Đổi lịch đặt phòng - ${c}`) });
    const readRaStored = async (page, id) => {
      const list = JSON.parse(await page.evaluate((k) => sessionStorage.getItem(k), RA_STORAGE_KEY) || '[]');
      return list.find((item) => item.reservationId === id) ?? null;
    };

    for (const [tableCode, action, phase, prefix] of [
      ['RA-T1', 'cancel', 'first', 'CF'],
      ['RA-T2', 'cancel', 'retry', 'CR'],
      ['RA-T3', 'reschedule', 'first', 'SF'],
      ['RA-T4', 'reschedule', 'retry', 'SR'],
    ]) {
      const rows = RA_TABLE_RESPONSES.map((resp, i) => ({
        ...resp,
        id: `${prefix.toLowerCase()}-${i + 1}`,
        resCode: `${prefix}${String(i + 1).padStart(2, '0')}`,
      }));
      const errorAt = phase === 'first' ? 1 : 2;
      const counts = new Map();
      const outcome = (targetId) => {
        const n = (counts.get(targetId) ?? 0) + 1;
        counts.set(targetId, n);
        const row = rows.find((r) => r.id === targetId);
        if (phase === 'retry' && n === 1) return { status: 502, json: { code: 'PAYMENT_GATEWAY_FAILED', message: 'Cổng thanh toán lỗi.' } };
        if (n === errorAt) {
          if (row.abort) return { abort: true };
          const message = `Lỗi bảng ${row.label}.`;
          return { status: row.status, json: row.code ? { code: row.code, message } : { message } };
        }
        return { status: 200, json: raSuccessJson(action, row.id, row.resCode) };
      };

      await runReservationActionScenario(tableCode, {
        reservations: rows.map((r) => ({ id: r.id, reservationCode: r.resCode })),
        onCancel: action === 'cancel' ? (_n, targetId) => outcome(targetId) : undefined,
        onReschedule: action === 'reschedule' ? (_n, targetId) => outcome(targetId) : undefined,
        verify: async ({ page, requests }) => {
          const labels = raLabels(action);
          const search = page.getByPlaceholder('Tìm kiếm mã, khách hàng...');
          const sentFor = (id) => requests[action].filter((r) => r.reservationId === id);
          const openRow = async (resCode) => {
            await search.fill(resCode);
            const row = page.locator('tbody tr').filter({ hasText: resCode });
            await expect(row).toBeVisible();
            await row.getByRole('button', { name: labels.rowButton, exact: true }).click();
            const dialog = page.getByRole('dialog', { name: labels.dialog(resCode) });
            await expect(dialog).toBeVisible();
            return dialog;
          };
          const closeIfOpen = async (dialog) => {
            if (await dialog.isVisible()) {
              await dialog.getByRole('button', { name: labels.close, exact: true }).click();
              await expect(dialog).toBeHidden();
            }
          };
          // Phản hồi đã xử lý xong khi modal đóng, hoặc nút chính có lại tên và bấm được (Button đang gửi thì bị khóa, mất chữ).
          const actionButtonName = new RegExp(`^(Thử lại|Kiểm tra lại|${labels.confirm})$`);
          const waitSettled = async (dialog) => {
            await expect.poll(async () => {
              if (!(await dialog.isVisible())) return true;
              const button = dialog.getByRole('button', { name: actionButtonName });
              return (await button.count()) > 0 && (await button.first().isEnabled());
            }).toBe(true);
          };

          const mismatches = [];
          for (const row of rows) {
            const expectKeep = phase === 'retry' ? true : row.firstKeeps;
            let dialog = await openRow(row.resCode);
            await dialog.getByRole('button', { name: labels.confirm }).click();
            let savedAtBefore = null;
            if (phase === 'retry') {
              await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
              savedAtBefore = (await readRaStored(page, row.id))?.savedAt ?? null;
              await dialog.getByRole('button', { name: 'Thử lại' }).click();
            }
            await expect.poll(() => sentFor(row.id).length).toBe(errorAt);
            await waitSettled(dialog);

            const stored = await readRaStored(page, row.id);
            const first = sentFor(row.id)[0];
            if ((stored !== null) !== expectKeep) {
              mismatches.push(`${row.label}: cần ${expectKeep ? 'giữ' : 'xóa'} nhưng đã ${stored ? 'giữ' : 'xóa'}`);
              await closeIfOpen(dialog);
              continue;
            }
            if (stored) {
              if (stored.key !== first.key) mismatches.push(`${row.label}: key đổi`);
              if (savedAtBefore !== null && stored.savedAt !== savedAtBefore) mismatches.push(`${row.label}: savedAt đổi`);
              if (action === 'reschedule' && JSON.stringify(stored.body) !== first.rawBody) mismatches.push(`${row.label}: body đổi`);
              // Đóng, mở lại rồi gửi tiếp: phải dùng đúng key và body cũ, nhận 200 thì xóa bản ghi.
              await closeIfOpen(dialog);
              dialog = await openRow(row.resCode);
              await dialog.getByRole('button', { name: /^(Thử lại|Kiểm tra lại)$/ }).click();
              await expect(dialog).toBeHidden();
              const all = sentFor(row.id);
              if (new Set(all.map((r) => r.key)).size !== 1) mismatches.push(`${row.label}: lần gửi tiếp dùng key khác`);
              if (new Set(all.map((r) => r.rawBody)).size !== 1) mismatches.push(`${row.label}: lần gửi tiếp dùng body khác`);
              if (await readRaStored(page, row.id)) mismatches.push(`${row.label}: 200 nhưng chưa xóa bản ghi`);
            } else {
              // Lỗi trước bước tiền ở lần đầu: lần gửi kế tiếp dùng key mới.
              await closeIfOpen(dialog);
              dialog = await openRow(row.resCode);
              await dialog.getByRole('button', { name: labels.confirm }).click();
              await expect(dialog).toBeHidden();
              const all = sentFor(row.id);
              if (all.length !== 2 || all[0].key === all[1].key) mismatches.push(`${row.label}: lần gửi sau không dùng key mới`);
            }
          }
          if (mismatches.length > 0) {
            throw new Error(`${tableCode} (${action}, ${phase}) sai ${mismatches.length} ô: ${mismatches.join('; ')}`);
          }
          return `${rows.length} phản hồi, ${action}, ${phase === 'first' ? 'lần gửi đầu' : 'thử lại sau 502'}`;
        },
      });
    }

    // RA-16 (đổi lịch: 502 -> Thử lại -> 401 -> đăng nhập lại -> 200) và RA-17 (hủy: 401 ngay lần đầu -> đăng nhập lại
    // -> 200). Key, body và savedAt phải giữ nguyên qua trang đăng nhập.
    for (const [code, action, phase] of [['RA-16', 'reschedule', 'retry'], ['RA-17', 'cancel', 'first']]) {
      const id = code.toLowerCase();
      const resCode = code.replace('-', '');
      let n = 0;
      const outcome = () => {
        n += 1;
        if (phase === 'retry' && n === 1) return { status: 502, json: { code: 'PAYMENT_GATEWAY_FAILED', message: 'Cổng thanh toán lỗi.' } };
        if ((phase === 'retry' && n === 2) || (phase === 'first' && n === 1)) {
          return { status: 401, json: { code: 'UNAUTHORIZED', message: 'Phiên đăng nhập đã hết hạn.' } };
        }
        return { status: 200, json: raSuccessJson(action, id, resCode) };
      };
      await runReservationActionScenario(code, {
        reservations: [{ id, reservationCode: resCode }],
        onCancel: action === 'cancel' ? () => outcome() : undefined,
        onReschedule: action === 'reschedule' ? () => outcome() : undefined,
        verify: async ({ page, requests, openRowAction }) => {
          const labels = raLabels(action);
          await openRowAction(resCode, labels.rowButton);
          let dialog = page.getByRole('dialog', { name: labels.dialog(resCode) });
          await dialog.getByRole('button', { name: labels.confirm }).click();
          let savedAtBefore = null;
          if (phase === 'retry') {
            await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeVisible();
            savedAtBefore = (await readRaStored(page, id))?.savedAt ?? null;
            await dialog.getByRole('button', { name: 'Thử lại' }).click();
          }
          await page.waitForURL(/\/login/);
          const stored = await readRaStored(page, id);
          assert.ok(stored, '401 must keep the pending attempt');
          assert.equal(stored.key, requests[action][0].key);
          if (savedAtBefore !== null) assert.equal(stored.savedAt, savedAtBefore);
          if (action === 'reschedule') assert.equal(JSON.stringify(stored.body), requests[action][0].rawBody);

          await page.locator('input[name="username"]').fill('letan01');
          await page.locator('input[type="password"]').fill('Hotel@2026');
          await page.locator('button[type="submit"]').click();
          await page.waitForURL(/\/reservations/);
          await openRowAction(resCode, labels.rowButton);
          dialog = page.getByRole('dialog', { name: labels.dialog(resCode) });
          await dialog.getByRole('button', { name: 'Thử lại' }).click();
          await expect(dialog).toBeHidden();

          const all = requests[action];
          assert.equal(all.length, phase === 'retry' ? 3 : 2);
          assert.equal(new Set(all.map((r) => r.key)).size, 1, 'All requests must share the key across re-login');
          assert.equal(new Set(all.map((r) => r.rawBody)).size, 1, 'All requests must share the body across re-login');
          assert.equal(await readRaStored(page, id), null);
          return `${all.length} ${action} requests across re-login, key=${all[0].key}`;
        },
      });
    }

    // RA-18..20 (review PR #37 vòng 4): 401 ngay lần đầu chỉ là "chờ đăng nhập", chưa phải lần gửi chưa rõ kết quả.
    // Sau khi đăng nhập lại, lần gửi tiếp (cùng key, cùng body) được phân loại như lần gửi đầu: lỗi chắc chắn trước
    // bước tiền thì xóa bản ghi và cho sửa yêu cầu. Nếu lần gửi tiếp lại mơ hồ (mất mạng) thì từ đó giữ như thường.
    const reloginReceptionist = async (page) => {
      await page.waitForURL(/\/login/);
      await page.locator('input[name="username"]').fill('letan01');
      await page.locator('input[type="password"]').fill('Hotel@2026');
      await page.locator('button[type="submit"]').click();
      await page.waitForURL(/\/reservations/);
    };
    const authScenarios = [
      {
        code: 'RA-18', action: 'reschedule',
        steps: ['401', '422-voucher', '200'],
        verify: async ({ page, requests, openRowAction, resCode, id, labels }) => {
          await openRowAction(resCode, labels.rowButton);
          let dialog = page.getByRole('dialog', { name: labels.dialog(resCode) });
          await dialog.getByRole('button', { name: labels.confirm }).click();
          await reloginReceptionist(page);
          const stored = await readRaStored(page, id);
          assert.ok(stored, '401 on the first send must keep the request for after re-login');
          assert.equal(stored.awaitingAuth, true, 'First-send 401 must be stored as awaiting login, not uncertain');

          await openRowAction(resCode, labels.rowButton);
          dialog = page.getByRole('dialog', { name: labels.dialog(resCode) });
          await expect(dialog).toContainText('phiên đăng nhập');
          await dialog.getByRole('button', { name: 'Thử lại' }).click();
          await expect(dialog).toContainText('Lỗi 422 voucher.');
          // Lỗi trước bước tiền ở lần gửi tiếp sau đăng nhập lại: xóa bản ghi, mở khóa ô nhập để sửa yêu cầu.
          await expect(dialog.getByRole('button', { name: labels.confirm })).toBeEnabled();
          await expect(dialog.locator('button[aria-haspopup="dialog"]').nth(1)).toBeEnabled();
          assert.equal(await readRaStored(page, id), null, 'Pre-money 422 after re-login must clear the pending request');
          await dialog.getByRole('button', { name: labels.confirm }).click();
          await expect(dialog).toBeHidden();

          const all = requests.reschedule;
          assert.equal(all.length, 3);
          assert.equal(all[0].key, all[1].key, 'Resend after re-login must reuse the stored key');
          assert.equal(all[0].rawBody, all[1].rawBody, 'Resend after re-login must reuse the stored body');
          assert.notEqual(all[2].key, all[0].key, 'After the pre-money 422 a new request must use a new key');
          return `3 reschedule requests, keys=${all[0].key} -> ${all[2].key}`;
        },
      },
      {
        code: 'RA-19', action: 'cancel',
        steps: ['401', '409-state'],
        verify: async ({ page, requests, openRowAction, resCode, id, labels }) => {
          await openRowAction(resCode, labels.rowButton);
          let dialog = page.getByRole('dialog', { name: labels.dialog(resCode) });
          await dialog.getByRole('button', { name: labels.confirm }).click();
          await reloginReceptionist(page);
          assert.ok(await readRaStored(page, id), '401 on the first send must keep the request for after re-login');

          await openRowAction(resCode, labels.rowButton);
          dialog = page.getByRole('dialog', { name: labels.dialog(resCode) });
          await dialog.getByRole('button', { name: 'Thử lại' }).click();
          await expect(dialog).toBeHidden();
          await expect(page.getByText('Lỗi 409 trạng thái.')).toBeVisible();
          assert.equal(await readRaStored(page, id), null, 'Pre-money 409 after re-login must clear the pending request');
          assert.equal(requests.cancel.length, 2);
          assert.equal(requests.cancel[0].key, requests.cancel[1].key);
          return `2 cancel requests, same key=${requests.cancel[0].key}, cleared after 409`;
        },
      },
      {
        code: 'RA-20', action: 'reschedule',
        steps: ['401', 'abort', '422-voucher', '200'],
        verify: async ({ page, requests, openRowAction, resCode, id, labels }) => {
          await openRowAction(resCode, labels.rowButton);
          let dialog = page.getByRole('dialog', { name: labels.dialog(resCode) });
          await dialog.getByRole('button', { name: labels.confirm }).click();
          await reloginReceptionist(page);

          await openRowAction(resCode, labels.rowButton);
          dialog = page.getByRole('dialog', { name: labels.dialog(resCode) });
          await dialog.getByRole('button', { name: 'Thử lại' }).click();
          await expect.poll(() => requests.reschedule.length).toBe(2);
          await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeEnabled();
          const afterAbort = await readRaStored(page, id);
          assert.ok(afterAbort && !afterAbort.awaitingAuth, 'A lost response after re-login makes the request uncertain');

          // Đã mơ hồ thì 422 cũng phải giữ (quy tắc chung, như RA-16).
          await dialog.getByRole('button', { name: 'Thử lại' }).click();
          await expect(dialog).toContainText('Lỗi 422 voucher.');
          await expect(dialog.getByRole('button', { name: 'Thử lại' })).toBeEnabled();
          assert.ok(await readRaStored(page, id), 'Once uncertain, a 422 must keep the pending request');
          await dialog.getByRole('button', { name: 'Thử lại' }).click();
          await expect(dialog).toBeHidden();

          const all = requests.reschedule;
          assert.equal(all.length, 4);
          assert.equal(new Set(all.map((r) => r.key)).size, 1);
          assert.equal(new Set(all.map((r) => r.rawBody)).size, 1);
          return `4 reschedule requests, same key=${all[0].key}`;
        },
      },
    ];
    for (const scenario of authScenarios) {
      const id = scenario.code.toLowerCase();
      const resCode = scenario.code.replace('-', '');
      let n = 0;
      const outcome = () => {
        const step = scenario.steps[n] ?? '200';
        n += 1;
        if (step === '401') return { status: 401, json: { code: 'UNAUTHORIZED', message: 'Phiên đăng nhập đã hết hạn.' } };
        if (step === 'abort') return { abort: true };
        if (step === '422-voucher') return { status: 422, json: { code: 'INVALID_VOUCHER', message: 'Lỗi 422 voucher.' } };
        if (step === '409-state') return { status: 409, json: { code: 'INVALID_OPERATION_STATE', message: 'Lỗi 409 trạng thái.' } };
        return { status: 200, json: raSuccessJson(scenario.action, id, resCode) };
      };
      await runReservationActionScenario(scenario.code, {
        reservations: [{ id, reservationCode: resCode }],
        onCancel: scenario.action === 'cancel' ? () => outcome() : undefined,
        onReschedule: scenario.action === 'reschedule' ? () => outcome() : undefined,
        verify: (ctx) => scenario.verify({ ...ctx, resCode, id, labels: raLabels(scenario.action) }),
      });
    }
  } else for (const type of ['check-in', 'check-out']) {
    await page.evaluate((value) => { window.stayTestCalls = []; window.renderStayTest(value, 'A'); }, type);
    const firstButton = type === 'check-in'
      ? page.getByRole('button', { name: 'Xác nhận Check-in' })
      : page.getByRole('button', { name: 'Thu 1.026.000 đ và check-out' });
    await firstButton.click();
    await page.getByText(`Thử lại ${type}`).waitFor();
    const retryButton = type === 'check-in'
      ? firstButton
      : page.getByRole('button', { name: 'Thử lại' });
    await retryButton.click();
    await page.waitForFunction(() => window.stayTestCalls.length === 2);
    await page.evaluate((value) => window.renderStayTest(value, 'B'), type);
    await page.getByRole('dialog', { name: type === 'check-in' ? 'Xác nhận Nhận Phòng B' : /Trả Phòng B/ }).waitFor();
    await firstButton.click();
    await page.waitForFunction(() => window.stayTestCalls.length === 3);
    await retryButton.click();
    await page.waitForFunction(() => window.stayTestCalls.length === 4);
    const calls = await page.evaluate(() => window.stayTestCalls);
    assert.deepEqual(calls.map((call) => call.id), ['A', 'A', 'B', 'B']);
    assert.match(calls[0].key, UUID_V4_RE);
    assert.equal(calls[0].key, calls[1].key, 'Retry of reservation A must reuse the key');
    assert.notEqual(calls[0].key, calls[2].key, 'A different reservation needs a different key');
    assert.equal(calls[2].key, calls[3].key, 'Retry of reservation B must reuse the key');
    if (type === 'check-out') {
      assert.deepEqual(calls[0].payload, { paymentAmount: 1026000 });
      assert.deepEqual(calls[0].payload, calls[1].payload);
      assert.deepEqual(calls[2].payload, calls[3].payload);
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
        const roomQuantity = page.getByRole('button', { name: /^Số lượng phòng/ });
        await expect(roomQuantity).toHaveText('1 phòng');
        await roomQuantity.click();
        await page.getByRole('option', { name: '2 phòng' }).click();
        await expect(roomQuantity).toHaveText('2 phòng');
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
