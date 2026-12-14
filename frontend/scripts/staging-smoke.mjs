import assert from 'node:assert/strict';
import { chromium, expect } from '@playwright/test';

const baseURL = process.env.HMS_SMOKE_BASE_URL || 'http://127.0.0.1:5173';
const browser = await chromium.launch();
try {
  const page = await browser.newPage({ baseURL });
  const health = await page.request.get('/api/actuator/health');
  assert.equal(health.status(), 200, 'Health check through Nginx');
  assert.equal((await health.json()).status, 'UP');

  const unauthorized = await page.request.get('/api/auth/me');
  assert.equal(unauthorized.status(), 401, 'Unauthenticated request must reach Spring Security');

  await page.goto('/users');
  await expect(page).toHaveURL(/\/login$/);
  await page.locator('input[name="username"]').fill('admin01');
  await page.locator('input[type="password"]').fill('Hotel@2026');

  const loginResult = page.waitForResponse((response) =>
    new URL(response.url()).pathname === '/api/auth/login' && response.request().method() === 'POST');
  await page.locator('button[type="submit"]').click();
  const login = await loginResult;
  assert.equal(login.status(), 200, 'Seed account must authenticate through the Nginx proxy');
  await expect(page).toHaveURL(/\/users$/);
  await expect(page.getByRole('heading', { name: 'Quản lý nhân viên' })).toBeVisible();
  await expect(page.getByText('admin01', { exact: true })).toBeVisible();

  const { token } = await login.json();
  assert.ok(typeof token === 'string' && token.length > 0, 'Spring must issue a token');
  const headers = { Authorization: `Bearer ${token}` };

  const malformedUser = await page.request.post('/api/auth/users', {
    headers: { ...headers, 'Content-Type': 'application/json' },
    data: '{',
  });
  assert.equal(malformedUser.status(), 400, 'Malformed JSON must retain HTTP 400 through Nginx');
  assert.equal((await malformedUser.json()).code, 'INVALID_REQUEST_BODY');

  const wrongMethod = await page.request.post('/api/auth/users/00000000-0000-0000-0000-000000000000/toggle-active', { headers });
  assert.equal(wrongMethod.status(), 405, 'POST to a PATCH-only endpoint must retain HTTP 405 through Nginx');
  assert.ok(wrongMethod.headers().allow?.includes('PATCH'), 'The Allow header must include PATCH');

  const me = await page.request.get('/api/auth/me', { headers });
  assert.equal(me.status(), 200, 'The issued token must still work after the request errors');
  const user = await me.json();
  assert.equal(user.username, 'admin01');
  assert.equal(user.role, 'ADMIN');

  const rooms = await page.request.get('/api/rooms', { headers });
  assert.equal(rooms.status(), 200, 'Rooms must be available through the proxy');
  assert.ok((await rooms.json()).some((room) => room.roomNumber === '101'), 'Seeded room 101 must come from the API');

  // Admin can enter the page, but the API restricts reservations to front desk and management.
  await page.goto('/reservations');
  await expect(page.getByRole('alert')).toContainText('Bạn không có quyền');
  await expect(page).toHaveURL(/\/reservations$/);
  assert.equal(await page.evaluate(() => localStorage.getItem('token')), token);

  // Simulate expiry without revoking the seed session inspected by staging CI.
  await page.route('**/api/rooms', async (route) => {
    await page.evaluate(() => localStorage.removeItem('token'));
    await route.fulfill({ status: 401, json: {} });
  });
  await page.goto('/rooms');
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByRole('status')).toContainText('Phiên đăng nhập đã hết hạn');
  assert.equal(await page.evaluate(() => localStorage.getItem('token')), null);
  assert.equal(await page.evaluate(() => localStorage.getItem('currentUser')), null);
  console.log('PASS: Login, HTTP 400/405, rooms, permission denial and simulated session expiry.');
} finally {
  await browser.close();
}
