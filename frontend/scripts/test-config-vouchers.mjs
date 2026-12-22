import assert from 'node:assert/strict';
import { chromium, expect } from '@playwright/test';
import { createServer } from 'vite';

// Force real API mode against mocked HTTP /api/* routes.
process.env.VITE_USE_MOCK = 'false';

const server = await createServer({ server: { host: '127.0.0.1', port: 0, strictPort: true } });
await server.listen();
const address = server.httpServer.address();
const appUrl = `http://127.0.0.1:${address.port}`;
const browser = await chromium.launch();

const USERS = {
  ADMIN: { id: 'u-admin', username: 'admin01', fullName: 'Quản trị viên', role: 'ADMIN', isActive: true },
  MANAGER: { id: 'u-manager', username: 'quanly01', fullName: 'Quản lý', role: 'MANAGER', isActive: true },
  RECEPTIONIST: { id: 'u-recep', username: 'letan01', fullName: 'Lễ tân', role: 'RECEPTIONIST', isActive: true },
};

function createApiState() {
  return {
    config: {
      id: 1,
      depositRatePercent: 30,
      serviceFeeRatePercent: 5,
      vatRatePercent: 10,
      updatedAt: '2026-12-20T07:00:00Z',
    },
    holidays: [
      { monthDay: '01-01', name: 'Tết Dương lịch' },
      { monthDay: '04-30', name: 'Ngày Giải phóng miền Nam' },
    ],
    vouchers: [
      {
        code: 'SALE10',
        type: 'PERCENT',
        value: 10,
        maxDiscount: 200000,
        minNights: 2,
        validFrom: '2026-01-01',
        validTo: '2026-12-31',
      },
      {
        code: 'NOCAP5',
        type: 'PERCENT',
        value: 5,
        maxDiscount: null,
        minNights: 1,
        validFrom: '2026-01-01',
        validTo: '2026-12-31',
      },
    ],
    catalog: [
      { code: 'MB01', name: 'Nước suối 500ml', category: 'MINIBAR', unitPrice: 15000, active: true },
      { code: 'MB02', name: 'Trà đá cũ', category: 'MINIBAR', unitPrice: 10000, active: false },
    ],
    nextPutConfigOverride: null,
    postVoucherDelayMs: 0,
  };
}

