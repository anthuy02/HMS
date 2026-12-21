import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { chromium, expect } from '@playwright/test';
import { createServer } from 'vite';

process.env.VITE_USE_MOCK = 'false';
process.env.VITE_API_BASE_URL = '/api';

const server = await createServer({ server: { host: '127.0.0.1', port: 0 } });
await server.listen();
const appUrl = `http://127.0.0.1:${server.httpServer.address().port}`;
const browser = await chromium.launch();
const today = '2026-12-21';
const roomStatus = { available: 4, reserved: 3, occupied: 2, cleaning: 1, outOfService: 1, total: 11 };

async function session(role, dailyRevenue = 0) {
  const page = await browser.newPage({ timezoneId: 'UTC' });
  // 21/12 in Viet Nam is still 20/12 in the browser's timezone.
  await page.clock.setFixedTime(new Date('2026-12-20T17:01:00Z'));
  await page.addInitScript((currentRole) => {
    localStorage.setItem('token', 'test-token');
    localStorage.setItem('currentUser', JSON.stringify({ id: currentRole, username: 'test', fullName: `Test ${currentRole}`, role: currentRole, isActive: true }));
  }, role);
  const calls = [];
  await page.route('**/api/reservations', (route) => {
    calls.push({ path: new URL(route.request().url()).pathname, params: {} });
    assert.equal(role, 'MANAGER');
    return route.fulfill({ json: [{ id: 'r1', reservationCode: 'DP-TEST', bookingType: 'NIGHTLY',
      roomTypeName: 'STANDARD', guestName: 'Khách thử', guestPhone: '0901234567',
      checkInDate: today, checkOutDate: '2026-12-22', status: 'CONFIRMED' }] });
  });
  await page.route('**/api/reports/**', async (route) => {
    const url = new URL(route.request().url());
    assert.equal(route.request().method(), 'GET');
    calls.push({ path: url.pathname, params: Object.fromEntries(url.searchParams) });
    if (url.pathname.endsWith('/room-status')) return route.fulfill({ json: roomStatus });
    if (url.pathname.endsWith('/today-operations')) {
      return route.fulfill({ json: { date: today, expectedCheckIn: 8, expectedCheckOut: 6, cancelledToday: 2 } });
    }
    const from = url.searchParams.get('from');
    const to = url.searchParams.get('to');
    assert.match(from ?? '', /^\d{4}-\d{2}-\d{2}$/);
    assert.match(to ?? '', /^\d{4}-\d{2}-\d{2}$/);
    const empty = from === to;
    const overview = from === '2026-12-15' && to === today;
    if (url.pathname.endsWith('/bookings')) {
      const counts = { bookings: empty ? 0 : 7, cancellations: empty ? 0 : 2, noShows: empty ? 0 : 1 };
      return route.fulfill({ json: { from, to, ...counts, cancellationRate: empty ? 0 : 28.6,
        daily: overview ? [{ date: today, bookings: 3, cancellations: 1, noShows: 0 }] : [{ date: from, ...counts }] } });
    }
    assert.ok(url.pathname.endsWith('/revenue'));
    const money = { revenue: empty ? dailyRevenue : 3500000, refunds: empty ? 0 : 200000, forfeitedDeposits: empty ? 0 : 90000 };
    return route.fulfill({ json: {
      from, to, totalRevenue: money.revenue, totalRefunds: money.refunds, totalForfeitedDeposits: money.forfeitedDeposits,
      occupancyRate: 18.2, daily: overview ? [{ date: from, ...money }, { date: today, ...money, revenue: dailyRevenue }] : [{ date: from, ...money }],
    } });
  });
  return { page, calls };
}

