import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import { chromium, expect } from '@playwright/test';

const baseURL = process.env.HMS_SMOKE_BASE_URL || 'http://127.0.0.1:5173';
const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

function addDaysIso(daysFromNow) {
  const d = new Date(Date.now() + daysFromNow * 24 * 60 * 60 * 1000);
  const y = d.getUTCFullYear();
  const m = String(d.getUTCMonth() + 1).padStart(2, '0');
  const day = String(d.getUTCDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

const browser = await chromium.launch();
try {
  const page = await browser.newPage({ baseURL, viewport: { width: 1280, height: 1400 } });

  // 1. Đăng nhập qua UI bằng tài khoản lễ tân seed
  await page.goto('/login');
  await page.locator('input[name="username"]').fill('letan01');
  await page.locator('input[type="password"]').fill('Hotel@2026');
  const loginRespPromise = page.waitForResponse(
    (res) => new URL(res.url()).pathname === '/api/auth/login' && res.request().method() === 'POST',
  );
  await page.locator('button[type="submit"]').click();
  const loginResp = await loginRespPromise;
  assert.equal(loginResp.status(), 200, 'Receptionist login must succeed');
  const { token } = await loginResp.json();
  assert.ok(token, 'Token must be issued');
  const authHeaders = { Authorization: `Bearer ${token}` };

  // 2. Tìm hạng phòng có phòng AVAILABLE để tự tạo đơn NIGHTLY mới (+10 -> +12 ngày)
  const roomsResp = await page.request.get('/api/rooms', { headers: authHeaders });
  assert.equal(roomsResp.status(), 200, 'GET /api/rooms must return 200');
  const rooms = await roomsResp.json();
  const availableRoom = rooms.find((r) => r.status === 'AVAILABLE' && r.roomTypeId);
  assert.ok(availableRoom, 'Must have at least one AVAILABLE room in seed DB');

  const checkInDate = addDaysIso(10);
  const checkOutDate = addDaysIso(12);
  const initialGuestName = `Smoke Guest ${Date.now().toString().slice(-5)}`;
  const createResp = await page.request.post('/api/reservations', {
    headers: { ...authHeaders, 'Idempotency-Key': crypto.randomUUID() },
    data: {
      roomTypeId: availableRoom.roomTypeId,
      bookingType: 'NIGHTLY',
      checkInDate,
      checkOutDate,
      guestName: initialGuestName,
      guestPhone: '0911222333',
      guestEmail: 'smoke.initial@example.com',
    },
  });
  assert.equal(createResp.status(), 201, `POST /api/reservations must return 201, got ${createResp.status()}`);
  const created = await createResp.json();
  const reservationId = created.id;
  const reservationCode = created.reservationCode || created.id;
  assert.ok(reservationId, 'Created reservation must have id');

  await page.goto('/reservations');
  await expect(page.getByRole('heading', { name: 'Quản lý đặt phòng' })).toBeVisible();
  const searchInput = page.getByPlaceholder('Tìm kiếm mã, khách hàng...');
  await searchInput.fill(reservationCode);
  const row = page.locator('tbody tr').filter({ hasText: reservationCode });
  await expect(row).toBeVisible();

  // Bước 1: Sửa khách qua UI
  const updatedGuestName = `Khach Moi ${Date.now().toString().slice(-5)}`;
  await row.getByRole('button', { name: 'Sửa khách' }).click();
  const editDialog = page.getByRole('dialog', { name: new RegExp(`Sửa thông tin khách - ${reservationCode}`) });
  await expect(editDialog).toBeVisible();
  await editDialog.locator('input[name="guestName"]').fill(updatedGuestName);
  await editDialog.locator('input[name="guestPhone"]').fill('0988777666');
  await editDialog.locator('input[name="guestEmail"]').fill('smoke.updated@example.com');

  const guestReqPromise = page.waitForRequest(
    (req) => new URL(req.url()).pathname === `/api/reservations/${reservationId}/guest` && req.method() === 'PUT',
  );
  const guestRespPromise = page.waitForResponse(
    (res) => new URL(res.url()).pathname === `/api/reservations/${reservationId}/guest` && res.request().method() === 'PUT',
  );
  await editDialog.getByRole('button', { name: 'Lưu thông tin khách' }).click();
  const guestReq = await guestReqPromise;
  const guestResp = await guestRespPromise;
  assert.equal(guestResp.status(), 200, 'PUT /guest must return 200');
  const guestBody = JSON.parse(guestReq.postData() || '{}');
  assert.equal(guestBody.guestName, updatedGuestName);
  assert.equal(guestBody.guestPhone, '0988777666');
  assert.equal('fullName' in guestBody, false, 'PUT /guest body must not contain fullName');
  assert.equal('phone' in guestBody, false, 'PUT /guest body must not contain phone');
  await expect(editDialog).toBeHidden();
  await expect(row).toContainText(updatedGuestName);

  // Bước 2: Gán trước rồi bỏ gán qua UI
  await row.getByRole('button', { name: 'Gán phòng trước' }).click();
  const preAssignDialog = page.getByRole('dialog', { name: new RegExp(`Gán Phòng Trước Cho Đơn ${reservationCode}`) });
  await expect(preAssignDialog).toBeVisible();
  await preAssignDialog.locator('button[aria-haspopup="listbox"]').click();
  await page.getByRole('option', { name: new RegExp(`Phòng ${availableRoom.roomNumber}`) }).click();

  const preAssignRespPromise = page.waitForResponse(
    (res) => new URL(res.url()).pathname === `/api/reservations/${reservationId}/pre-assign` && res.request().method() === 'POST',
  );
  await preAssignDialog.getByRole('button', { name: 'Xác nhận gán phòng' }).click();
  assert.equal((await preAssignRespPromise).status(), 200, 'POST /pre-assign must return 200');
  await expect(preAssignDialog).toBeHidden();
  await expect(row).toContainText(`Phòng ${availableRoom.roomNumber}`);

  await row.getByRole('button', { name: 'Bỏ gán phòng' }).click();
  const unassignDialog = page.getByRole('dialog', { name: new RegExp(`Bỏ gán phòng - ${reservationCode}`) });
  await expect(unassignDialog).toBeVisible();
  const unassignRespPromise = page.waitForResponse(
    (res) => new URL(res.url()).pathname === `/api/reservations/${reservationId}/pre-assign` && res.request().method() === 'DELETE',
  );
  await unassignDialog.getByRole('button', { name: 'Xác nhận bỏ gán' }).click();
  assert.equal((await unassignRespPromise).status(), 200, 'DELETE /pre-assign must return 200');
  await expect(unassignDialog).toBeHidden();
  await expect(row).toContainText('Chưa gán');

  // Bước 3: Đổi lịch qua UI với "Không dùng mã"
  await row.getByRole('button', { name: 'Đổi lịch' }).click();
  const rescheduleDialog = page.getByRole('dialog', { name: new RegExp(`Đổi lịch đặt phòng - ${reservationCode}`) });
  await expect(rescheduleDialog).toBeVisible();
  await expect(rescheduleDialog.getByRole('radio', { name: 'Không dùng mã' })).toBeChecked();

  // Đổi ngày trả thêm 1 ngày bằng LuxuryDatePicker
  const nextCheckOutIso = addDaysIso(13);
  const nextDayNum = String(Number(nextCheckOutIso.split('-')[2]));
  const currentCheckOutMonth = checkOutDate.slice(0, 7);
  const nextCheckOutMonth = nextCheckOutIso.slice(0, 7);
  await rescheduleDialog.locator('button[aria-haspopup="dialog"]').nth(1).click();
  const cal = rescheduleDialog.getByRole('dialog', { name: 'Chọn ngày' });
  if (nextCheckOutMonth !== currentCheckOutMonth) {
    await cal.getByRole('button', { name: 'Tháng sau' }).click();
  }
  await cal.getByRole('button', { name: nextDayNum, exact: true }).first().click();

  const rescheduleReqPromise = page.waitForRequest(
    (req) => new URL(req.url()).pathname === `/api/reservations/${reservationId}/reschedule` && req.method() === 'PUT',
  );
  const rescheduleRespPromise = page.waitForResponse(
    (res) => new URL(res.url()).pathname === `/api/reservations/${reservationId}/reschedule` && res.request().method() === 'PUT',
  );
  await rescheduleDialog.getByRole('button', { name: 'Xác nhận đổi lịch' }).click();
  const rescheduleReq = await rescheduleReqPromise;
  const rescheduleResp = await rescheduleRespPromise;
  assert.equal(rescheduleResp.status(), 200, 'PUT /reschedule must return 200');
  const rescheduleIdempKey = rescheduleReq.headers()['idempotency-key'];
  assert.ok(rescheduleIdempKey && UUID_REGEX.test(rescheduleIdempKey), `Reschedule Idempotency-Key must be UUID, got ${rescheduleIdempKey}`);
  const rawRescheduleBody = rescheduleReq.postData() || '{}';
  assert.equal(rawRescheduleBody.includes('"voucherCode":null'), false, 'Body must never contain "voucherCode":null');
  const rescheduleBody = JSON.parse(rawRescheduleBody);
  assert.equal('voucherCode' in rescheduleBody, false, 'Body must omit voucherCode for "Không dùng mã"');
  const rescheduledDto = await rescheduleResp.json();
  const expectedDeposit = `${Number(rescheduledDto.depositRequired).toLocaleString('vi-VN')} đ`;
  await expect(rescheduleDialog).toBeHidden();
  await expect(page.getByText(new RegExp(expectedDeposit.replace('.', '\\.')))).toBeVisible();

  // Bước 4: Hủy qua UI
  await row.getByRole('button', { name: 'Hủy đơn' }).click();
  const cancelDialog = page.getByRole('dialog', { name: new RegExp(`Xác Nhận Hủy Đơn ${reservationCode}`) });
  await expect(cancelDialog).toBeVisible();
  const cancelReqPromise = page.waitForRequest(
    (req) => new URL(req.url()).pathname === `/api/reservations/${reservationId}/cancel` && req.method() === 'POST',
  );
  const cancelRespPromise = page.waitForResponse(
    (res) => new URL(res.url()).pathname === `/api/reservations/${reservationId}/cancel` && res.request().method() === 'POST',
  );
  await cancelDialog.getByRole('button', { name: 'Xác nhận Hủy phòng' }).click();
  const cancelReq = await cancelReqPromise;
  const cancelResp = await cancelRespPromise;
  assert.equal(cancelResp.status(), 200, 'POST /cancel must return 200');
  const cancelIdempKey = cancelReq.headers()['idempotency-key'];
  assert.ok(cancelIdempKey && UUID_REGEX.test(cancelIdempKey), `Cancel Idempotency-Key must be UUID, got ${cancelIdempKey}`);
  const cancelDto = await cancelResp.json();
  const expectedRefund = `${Number(cancelDto.refundAmount).toLocaleString('vi-VN')} đ`;
  await expect(cancelDialog).toBeHidden();
  await expect(page.getByText(new RegExp(expectedRefund.replace('.', '\\.')))).toBeVisible();
  await expect(row).toContainText('Đã hủy');

  // Bước 5: GET /api/reservations xác nhận trạng thái cuối
  const listResp = await page.request.get('/api/reservations', { headers: authHeaders });
  assert.equal(listResp.status(), 200, 'GET /api/reservations must return 200');
  const list = await listResp.json();
  const finalRes = list.find((item) => item.id === reservationId);
  assert.ok(finalRes, 'Reservation must exist in GET /api/reservations');
  assert.equal(finalRes.status, 'CANCELLED');
  assert.equal(finalRes.guestName, updatedGuestName);
  assert.equal(finalRes.roomId, null);

  console.log(`PASS: FE-05 real-API smoke passed for reservation ${reservationCode} (${reservationId}).`);
} finally {
  await browser.close();
}