async function createSession(role, state) {
  const page = await browser.newPage({ viewport: { width: 1280, height: 900 } });
  const requests = [];
  await page.addInitScript((user) => {
    localStorage.setItem('token', `token-${user.role}`);
    localStorage.setItem('currentUser', JSON.stringify(user));
  }, USERS[role]);

  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const req = route.request();
    const url = new URL(req.url());
    const pathname = url.pathname;
    const method = req.method();
    const rawBody = req.postData();
    let body = null;
    if (rawBody) {
      try {
        body = JSON.parse(rawBody);
      } catch {
        body = rawBody;
      }
    }
    const headers = {
      'access-control-allow-origin': '*',
      'access-control-allow-headers': 'authorization,content-type,idempotency-key',
      'access-control-allow-methods': 'GET,POST,PUT,PATCH,DELETE,OPTIONS',
    };
    const reply = (json, status = 200) => route.fulfill({ status, headers, json });
    if (method === 'OPTIONS') return route.fulfill({ status: 204, headers });

    requests.push({ method, pathname, body });

    // /api/config
    if (pathname === '/api/config' && method === 'GET') {
      return reply(state.config);
    }
    if (pathname === '/api/config' && method === 'PUT') {
      if (role !== 'ADMIN') return reply({ message: 'Forbidden' }, 403);
      if (state.nextPutConfigOverride) {
        const override = state.nextPutConfigOverride;
        state.nextPutConfigOverride = null;
        return reply(override.json, override.status);
      }
      state.config = {
        ...state.config,
        depositRatePercent: body.depositRatePercent ?? state.config.depositRatePercent,
        serviceFeeRatePercent: body.serviceFeeRatePercent ?? state.config.serviceFeeRatePercent,
        vatRatePercent: body.vatRatePercent ?? state.config.vatRatePercent,
        updatedAt: '2026-12-20T08:30:00Z',
      };
      return reply(state.config);
    }

    // /api/holidays
    if (pathname === '/api/holidays' && method === 'GET') {
      return reply([...state.holidays].sort((a, b) => a.monthDay.localeCompare(b.monthDay)));
    }
    if (pathname === '/api/holidays' && method === 'POST') {
      if (role !== 'ADMIN') return reply({ message: 'Forbidden' }, 403);
      if (state.holidays.some((h) => h.monthDay === body.monthDay)) {
        return reply({ message: 'Trùng ngày lễ' }, 409);
      }
      const created = { monthDay: body.monthDay, name: body.name };
      state.holidays.push(created);
      return reply(created, 201);
    }
    const holidayMatch = pathname.match(/^\/api\/holidays\/([^/]+)$/);
    if (holidayMatch && method === 'PUT') {
      if (role !== 'ADMIN') return reply({ message: 'Forbidden' }, 403);
      const oldMd = decodeURIComponent(holidayMatch[1]);
      const idx = state.holidays.findIndex((h) => h.monthDay === oldMd);
      if (idx === -1) return reply({ message: 'Không tìm thấy ngày lễ' }, 404);
      if (body.monthDay !== oldMd && state.holidays.some((h) => h.monthDay === body.monthDay)) {
        return reply({ message: 'Trùng ngày lễ' }, 409);
      }
      state.holidays[idx] = { monthDay: body.monthDay, name: body.name };
      return reply(state.holidays[idx]);
    }
    if (holidayMatch && method === 'DELETE') {
      if (role !== 'ADMIN') return reply({ message: 'Forbidden' }, 403);
      const md = decodeURIComponent(holidayMatch[1]);
      const idx = state.holidays.findIndex((h) => h.monthDay === md);
      if (idx === -1) return reply({ message: 'Không tìm thấy ngày lễ' }, 404);
      state.holidays.splice(idx, 1);
      return route.fulfill({ status: 204, headers });
    }

    // /api/vouchers
    if (pathname === '/api/vouchers' && method === 'GET') {
      return reply(state.vouchers);
    }
    if (pathname === '/api/vouchers' && method === 'POST') {
      if (role !== 'MANAGER') return reply({ message: 'Forbidden' }, 403);
      if (state.postVoucherDelayMs > 0) {
        const delay = state.postVoucherDelayMs;
        state.postVoucherDelayMs = 0;
        await new Promise((r) => setTimeout(r, delay));
      }
      if (state.vouchers.some((v) => v.code === body.code)) {
        return reply({ message: 'Mã voucher đã tồn tại' }, 400);
      }
      const created = {
        code: body.code,
        type: body.type,
        value: body.value,
        maxDiscount: body.type === 'FIXED' ? null : (body.maxDiscount ?? null),
        minNights: body.minNights,
        validFrom: body.validFrom,
        validTo: body.validTo,
      };
      state.vouchers.push(created);
      return reply(created, 201);
    }
    const voucherMatch = pathname.match(/^\/api\/vouchers\/([^/]+)$/);
    if (voucherMatch && method === 'PUT') {
      if (role !== 'MANAGER') return reply({ message: 'Forbidden' }, 403);
      const code = decodeURIComponent(voucherMatch[1]);
      if (body.code && body.code !== code) {
        return reply({ message: 'Mã voucher không khớp' }, 400);
      }
      const idx = state.vouchers.findIndex((v) => v.code === code);
      if (idx === -1) return reply({ message: 'Không tìm thấy voucher' }, 404);
      state.vouchers[idx] = {
        code,
        type: body.type,
        value: body.value,
        maxDiscount: body.type === 'FIXED' ? null : (body.maxDiscount ?? null),
        minNights: body.minNights,
        validFrom: body.validFrom,
        validTo: body.validTo,
      };
      return reply(state.vouchers[idx]);
    }

    // /api/service-catalog
    if (pathname === '/api/service-catalog' && method === 'GET') {
      return reply(state.catalog);
    }
    if (pathname === '/api/service-catalog' && method === 'POST') {
      if (role !== 'ADMIN') return reply({ message: 'Forbidden' }, 403);
      if (state.catalog.some((c) => c.code.toLowerCase() === body.code.toLowerCase())) {
        return reply({ message: 'Mã dịch vụ đã tồn tại' }, 409);
      }
      const created = {
        code: body.code,
        name: body.name,
        category: body.category,
        unitPrice: body.unitPrice,
        active: body.active ?? true,
      };
      state.catalog.push(created);
      return reply(created, 201);
    }
    const catalogMatch = pathname.match(/^\/api\/service-catalog\/([^/]+)$/);
    if (catalogMatch && method === 'PUT') {
      if (role !== 'ADMIN') return reply({ message: 'Forbidden' }, 403);
      if ('category' in body) {
        return reply({ message: 'Không được đổi loại dịch vụ' }, 422);
      }
      const code = decodeURIComponent(catalogMatch[1]);
      const idx = state.catalog.findIndex((c) => c.code === code);
      if (idx === -1) return reply({ message: 'Không tìm thấy dịch vụ' }, 404);
      state.catalog[idx] = {
        ...state.catalog[idx],
        name: body.name !== undefined && body.name !== null ? body.name : state.catalog[idx].name,
        unitPrice: body.unitPrice !== undefined && body.unitPrice !== null ? body.unitPrice : state.catalog[idx].unitPrice,
        active: body.active !== undefined && body.active !== null ? body.active : state.catalog[idx].active,
      };
      return reply(state.catalog[idx]);
    }

    return reply({ message: `Unhandled ${method} ${pathname}` }, 404);
  });

  return { page, requests };
}

const passed = [];
async function runCase(id, fn) {
  await fn();
  passed.push(id);
  console.log(`PASS ${id}`);
}

