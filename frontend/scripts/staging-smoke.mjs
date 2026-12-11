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
  const me = await page.request.get('/api/auth/me', { headers });
  assert.equal(me.status(), 200, 'Protected endpoint must accept the issued token');
  const user = await me.json();
  assert.equal(user.username, 'admin01');
  assert.equal(user.role, 'ADMIN');

  const rooms = await page.request.get('/api/rooms', { headers });
  assert.equal(rooms.status(), 200, 'Rooms must be available through the proxy');
  assert.ok((await rooms.json()).some((room) => room.roomNumber === '101'), 'Seeded room 101 must come from the API');
  console.log('PASS: Chromium login reached Spring through Nginx. Session and seeded rooms are available through the API.');
} finally {
  await browser.close();
}