async function pickRange(page, start, end) {
  await page.getByRole('button', { name: /21\/12\/2026 –/ }).click();
  const picker = page.getByRole('dialog', { name: 'Chọn khoảng ngày' });
  await picker.getByRole('button', { name: start, exact: true }).click();
  await picker.getByRole('button', { name: 'Tháng 12, 2026', exact: true }).click();
  await picker.getByRole('button', { name: 'Tháng sau' }).click();
  await picker.getByRole('button', { name: 'Tháng 12', exact: true }).click();
  await picker.getByRole('button', { name: end, exact: true }).click();
}

try {
  const manager = await session('MANAGER');
  const { page, calls } = manager;
  await page.goto(`${appUrl}/reports`);
  await expect(page.getByRole('heading', { name: 'Báo cáo', exact: true })).toBeVisible();
  const totals = page.locator('.hms-report-totals');
  await expect(totals.getByText('Tổng doanh thu', { exact: true }).locator('..')).toContainText('3.500.000');
  await expect(totals.getByText('Tiền hoàn', { exact: true }).locator('..')).toContainText('200.000');
  await expect(totals.getByText('Cọc mất', { exact: true }).locator('..')).toContainText('90.000');
  const occupancy = page.getByRole('region', { name: 'Tình trạng phòng hiện tại' });
  await expect(occupancy.getByText('Tỷ lệ phòng đang có khách hiện tại').locator('..')).toContainText('18,2%');
  await expect(page.getByRole('region', { name: 'Tình hình đặt phòng' })).not.toContainText('Tỷ lệ phòng đang có khách hiện tại');
  await expect(page.getByRole('table').getByRole('row').last()).toContainText('21/12/2026');
  assert.equal(calls.filter((c) => c.path.endsWith('/bookings') || c.path.endsWith('/revenue')).length, 2);
  for (const call of calls.filter((c) => c.path.endsWith('/bookings') || c.path.endsWith('/revenue'))) {
    assert.deepEqual(call.params, { from: today, to: '2026-12-27' });
  }
  const downloadEvent = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Xuất báo cáo' }).click();
  const download = await downloadEvent;
  assert.match(download.suggestedFilename(), /2026-12-21-2026-12-27/);
  assert.match(await readFile(await download.path(), 'utf8'), /3\.500\.000/);

  await pickRange(page, '21', '21');
  await expect(page.getByRole('table')).toBeVisible();
  await expect.poll(() => calls.filter((c) => c.params.to === '2027-12-21').length).toBe(2);
  const requestCount = calls.length;
  await pickRange(page, '21', '22');
  await expect(page.getByRole('alert')).toContainText('tối đa 366 ngày');
  await expect(page.getByRole('button', { name: 'Xuất báo cáo' })).toBeDisabled();
  assert.equal(calls.length, requestCount);

  await page.getByRole('button', { name: 'Hôm nay', exact: true }).click();
  await expect(page.getByRole('status').filter({ hasText: 'Kỳ đã chọn không có dữ liệu phát sinh' })).toBeVisible();
  await expect(totals.getByText('Tổng doanh thu', { exact: true }).locator('..')).toContainText(/0\s*₫/);
  assert.equal(calls.filter((c) => c.params.from === today && c.params.to === today).length, 2);

  // Re-render after crossing into the next business week. Presets still use the date on mount.
  await page.clock.setFixedTime(new Date('2026-12-27T17:01:00Z'));
  await page.getByRole('button', { name: 'Tuần này', exact: true }).click();
  await expect(page.getByRole('button', { name: '21/12/2026 – 27/12/2026', exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Hôm nay', exact: true }).click();
  await expect(page.getByRole('button', { name: '21/12/2026 – 21/12/2026', exact: true })).toBeVisible();
  assert.ok(!calls.some((c) => c.params.from === '2026-12-28'));
  await page.close();

  for (const role of ['ADMIN', 'MANAGER']) {
    const overview = await session(role, 1234567);
    await overview.page.goto(`${appUrl}/overview`);
    await expect(overview.page.getByRole('heading', { name: `Xin chào, Test ${role}!`, exact: true })).toBeVisible();
    await expect(overview.page.getByRole('button', { name: 'Làm mới dữ liệu Tổng quan' }).locator('time')).toHaveAttribute('datetime', today);
    await expect(overview.page.getByRole('region', { name: 'Tổng số phòng' })).toContainText('11');
    await expect(overview.page.getByRole('region', { name: 'Đặt phòng hôm nay', exact: true })).toContainText('3');
    await expect(overview.page.getByRole('region', { name: 'Doanh thu hôm nay' })).toContainText('1.234.567');
    await expect(overview.page.getByRole('img', { name: 'Biểu đồ doanh thu 7 ngày' }).locator('path.hms-line-draw')).toBeVisible();
    await expect(overview.page.locator('.hms-donut-sweep')).toHaveCount(5);
    assert.deepEqual(overview.calls.map(({ path }) => path).sort(), [
      '/api/reports/bookings', '/api/reports/revenue', '/api/reports/room-status', '/api/reports/today-operations',
      ...(role === 'MANAGER' ? ['/api/reservations'] : []),
    ]);
    assert.deepEqual(overview.calls.find(({ path }) => path.endsWith('/revenue')).params, { from: '2026-12-15', to: today });
    if (role === 'ADMIN') {
      await expect(overview.page.getByText('Dự kiến check-out', { exact: true }).locator('..')).toContainText('6');
      await expect(overview.page.getByRole('table', { name: 'Số đơn đặt phòng theo ngày' })).toBeVisible();
      await overview.page.getByRole('link', { name: 'Xem báo cáo theo kỳ' }).click();
      await expect(overview.page.getByText('Tổng doanh thu', { exact: true })).toBeVisible();
    } else {
      await expect(overview.page.getByRole('region', { name: 'Đặt phòng gần đây', exact: true })).toContainText('DP-TEST');
      const schedule = overview.page.getByRole('region', { name: 'Lịch đặt phòng hôm nay' });
      await expect(schedule.getByRole('link', { name: 'Check-in' })).toHaveAttribute('href', `/front-desk?date=${today}&tab=CHECK_IN&q=DP-TEST`);
    }
    await overview.page.close();
  }

  const reception = await session('RECEPTIONIST');
  await reception.page.goto(`${appUrl}/overview`);
  await expect(reception.page.getByRole('heading', { name: 'Vận hành hôm nay' })).toBeVisible();
  await expect(reception.page.getByText('Dự kiến check-in', { exact: true }).locator('..')).toContainText('8');
  await expect(reception.page.getByText('Đơn hủy hôm nay', { exact: true }).locator('..')).toContainText('2');
  await expect(reception.page.getByRole('heading', { name: 'Doanh thu hôm nay' })).toHaveCount(0);
  await reception.page.goto(`${appUrl}/reports/shift?from=2020-01-01&to=2020-01-02`);
  await expect(reception.page.getByText('21/12/2026', { exact: false })).toBeVisible();
  await expect(reception.page.getByText('Tổng số phòng', { exact: true }).locator('..')).toContainText('11');
  await reception.page.goto(`${appUrl}/reports`);
  await expect(reception.page.getByRole('alert')).toContainText('403');
  assert.ok(reception.calls.length > 0);
  for (const { path, params } of reception.calls) {
    assert.ok(['/api/reports/room-status', '/api/reports/today-operations'].includes(path));
    assert.deepEqual(params, {});
  }
  await reception.page.close();

  const housekeeper = await session('HOUSEKEEPER');
  for (const route of ['/reports', '/reports/shift']) {
    await housekeeper.page.goto(`${appUrl}${route}`);
    await expect(housekeeper.page.getByRole('alert')).toContainText('403');
  }
  assert.deepEqual(housekeeper.calls, []);
  await housekeeper.page.close();

  console.log('PASS FE-10: VN date, 366/367-day bounds, stable presets, 3 money totals, export, empty period, and overview by role.');
} finally {
  await browser.close();
  await server.close();
}