try {
  const state = createApiState();

  // ========================
  // Admin: Config & Holidays
  // ========================
  const admin = await createSession('ADMIN', state);
  await admin.page.goto(`${appUrl}/system-settings`);
  await expect(admin.page.getByRole('heading', { level: 1, name: 'Cài đặt hệ thống' })).toBeVisible();
  await expect(admin.page.getByRole('tab', { name: 'Cọc / Phí / VAT' })).toHaveAttribute('aria-selected', 'true');
  await expect(admin.page.getByRole('tab', { name: 'Thông tin khách sạn' })).toHaveCount(0);

  await runCase('FE08-01', async () => {
    const depositInput = admin.page.getByLabel(/Tỷ lệ cọc/);
    const saveBtn = admin.page.getByRole('button', { name: 'Lưu tham số' });
    for (const bad of ['0', '100.01', '10.125', '']) {
      await depositInput.fill(bad);
      await saveBtn.click();
      await expect(depositInput).toHaveAttribute('aria-invalid', 'true');
      const errId = await depositInput.getAttribute('aria-describedby');
      assert.ok(errId, 'deposit input must have aria-describedby on error');
      await expect(admin.page.locator(`[id="${errId}"]`)).toBeVisible();
    }
    assert.equal(admin.requests.filter((r) => r.method === 'PUT' && r.pathname === '/api/config').length, 0);
  });

  await runCase('FE08-02', async () => {
    await admin.page.getByLabel(/Tỷ lệ cọc/).fill('0.01');
    await admin.page.getByLabel(/Phí dịch vụ/).fill('20');
    await admin.page.getByLabel(/Thuế VAT/).fill('0');
    const getAfterPut = admin.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/config' && res.request().method() === 'GET',
    );
    await admin.page.getByRole('button', { name: 'Lưu tham số' }).click();
    await getAfterPut;
    const puts = admin.requests.filter((r) => r.method === 'PUT' && r.pathname === '/api/config');
    assert.equal(puts.length, 1);
    assert.deepEqual(puts[0].body, {
      depositRatePercent: 0.01,
      serviceFeeRatePercent: 20,
      vatRatePercent: 0,
    });
    await expect(admin.page.getByLabel(/Tỷ lệ cọc/)).toHaveValue('0.01');
    await expect(admin.page.getByLabel(/Phí dịch vụ/)).toHaveValue('20');
    await expect(admin.page.getByLabel(/Thuế VAT/)).toHaveValue('0');
  });

  await runCase('FE08-03', async () => {
    const prevPuts = admin.requests.filter((r) => r.method === 'PUT' && r.pathname === '/api/config').length;
    await admin.page.getByLabel(/Tỷ lệ cọc/).fill('100');
    await admin.page.getByLabel(/Phí dịch vụ/).fill('20.01');
    await admin.page.getByLabel(/Thuế VAT/).fill('20.01');
    await admin.page.getByRole('button', { name: 'Lưu tham số' }).click();
    await expect(admin.page.getByLabel(/Tỷ lệ cọc/)).not.toHaveAttribute('aria-invalid', 'true');
    await expect(admin.page.getByLabel(/Phí dịch vụ/)).toHaveAttribute('aria-invalid', 'true');
    await expect(admin.page.getByLabel(/Thuế VAT/)).toHaveAttribute('aria-invalid', 'true');
    assert.equal(admin.requests.filter((r) => r.method === 'PUT' && r.pathname === '/api/config').length, prevPuts);
  });

  await runCase('FE08-04', async () => {
    state.nextPutConfigOverride = { status: 422, json: { message: 'Tham số ngoài miền' } };
    await admin.page.getByLabel(/Tỷ lệ cọc/).fill('25');
    await admin.page.getByLabel(/Phí dịch vụ/).fill('5');
    await admin.page.getByLabel(/Thuế VAT/).fill('8');
    await admin.page.getByRole('button', { name: 'Lưu tham số' }).click();
    await expect(admin.page.getByRole('alert')).toContainText('Tham số ngoài miền');
    await expect(admin.page.getByLabel(/Tỷ lệ cọc/)).toHaveValue('25');
    await expect(admin.page.getByLabel(/Phí dịch vụ/)).toHaveValue('5');
    await expect(admin.page.getByLabel(/Thuế VAT/)).toHaveValue('8');
  });

  // FE08-05: Manager & Receptionist read-only FinanceParamsTab
  await runCase('FE08-05', async () => {
    for (const r of ['MANAGER', 'RECEPTIONIST']) {
      const sess = await createSession(r, state);
      await sess.page.goto(`${appUrl}/system-settings`);
      const tab = sess.page.getByRole('tab', { name: 'Cọc / Phí / VAT' });
      await expect(tab).toHaveAttribute('aria-selected', 'true');
      await expect(sess.page.getByLabel(/Tỷ lệ cọc/)).toBeDisabled();
      await expect(sess.page.getByLabel(/Phí dịch vụ/)).toBeDisabled();
      await expect(sess.page.getByLabel(/Thuế VAT/)).toBeDisabled();
      await expect(sess.page.getByRole('button', { name: 'Lưu tham số' })).toHaveCount(0);
      assert.equal(sess.requests.filter((req) => req.method !== 'GET').length, 0);
      await sess.page.close();
    }
  });

  // Holidays tab
  await admin.page.getByRole('tab', { name: 'Ngày lễ' }).click();
  await expect(admin.page.getByText('Tết Dương lịch')).toBeVisible();

  await runCase('FE08-06', async () => {
    await admin.page.getByRole('button', { name: 'Thêm ngày lễ' }).click();
    const dialog = admin.page.getByRole('dialog', { name: 'Thêm ngày lễ' });
    const mdInput = dialog.getByLabel(/Ngày lễ/);
    const nameInput = dialog.getByLabel(/Tên ngày lễ/);
    const submitBtn = dialog.getByRole('button', { name: 'Thêm ngày lễ' });

    await nameInput.fill('Ngày lễ thử nghiệm');
    for (const badDate of ['04-31', '02-29', '13-01']) {
      await mdInput.fill(badDate);
      await submitBtn.click();
      await expect(mdInput).toHaveAttribute('aria-invalid', 'true');
    }

    await mdInput.fill('09-02');
    for (const badName of ['', 'A'.repeat(101)]) {
      await nameInput.fill(badName);
      await submitBtn.click();
      await expect(nameInput).toHaveAttribute('aria-invalid', 'true');
    }

    assert.equal(admin.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/holidays').length, 0);
    await dialog.getByRole('button', { name: 'Hủy bỏ' }).click();
  });

  await runCase('FE08-07', async () => {
    const longName = 'N'.repeat(100);
    await admin.page.getByRole('button', { name: 'Thêm ngày lễ' }).click();
    const dialog = admin.page.getByRole('dialog', { name: 'Thêm ngày lễ' });
    await dialog.getByLabel(/Ngày lễ/).fill('09-02');
    await dialog.getByLabel(/Tên ngày lễ/).fill(longName);
    const getAfter = admin.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/holidays' && res.request().method() === 'GET',
    );
    await dialog.getByRole('button', { name: 'Thêm ngày lễ' }).click();
    await getAfter;
    const posts = admin.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/holidays');
    assert.equal(posts.length, 1);
    assert.deepEqual(posts[0].body, { monthDay: '09-02', name: longName });
    await expect(admin.page.getByText('02/09')).toBeVisible();
  });

  await runCase('FE08-08', async () => {
    await admin.page.getByRole('button', { name: 'Thêm ngày lễ' }).click();
    const dialog = admin.page.getByRole('dialog', { name: 'Thêm ngày lễ' });
    await dialog.getByLabel(/Ngày lễ/).fill('01-01');
    await dialog.getByLabel(/Tên ngày lễ/).fill('Trùng Tết');
    await dialog.getByRole('button', { name: 'Thêm ngày lễ' }).click();
    await expect(dialog.getByRole('alert')).toContainText('Trùng ngày lễ');
    await expect(dialog).toBeVisible();
    await expect(dialog.getByLabel(/Ngày lễ/)).toHaveValue('01-01');
    await expect(dialog.getByLabel(/Tên ngày lễ/)).toHaveValue('Trùng Tết');
    await dialog.getByRole('button', { name: 'Hủy bỏ' }).click();
  });

  await runCase('FE08-09', async () => {
    await admin.page.getByRole('button', { name: 'Sửa ngày lễ 04-30' }).click();
    const editDialog = admin.page.getByRole('dialog', { name: 'Chỉnh sửa ngày lễ' });
    await editDialog.getByLabel(/Ngày lễ/).fill('05-01');
    await editDialog.getByLabel(/Tên ngày lễ/).fill('Quốc tế Lao động');
    const getAfterPut = admin.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/holidays' && res.request().method() === 'GET',
    );
    await editDialog.getByRole('button', { name: 'Lưu thay đổi' }).click();
    await getAfterPut;
    const puts = admin.requests.filter((r) => r.method === 'PUT' && r.pathname === '/api/holidays/04-30');
    assert.equal(puts.length, 1);
    assert.deepEqual(puts[0].body, { monthDay: '05-01', name: 'Quốc tế Lao động' });

    await admin.page.getByRole('button', { name: 'Xóa ngày lễ 05-01' }).click();
    const confirmDialog = admin.page.getByRole('dialog', { name: 'Xóa ngày lễ' });
    const getAfterDel = admin.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/holidays' && res.request().method() === 'GET',
    );
    await confirmDialog.getByRole('button', { name: 'Xóa ngày lễ' }).click();
    await getAfterDel;
    assert.equal(admin.requests.filter((r) => r.method === 'DELETE' && r.pathname === '/api/holidays/05-01').length, 1);
    await expect(admin.page.getByText('Quốc tế Lao động')).toHaveCount(0);
  });

  // ========================
  // Manager: Holidays read-only & Vouchers
  // ========================
  const manager = await createSession('MANAGER', state);
  await manager.page.goto(`${appUrl}/system-settings`);

  await runCase('FE08-10', async () => {
    await manager.page.getByRole('tab', { name: 'Ngày lễ' }).click();
    await expect(manager.page.getByText('Tết Dương lịch')).toBeVisible();
    await expect(manager.page.getByRole('button', { name: 'Thêm ngày lễ' })).toHaveCount(0);
    await expect(manager.page.getByRole('button', { name: /Sửa ngày lễ/ })).toHaveCount(0);
    await expect(manager.page.getByRole('button', { name: /Xóa ngày lễ/ })).toHaveCount(0);
  });

  await manager.page.getByRole('tab', { name: 'Voucher' }).click();
  await expect(manager.page.getByText('SALE10')).toBeVisible();

  await runCase('FE08-11', async () => {
    await manager.page.getByRole('button', { name: 'Tạo voucher' }).click();
    const dialog = manager.page.getByRole('dialog', { name: 'Tạo voucher mới' });
    const codeInput = dialog.getByLabel(/Mã voucher/);
    await codeInput.fill('summer25');
    await dialog.getByLabel(/Giá trị/).fill('10');
    await dialog.getByLabel(/Số đêm tối thiểu/).fill('1');
    await dialog.getByLabel(/Hiệu lực từ/).fill('2027-01-01');
    await dialog.getByLabel(/Hiệu lực đến/).fill('2027-01-01');
    await dialog.getByRole('button', { name: 'Lưu' }).click();
    await expect(codeInput).toHaveAttribute('aria-invalid', 'true');
    await expect(codeInput).toHaveValue('summer25');
    assert.equal(manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers').length, 0);
  });

  await runCase('FE08-12', async () => {
    const dialog = manager.page.getByRole('dialog', { name: 'Tạo voucher mới' });
    const codeInput = dialog.getByLabel(/Mã voucher/);
    for (const badCode of ['SUM MER', '', 'A'.repeat(31)]) {
      await codeInput.fill(badCode);
      await dialog.getByRole('button', { name: 'Lưu' }).click();
      await expect(codeInput).toHaveAttribute('aria-invalid', 'true');
    }
    assert.equal(manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers').length, 0);
  });

  await runCase('FE08-13', async () => {
    const dialog = manager.page.getByRole('dialog', { name: 'Tạo voucher mới' });
    await dialog.getByLabel(/Mã voucher/).fill(' SUMMER25 ');
    await dialog.getByLabel(/Giá trị/).fill('100');
    await dialog.getByLabel(/Trần giảm tối đa/).fill('');
    await dialog.getByLabel(/Số đêm tối thiểu/).fill('1');
    await dialog.getByLabel(/Hiệu lực từ/).fill('2027-01-01');
    await dialog.getByLabel(/Hiệu lực đến/).fill('2027-01-01');
    const getAfter = manager.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/vouchers' && res.request().method() === 'GET',
    );
    await dialog.getByRole('button', { name: 'Lưu' }).click();
    await getAfter;
    const posts = manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers');
    assert.equal(posts.length, 1);
    assert.deepEqual(posts[0].body, {
      code: 'SUMMER25',
      type: 'PERCENT',
      value: 100,
      maxDiscount: null,
      minNights: 1,
      validFrom: '2027-01-01',
      validTo: '2027-01-01',
    });
  });

  await runCase('FE08-14', async () => {
    const prevPosts = manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers').length;
    await manager.page.getByRole('button', { name: 'Tạo voucher' }).click();
    const dialog = manager.page.getByRole('dialog', { name: 'Tạo voucher mới' });
    await dialog.getByLabel(/Mã voucher/).fill('PCTTEST');
    await dialog.getByLabel(/Số đêm tối thiểu/).fill('1');
    await dialog.getByLabel(/Hiệu lực từ/).fill('2027-01-01');
    await dialog.getByLabel(/Hiệu lực đến/).fill('2027-01-10');

    const valInput = dialog.getByLabel(/Giá trị/);
    for (const badVal of ['0', '100.01', '12.345']) {
      await valInput.fill(badVal);
      await dialog.getByRole('button', { name: 'Lưu' }).click();
      await expect(valInput).toHaveAttribute('aria-invalid', 'true');
    }

    await valInput.fill('10');
    const capInput = dialog.getByLabel(/Trần giảm tối đa/);
    for (const badCap of ['0', '-1']) {
      await capInput.fill(badCap);
      await dialog.getByRole('button', { name: 'Lưu' }).click();
      await expect(capInput).toHaveAttribute('aria-invalid', 'true');
    }
    assert.equal(manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers').length, prevPosts);
  });

  await runCase('FE08-15', async () => {
    const prevPosts = manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers').length;
    const dialog = manager.page.getByRole('dialog', { name: 'Tạo voucher mới' });
    await dialog.getByLabel(/Loại giảm giá/).click();
    await dialog.getByRole('option', { name: 'Số tiền cố định (VNĐ)' }).click();
    await expect(dialog.getByLabel(/Trần giảm tối đa/)).toHaveCount(0);

    const valInput = dialog.getByLabel(/Giá trị/);
    for (const badFixed of ['0', '-1', '1.5', '100000000']) {
      await valInput.fill(badFixed);
      await dialog.getByRole('button', { name: 'Lưu' }).click();
      await expect(valInput).toHaveAttribute('aria-invalid', 'true');
    }
    assert.equal(manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers').length, prevPosts);
  });

  await runCase('FE08-16', async () => {
    const dialog = manager.page.getByRole('dialog', { name: 'Tạo voucher mới' });
    await dialog.getByLabel(/Mã voucher/).fill('BIGFIXED');
    await dialog.getByLabel(/Giá trị/).fill('99999999');
    await dialog.getByLabel(/Số đêm tối thiểu/).fill('2');
    const getAfter = manager.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/vouchers' && res.request().method() === 'GET',
    );
    await dialog.getByRole('button', { name: 'Lưu' }).click();
    await getAfter;
    const posts = manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers');
    const last = posts[posts.length - 1];
    assert.equal(last.body.value, 99999999);
    assert.equal(last.body.maxDiscount, null);
    assert.equal(last.body.minNights, 2);
  });

  await runCase('FE08-17', async () => {
    const prevPosts = manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers').length;
    await manager.page.getByRole('button', { name: 'Tạo voucher' }).click();
    const dialog = manager.page.getByRole('dialog', { name: 'Tạo voucher mới' });
    await dialog.getByLabel(/Mã voucher/).fill('NIGHTTEST');
    await dialog.getByLabel(/Giá trị/).fill('10');
    await dialog.getByLabel(/Hiệu lực từ/).fill('2027-01-01');
    await dialog.getByLabel(/Hiệu lực đến/).fill('2027-01-10');

    const nightsInput = dialog.getByLabel(/Số đêm tối thiểu/);
    for (const badNights of ['0', '1.5']) {
      await nightsInput.fill(badNights);
      await dialog.getByRole('button', { name: 'Lưu' }).click();
      await expect(nightsInput).toHaveAttribute('aria-invalid', 'true');
    }

    await nightsInput.fill('1');
    await dialog.getByLabel(/Hiệu lực từ/).fill('2027-01-02');
    await dialog.getByLabel(/Hiệu lực đến/).fill('2027-01-01');
    await dialog.getByRole('button', { name: 'Lưu' }).click();
    await expect(dialog.getByLabel(/Hiệu lực đến/)).toHaveAttribute('aria-invalid', 'true');
    assert.equal(manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers').length, prevPosts);
    await dialog.getByRole('button', { name: 'Hủy bỏ' }).click();
  });

  await runCase('FE08-18', async () => {
    await manager.page.getByRole('button', { name: 'Tạo voucher' }).click();
    const dialog = manager.page.getByRole('dialog', { name: 'Tạo voucher mới' });
    await dialog.getByLabel(/Mã voucher/).fill('SALE10');
    await dialog.getByLabel(/Giá trị/).fill('15');
    await dialog.getByLabel(/Số đêm tối thiểu/).fill('1');
    await dialog.getByLabel(/Hiệu lực từ/).fill('2027-01-01');
    await dialog.getByLabel(/Hiệu lực đến/).fill('2027-01-10');
    await dialog.getByRole('button', { name: 'Lưu' }).click();
    await expect(dialog.getByRole('alert')).toContainText('Mã voucher đã tồn tại');
    await expect(dialog).toBeVisible();
    await expect(dialog.getByLabel(/Mã voucher/)).toHaveValue('SALE10');
    await dialog.getByRole('button', { name: 'Hủy bỏ' }).click();
  });

  await runCase('FE08-19', async () => {
    await manager.page.getByRole('button', { name: 'Sửa voucher SUMMER25' }).click();
    const dialog = manager.page.getByRole('dialog', { name: 'Chỉnh sửa voucher SUMMER25' });
    await expect(dialog.getByLabel(/Mã voucher/)).toHaveAttribute('readonly', '');
    await dialog.getByLabel(/Số đêm tối thiểu/).fill('3');
    const getAfter = manager.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/vouchers' && res.request().method() === 'GET',
    );
    await dialog.getByRole('button', { name: 'Lưu' }).click();
    await getAfter;
    const puts = manager.requests.filter((r) => r.method === 'PUT' && r.pathname === '/api/vouchers/SUMMER25');
    assert.equal(puts.length, 1);
    assert.equal(puts[0].body.minNights, 3);
    await expect(manager.page.getByRole('row').filter({ hasText: 'SUMMER25' })).toContainText('3 đêm');
  });

  await runCase('FE08-20', async () => {
    for (const r of ['ADMIN', 'RECEPTIONIST']) {
      const sess = await createSession(r, state);
      await sess.page.goto(`${appUrl}/system-settings`);
      await sess.page.getByRole('tab', { name: 'Voucher' }).click();
      await expect(sess.page.getByText('NOCAP5')).toBeVisible();
      await expect(sess.page.getByRole('row').filter({ hasText: 'NOCAP5' })).toContainText('Không trần');
      await expect(sess.page.getByRole('button', { name: 'Tạo voucher' })).toHaveCount(0);
      await expect(sess.page.getByRole('button', { name: /Sửa voucher/ })).toHaveCount(0);
      assert.equal(sess.requests.filter((req) => req.method !== 'GET').length, 0);
      await sess.page.close();
    }
  });

  // ========================
  // Service Catalog (/services)
  // ========================
  await admin.page.goto(`${appUrl}/services`);
  await expect(admin.page.getByRole('heading', { name: 'Danh mục dịch vụ' })).toBeVisible();

  await runCase('FE08-21', async () => {
    await admin.page.getByRole('button', { name: 'Thêm dịch vụ' }).click();
    const dialog = admin.page.getByRole('dialog', { name: 'Thêm dịch vụ' });
    const codeInput = dialog.getByLabel(/Mã dịch vụ/);
    const nameInput = dialog.getByLabel(/Tên món/);
    const priceInput = dialog.getByLabel(/Đơn giá/);
    const submitBtn = dialog.getByRole('button', { name: 'Thêm dịch vụ' });

    await nameInput.fill('Đồ uống test');
    await priceInput.fill('20000');
    for (const badCode of ['A', 'ABCDEFGHIJK']) {
      await codeInput.fill(badCode);
      await submitBtn.click();
      await expect(codeInput).toHaveAttribute('aria-invalid', 'true');
    }

    await codeInput.fill('MB09');
    for (const badPrice of ['0', '5000001', '1.5']) {
      await priceInput.fill(badPrice);
      await submitBtn.click();
      await expect(priceInput).toHaveAttribute('aria-invalid', 'true');
    }
    assert.equal(admin.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/service-catalog').length, 0);
    await dialog.getByRole('button', { name: 'Hủy bỏ' }).click();
  });

  await runCase('FE08-22', async () => {
    await admin.page.getByRole('button', { name: 'Thêm dịch vụ' }).click();
    const dialog = admin.page.getByRole('dialog', { name: 'Thêm dịch vụ' });
    await dialog.getByLabel(/Mã dịch vụ/).fill('MB09');
    await dialog.getByLabel(/Tên món/).fill('Rượu Champagne');
    await dialog.getByLabel(/Đơn giá/).fill('5000000');
    const getAfterPost = admin.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/service-catalog' && res.request().method() === 'GET',
    );
    await dialog.getByRole('button', { name: 'Thêm dịch vụ' }).click();
    await getAfterPost;
    const posts = admin.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/service-catalog');
    assert.equal(posts.length, 1);
    assert.deepEqual(posts[0].body, {
      code: 'MB09',
      name: 'Rượu Champagne',
      category: 'MINIBAR',
      unitPrice: 5000000,
      active: true,
    });

    await admin.page.getByRole('button', { name: 'Sửa dịch vụ MB09' }).click();
    const editDialog = admin.page.getByRole('dialog', { name: 'Chỉnh sửa dịch vụ' });
    await editDialog.getByLabel(/Đơn giá/).fill('1');
    const getAfterPut = admin.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/service-catalog' && res.request().method() === 'GET',
    );
    await editDialog.getByRole('button', { name: 'Lưu thay đổi' }).click();
    await getAfterPut;
    const puts = admin.requests.filter((r) => r.method === 'PUT' && r.pathname === '/api/service-catalog/MB09');
    assert.equal(puts.length, 1);
    // Form sửa chỉ gửi tên và giá; không gửi active (PR #34 review vòng 2).
    assert.deepEqual(puts[0].body, { name: 'Rượu Champagne', unitPrice: 1 });
    assert.equal('category' in puts[0].body, false);
  });

  await runCase('FE08-23', async () => {
    await admin.page.getByRole('button', { name: 'Ngừng phục vụ MB09' }).click();
    const confirmDialog = admin.page.getByRole('dialog', { name: 'Ngừng phục vụ' });
    const getAfterDeact = admin.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/service-catalog' && res.request().method() === 'GET',
    );
    await confirmDialog.getByRole('button', { name: 'Ngừng phục vụ' }).click();
    await getAfterDeact;
    const mb09Row = admin.page.getByRole('row').filter({ hasText: 'MB09' });
    await expect(mb09Row).toBeVisible();
    await expect(mb09Row).toContainText('Ngừng phục vụ');

    const getAfterReact = admin.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/service-catalog' && res.request().method() === 'GET',
    );
    await mb09Row.getByRole('button', { name: 'Phục vụ lại MB09' }).click();
    await getAfterReact;
    const puts = admin.requests.filter((r) => r.method === 'PUT' && r.pathname === '/api/service-catalog/MB09');
    assert.deepEqual(puts[puts.length - 2].body, { active: false });
    assert.deepEqual(puts[puts.length - 1].body, { active: true });
    await expect(mb09Row).toContainText('Đang phục vụ');
  });

  await runCase('FE08-27', async () => {
    // Server changes MB01 price to 99000 after page already loaded (UI still shows 15.000)
    const mb01Item = state.catalog.find((c) => c.code === 'MB01');
    mb01Item.unitPrice = 99000;
    await admin.page.getByRole('button', { name: 'Ngừng phục vụ MB01' }).click();
    const confirmDialog = admin.page.getByRole('dialog', { name: 'Ngừng phục vụ' });
    const getAfter = admin.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/service-catalog' && res.request().method() === 'GET',
    );
    await confirmDialog.getByRole('button', { name: 'Ngừng phục vụ' }).click();
    await getAfter;
    const mb01Puts = admin.requests.filter((r) => r.method === 'PUT' && r.pathname === '/api/service-catalog/MB01');
    assert.equal(mb01Puts.length, 1);
    assert.deepEqual(mb01Puts[0].body, { active: false });
    const mb01Row = admin.page.getByRole('row').filter({ hasText: 'MB01' });
    await expect(mb01Row).toContainText('99.000');
    await expect(mb01Row).toContainText('Ngừng phục vụ');
    // Restore MB01 active for subsequent read-only checks (FE08-25)
    const mb01After = state.catalog.find((c) => c.code === 'MB01');
    mb01After.active = true;
    mb01After.unitPrice = 15000;
  });

  await runCase('FE08-30', async () => {
    // Admin A mở form sửa MB01; trong lúc đó Admin B ngừng phục vụ MB01; A lưu giá mới.
    await admin.page.reload();
    const mb01Row = admin.page.getByRole('row').filter({ hasText: 'MB01' });
    await expect(mb01Row).toContainText('Đang phục vụ');
    await admin.page.getByRole('button', { name: 'Sửa dịch vụ MB01' }).click();
    const editDialog = admin.page.getByRole('dialog', { name: 'Chỉnh sửa dịch vụ' });
    state.catalog.find((c) => c.code === 'MB01').active = false;
    await editDialog.getByLabel(/Đơn giá/).fill('20000');
    const getAfterPut = admin.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/service-catalog' && res.request().method() === 'GET',
    );
    await editDialog.getByRole('button', { name: 'Lưu thay đổi' }).click();
    await getAfterPut;
    const mb01Puts = admin.requests.filter((r) => r.method === 'PUT' && r.pathname === '/api/service-catalog/MB01');
    assert.deepEqual(mb01Puts[mb01Puts.length - 1].body, { name: 'Nước suối 500ml', unitPrice: 20000 });
    await expect(mb01Row).toContainText('20.000');
    await expect(mb01Row).toContainText('Ngừng phục vụ');
    // Trả MB01 về trạng thái ban đầu cho FE08-25
    const mb01After = state.catalog.find((c) => c.code === 'MB01');
    mb01After.active = true;
    mb01After.unitPrice = 15000;
  });

  await runCase('FE08-24', async () => {
    await admin.page.getByRole('button', { name: 'Thêm dịch vụ' }).click();
    const dialog = admin.page.getByRole('dialog', { name: 'Thêm dịch vụ' });
    await dialog.getByLabel(/Mã dịch vụ/).fill('MB01');
    await dialog.getByLabel(/Tên món/).fill('Trùng mã');
    await dialog.getByLabel(/Đơn giá/).fill('20000');
    await dialog.getByRole('button', { name: 'Thêm dịch vụ' }).click();
    await expect(dialog.getByRole('alert')).toContainText('Mã dịch vụ đã tồn tại');
    await expect(dialog).toBeVisible();
    await expect(dialog.getByLabel(/Mã dịch vụ/)).toHaveValue('MB01');
    await dialog.getByRole('button', { name: 'Hủy bỏ' }).click();
  });

  await runCase('FE08-25', async () => {
    for (const r of ['MANAGER', 'RECEPTIONIST']) {
      const sess = await createSession(r, state);
      await sess.page.goto(`${appUrl}/services`);
      await expect(sess.page.getByText('MB01')).toBeVisible();
      await expect(sess.page.getByText('MB02')).toHaveCount(0);
      await expect(sess.page.getByRole('button', { name: 'Thêm dịch vụ' })).toHaveCount(0);
      await expect(sess.page.getByRole('button', { name: /Sửa dịch vụ/ })).toHaveCount(0);
      await expect(sess.page.getByRole('button', { name: /Ngừng phục vụ/ })).toHaveCount(0);
      assert.equal(sess.requests.filter((req) => req.method !== 'GET').length, 0);
      await sess.page.close();
    }
  });

  await runCase('FE08-26', async () => {
    const prevPosts = manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers').length;
    state.postVoucherDelayMs = 1000;
    await manager.page.getByRole('button', { name: 'Tạo voucher' }).click();
    const dialog = manager.page.getByRole('dialog', { name: 'Tạo voucher mới' });
    await dialog.getByLabel(/Mã voucher/).fill('SLOWSAVE');
    await dialog.getByLabel(/Giá trị/).fill('15');
    await dialog.getByLabel(/Số đêm tối thiểu/).fill('1');
    await dialog.getByLabel(/Hiệu lực từ/).fill('2027-02-01');
    await dialog.getByLabel(/Hiệu lực đến/).fill('2027-02-28');
    const saveBtn = dialog.getByRole('button', { name: 'Lưu' });
    await saveBtn.click();
    await saveBtn.click({ force: true }).catch(() => {});
    await saveBtn.click({ force: true }).catch(() => {});
    await expect(dialog).toBeHidden({ timeout: 5000 });
    const afterPosts = manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers').length;
    assert.equal(afterPosts - prevPosts, 1, 'Double click must only send 1 POST /vouchers');
  });

  await runCase('FE08-28', async () => {
    const prevPosts = manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers').length;
    await manager.page.getByRole('button', { name: 'Tạo voucher' }).click();
    const dialog = manager.page.getByRole('dialog', { name: 'Tạo voucher mới' });
    await dialog.getByLabel(/Mã voucher/).fill('MAXNIGHTERR');
    await dialog.getByLabel(/Giá trị/).fill('10');
    const nightsInput = dialog.getByLabel(/Số đêm tối thiểu/);
    await nightsInput.fill('32768');
    await dialog.getByLabel(/Hiệu lực từ/).fill('2027-03-01');
    await dialog.getByLabel(/Hiệu lực đến/).fill('2027-03-31');
    await dialog.getByRole('button', { name: 'Lưu' }).click();
    await expect(nightsInput).toHaveAttribute('aria-invalid', 'true');
    assert.equal(manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers').length, prevPosts);
  });

  await runCase('FE08-29', async () => {
    const prevPosts = manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers').length;
    const dialog = manager.page.getByRole('dialog', { name: 'Tạo voucher mới' });
    await dialog.getByLabel(/Mã voucher/).fill('MAXNIGHT32767');
    await dialog.getByLabel(/Số đêm tối thiểu/).fill('32767');
    const getAfter = manager.page.waitForResponse(
      (res) => new URL(res.url()).pathname === '/api/vouchers' && res.request().method() === 'GET',
    );
    await dialog.getByRole('button', { name: 'Lưu' }).click();
    await getAfter;
    const posts = manager.requests.filter((r) => r.method === 'POST' && r.pathname === '/api/vouchers');
    assert.equal(posts.length, prevPosts + 1);
    assert.equal(posts[posts.length - 1].body.minNights, 32767);
  });

  await admin.page.close();
  await manager.page.close();
  console.log(`ALL ${passed.length}/30 CASES PASSED: ${passed.join(', ')}`);
} finally {
  await browser.close();
  await server.close();
}
