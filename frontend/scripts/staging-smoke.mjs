import assert from 'node:assert/strict';
import { chromium, expect } from '@playwright/test';

const baseURL = process.env.HMS_SMOKE_BASE_URL || 'http://127.0.0.1:5173';
const browser = await chromium.launch();
try {
  const page = await browser.newPage({ baseURL, viewport: { width: 1280, height: 1600 } });
  const health = await page.request.get('/api/actuator/health');
  assert.equal(health.status(), 200, 'Health check through Nginx');
  assert.equal((await health.json()).status, 'UP');

  const unauthorized = await page.request.get('/api/auth/me');
  assert.equal(unauthorized.status(), 401, 'Unauthenticated request must reach Spring Security');

  await page.goto('/users');
  await expect(page).toHaveURL(/\/login$/);
  async function signIn(username) {
    await page.locator('input[name="username"]').fill(username);
    await page.locator('input[type="password"]').fill('Hotel@2026');
    const loginResult = page.waitForResponse((response) =>
      new URL(response.url()).pathname === '/api/auth/login' && response.request().method() === 'POST');
    await page.locator('button[type="submit"]').click();
    const login = await loginResult;
    assert.equal(login.status(), 200, 'Seed account must authenticate through the Nginx proxy');
    return login.json();
  }
  const { token } = await signIn('admin01');
  await expect(page).toHaveURL(/\/users$/);
  await expect(page.getByRole('heading', { name: 'Quản lý nhân viên' })).toBeVisible();
  await expect(page.getByText('admin01', { exact: true })).toBeVisible();

  assert.ok(typeof token === 'string' && token.length > 0, 'Spring must issue a token');
  const headers = { Authorization: `Bearer ${token}` };

  // Dữ liệu liên hệ có thể null; danh sách và modal vẫn hoạt động trên API thật.
  const usernameWithoutContact = `smoke_${Date.now()}`;
  const userWithoutContact = await page.request.post('/api/auth/users', {
    headers,
    data: { username: usernameWithoutContact, role: 'RECEPTIONIST', password: 'Hotel@2026' },
  });
  assert.equal(userWithoutContact.status(), 201, 'User without contact details must be created');
  const userData = await userWithoutContact.json();
  assert.equal(userData.fullName, usernameWithoutContact);
  assert.equal(userData.email, null);
  assert.equal(userData.phone, null);
  await page.reload();
  await expect(page.getByRole('heading', { name: 'Quản lý nhân viên' })).toBeVisible();
  const search = page.getByPlaceholder('Tìm theo tên đăng nhập, email, SĐT...');
  await search.fill(usernameWithoutContact);
  const userRow = page.locator('tr').filter({ hasText: usernameWithoutContact });
  await expect(userRow).toBeVisible();
  await userRow.getByRole('button', { name: `Đổi vai trò ${usernameWithoutContact}` }).click();
  const userDialog = page.getByRole('dialog', { name: 'Đổi vai trò' });
  await expect(userDialog).toBeVisible();
  await userDialog.getByRole('button', { name: 'Vai trò mới' }).click();
  await userDialog.getByRole('option', { name: 'Quản lý' }).click();
  const roleUpdate = page.waitForResponse((response) =>
    new URL(response.url()).pathname === `/api/auth/users/${userData.id}` && response.request().method() === 'PUT');
  await userDialog.getByRole('button', { name: 'Lưu vai trò' }).click();
  const roleResponse = await roleUpdate;
  assert.equal(roleResponse.status(), 200);
  const updatedUser = await roleResponse.json();
  assert.equal(updatedUser.role, 'MANAGER');
  assert.equal(updatedUser.email, null);
  assert.equal(updatedUser.phone, null);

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

  await page.goto('/system-settings');
  await expect(page.getByRole('tab', { name: 'Cọc / Phí / VAT' })).toHaveAttribute('aria-selected', 'true');
  await expect(page.getByRole('tab', { name: 'Thông tin khách sạn' })).toHaveCount(0);
  await page.getByRole('tab', { name: 'Tài khoản', exact: true }).click();
  await expect(page.getByLabel('Họ và tên')).toHaveValue(user.fullName || user.username);
  await expect(page.getByRole('button', { name: 'Cập nhật mật khẩu' })).toHaveCount(0);
  await page.getByRole('link', { name: 'Quản lý nhân viên' }).last().click();
  await expect(page).toHaveURL(/\/users$/);
  await search.fill(usernameWithoutContact);
  await userRow.getByRole('button', { name: `Đặt lại mật khẩu ${usernameWithoutContact}` }).click();
  const resetDialog = page.getByRole('dialog', { name: 'Đặt lại mật khẩu' });
  const newPassword = 'Smoke@2026-new';
  await resetDialog.getByLabel(/Mật khẩu mới/).fill(newPassword);
  const passwordReset = page.waitForResponse((response) =>
    new URL(response.url()).pathname === `/api/auth/users/${userData.id}/password` && response.request().method() === 'PUT');
  await resetDialog.getByRole('button', { name: 'Đặt lại mật khẩu', exact: true }).click();
  assert.equal((await passwordReset).status(), 204);
  await expect(resetDialog).toBeHidden();
  const resetLogin = await page.request.post('/api/auth/login', {
    data: { username: usernameWithoutContact, password: newPassword },
  });
  assert.equal(resetLogin.status(), 200, 'The employee must be able to sign in with the reset password');

  const rooms = await page.request.get('/api/rooms', { headers });
  assert.equal(rooms.status(), 200, 'Rooms must be available through the proxy');
  const seededRoom = (await rooms.json()).find((room) => room.roomNumber === '101');
  assert.ok(seededRoom, 'Seeded room 101 must come from the API');
  const directCleaning = await page.request.put(`/api/rooms/${seededRoom.id}`, {
    headers, data: { status: 'CLEANING' },
  });
  assert.equal(directCleaning.status(), 422, 'Room status cannot be set through PUT /rooms/{id} (BR-100)');

  // Exercise room creation and maintenance through the UI and the real API.
  await page.goto('/rooms');
  await page.getByRole('button', { name: 'Thêm phòng' }).click();
  const dialog = page.getByRole('dialog', { name: 'Thêm phòng mới' });
  const roomNumber = `T${Date.now().toString().slice(-8)}`;
  await dialog.getByPlaceholder('Ví dụ: 104, 203...').fill(roomNumber);
  const createResult = page.waitForResponse((response) =>
    new URL(response.url()).pathname === '/api/rooms' && response.request().method() === 'POST');
  await dialog.getByRole('button', { name: 'Tạo phòng mới' }).click();
  const created = await createResult;
  assert.equal(created.status(), 201);
  const createdRoom = await created.json();
  assert.equal(createdRoom.roomNumber, roomNumber);
  const row = page.locator('tr').filter({ hasText: 'Phòng 101' });
  await expect(row).toBeVisible();
  await row.getByTitle('Tùy chọn trạng thái phòng').click();
  await page.getByRole('button', { name: 'Đặt bảo trì' }).click();
  const maintenanceDialog = page.getByRole('dialog', { name: 'Đặt phòng 101 bảo trì' });
  await expect(maintenanceDialog.getByText('Thêm phòng thành công')).toBeVisible();
  await page.getByPlaceholder('Ví dụ: Sửa đường ống nước vệ sinh, bảo dưỡng điều hòa...').fill('Kiểm tra thiết bị');
  const maintenanceResult = page.waitForResponse((response) =>
    new URL(response.url()).pathname === `/api/rooms/${seededRoom.id}/out-of-service` && response.request().method() === 'POST');
  await page.getByRole('button', { name: 'Xác nhận bảo trì' }).click();
  assert.equal((await maintenanceResult).status(), 200);
  await expect(row).toContainText('Bảo trì');

  // FE-04 on BE-04: duplicate room number is case-insensitive (BR-100, 409) and keeps the dialog open.
  await page.getByRole('button', { name: 'Thêm phòng' }).click();
  const duplicateDialog = page.getByRole('dialog', { name: 'Thêm phòng mới' });
  await duplicateDialog.getByPlaceholder('Ví dụ: 104, 203...').fill(roomNumber.toLowerCase());
  const duplicateResult = page.waitForResponse((response) =>
    new URL(response.url()).pathname === '/api/rooms' && response.request().method() === 'POST');
  await duplicateDialog.getByRole('button', { name: 'Tạo phòng mới' }).click();
  assert.equal((await duplicateResult).status(), 409, 'Room numbers are unique ignoring case (BR-100)');
  await expect(duplicateDialog.getByRole('alert')).toBeVisible();
  await expect(duplicateDialog.getByPlaceholder('Ví dụ: 104, 203...')).toHaveValue(roomNumber.toLowerCase());
  await duplicateDialog.getByRole('button', { name: 'Hủy' }).click();

  // Edit sends only roomNumber and roomTypeId (BR-100), then delete goes through the confirm dialog (BR-102).
  const renamedNumber = `${roomNumber}E`;
  await page.getByRole('button', { name: `Chỉnh sửa phòng ${roomNumber}` }).click();
  const editDialog = page.getByRole('dialog', { name: `Chỉnh sửa phòng ${roomNumber}` });
  await editDialog.getByPlaceholder('Ví dụ: 104, 203...').fill(renamedNumber);
  const editResult = page.waitForResponse((response) =>
    new URL(response.url()).pathname === `/api/rooms/${createdRoom.id}` && response.request().method() === 'PUT');
  await editDialog.getByRole('button', { name: 'Lưu thay đổi' }).click();
  const edited = await editResult;
  assert.equal(edited.status(), 200, 'Room edit must succeed through the real API');
  assert.deepEqual(Object.keys(JSON.parse(edited.request().postData() ?? '{}')).sort(), ['roomNumber', 'roomTypeId']);
  const renamedRow = page.locator('tr').filter({ hasText: `Phòng ${renamedNumber}` });
  await expect(renamedRow).toBeVisible();
  await renamedRow.getByTitle('Tùy chọn trạng thái phòng').click();
  await page.getByRole('button', { name: 'Xóa phòng', exact: true }).click();
  const deleteDialog = page.getByRole('dialog', { name: `Xóa Phòng ${renamedNumber}` });
  const deleteResult = page.waitForResponse((response) =>
    new URL(response.url()).pathname === `/api/rooms/${createdRoom.id}` && response.request().method() === 'DELETE');
  await deleteDialog.getByRole('button', { name: 'Xóa phòng', exact: true }).click();
  assert.equal((await deleteResult).status(), 204, 'An unused AVAILABLE room can be deleted (BR-102)');
  await expect(renamedRow).toHaveCount(0);

  // Admin edits a room type with the price locked; the unchanged price is accepted (BR-101).
  await page.getByRole('button', { name: 'Loại phòng', exact: true }).click();
  await expect(page.getByRole('button', { name: /Thêm loại phòng/ })).toHaveCount(0);
  const standardType = page.locator('tr').filter({ hasText: 'Standard' });
  await standardType.first().getByRole('button', { name: 'Sửa', exact: true }).click();
  const typeDialog = page.getByRole('dialog', { name: /Chỉnh sửa loại phòng/ });
  await expect(typeDialog.locator('input[name="baseNightlyRate"]')).toBeDisabled();
  const typeResult = page.waitForResponse((response) =>
    /^\/api\/room-types\/[^/]+$/.test(new URL(response.url()).pathname) && response.request().method() === 'PUT');
  await typeDialog.getByRole('button', { name: 'Lưu thay đổi' }).click();
  assert.equal((await typeResult).status(), 200, 'Admin may save a room type without changing its price (BR-101)');
  await expect(typeDialog).toBeHidden();

  // BR-79: housekeeping sees room status; the real API answers 403 on /room-types, so type and price stay hidden.
  const housekeeperContext = await browser.newContext({ baseURL });
  const housekeeper = await housekeeperContext.newPage();
  await housekeeper.goto('/login');
  await housekeeper.locator('input[name="username"]').fill('donphong01');
  await housekeeper.locator('input[type="password"]').fill('Hotel@2026');
  await housekeeper.locator('button[type="submit"]').click();
  await expect(housekeeper).not.toHaveURL(/\/login$/);
  const housekeeperTypes = housekeeper.waitForResponse((response) =>
    new URL(response.url()).pathname === '/api/room-types');
  await housekeeper.goto('/rooms');
  assert.equal((await housekeeperTypes).status(), 403, 'Housekeeping must not read room types or prices (BR-79)');
  const housekeeperRow = housekeeper.locator('tr').filter({ hasText: 'Phòng 101' });
  await expect(housekeeperRow).toContainText('Chưa xác định');
  await expect(housekeeper.locator('th', { hasText: 'GIÁ' })).toHaveCount(0);
  await expect(housekeeper.getByTitle('Tùy chọn trạng thái phòng')).toHaveCount(0);
  await housekeeperContext.close();

  // Front desk defaults to the Vietnam business date, independent of browser timezone.
  const receptionistContext = await browser.newContext({ baseURL, timezoneId: 'America/Los_Angeles' });
  const receptionist = await receptionistContext.newPage();
  await receptionist.clock.install({ time: new Date('2026-12-13T18:00:00Z') });
  await receptionist.goto('/login');
  await receptionist.locator('input[name="username"]').fill('letan01');
  await receptionist.locator('input[type="password"]').fill('Hotel@2026');
  await receptionist.locator('button[type="submit"]').click();
  await expect(receptionist).not.toHaveURL(/\/login$/);
  await receptionist.goto('/front-desk');
  await expect(receptionist.getByRole('button', { name: /14\/12\/2026/ })).toBeVisible();
  await receptionist.goto('/front-desk?date=2026-12-20');
  await expect(receptionist.getByRole('button', { name: /20\/12\/2026/ })).toBeVisible();
  // The catalog may use mixed-case names; ensure they do not duplicate mock defaults.
  await receptionist.route('**/api/room-types', async (route) => {
    const response = await route.fetch();
    const types = await response.json();
    await route.fulfill({ response, json: types.map((type) => ({
      ...type, name: type.name.toUpperCase() === 'STANDARD' ? 'Standard' : type.name,
    })) });
  });
  await receptionist.goto('/reservations');
  await receptionist.getByRole('button', { name: 'Thêm đặt phòng' }).click();
  const booking = receptionist.getByRole('dialog', { name: 'Tạo đặt phòng mới' });
  await booking.getByLabel('Chọn loại phòng').click();
  const standardOptions = booking.getByRole('option', { name: /standard/i });
  await expect(standardOptions).toHaveCount(1);
  await expect(standardOptions).toContainText('600.000');
  // A 403 on /room-types for any role other than housekeeping is shown as an error, not replaced by defaults.
  await receptionist.unroute('**/api/room-types');
  await receptionist.route('**/api/room-types', (route) =>
    route.fulfill({ status: 403, json: { status: 403, error: 'Forbidden', code: 'ACCESS_DENIED', message: 'Bạn không có quyền xem loại phòng.' } }));
  await receptionist.goto('/rooms');
  await expect(receptionist.getByRole('alert')).toContainText('Bạn không có quyền xem loại phòng.');
  await expect(receptionist.getByText('Chưa xác định')).toHaveCount(0);
  await receptionistContext.close();

  // BR-77: Admin is signed in but not allowed on reservations (front desk and management only),
  // so the client shows the inline 403 view at the same URL instead of redirecting to /login.
  await page.goto('/reservations');
  await expect(page.getByRole('alert')).toContainText('Truy cập Bị từ chối');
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
  await page.unroute('**/api/rooms');
  const { token: receptionistToken } = await signIn('letan01');
  await page.locator('.hms-navbar').getByRole('button', { name: /Lễ tân/ }).click();
  const logout = page.waitForResponse((response) =>
    new URL(response.url()).pathname === '/api/auth/logout' && response.request().method() === 'POST');
  await page.getByRole('button', { name: 'Đăng xuất' }).click();
  assert.equal((await logout).status(), 200);
  await expect(page).toHaveURL(/\/login$/);
  const afterLogout = await page.request.get('/api/auth/me', {
    headers: { Authorization: `Bearer ${receptionistToken}` },
  });
  assert.equal(afterLogout.status(), 401, 'Logout must revoke the token on the server');

  // Read-only Manager smoke check for FE-08: GET /vouchers and GET /holidays return 200.
  const managerContext = await browser.newContext({ baseURL });
  const managerPage = await managerContext.newPage();
  await managerPage.goto('/login');
  await managerPage.locator('input[name="username"]').fill('quanly01');
  await managerPage.locator('input[type="password"]').fill('Hotel@2026');
  await managerPage.locator('button[type="submit"]').click();
  await expect(managerPage).not.toHaveURL(/\/login$/);
  await managerPage.goto('/system-settings');
  const vouchersReq = managerPage.waitForResponse(
    (response) => new URL(response.url()).pathname === '/api/vouchers' && response.request().method() === 'GET',
  );
  await managerPage.getByRole('tab', { name: 'Voucher' }).click();
  assert.equal((await vouchersReq).status(), 200, 'Manager must be able to read /api/vouchers');
  const holidaysReq = managerPage.waitForResponse(
    (response) => new URL(response.url()).pathname === '/api/holidays' && response.request().method() === 'GET',
  );
  await managerPage.getByRole('tab', { name: 'Ngày lễ' }).click();
  assert.equal((await holidaysReq).status(), 200, 'Manager must be able to read /api/holidays');
  await managerContext.close();

  const bookingPage = await browser.newPage({ baseURL });
  const businessDate = new Intl.DateTimeFormat('sv-SE', {
    timeZone: 'Asia/Ho_Chi_Minh', year: 'numeric', month: '2-digit', day: '2-digit',
  }).format();
  const tomorrowMorning = new Date(`${businessDate}T08:00:00+07:00`);
  tomorrowMorning.setUTCDate(tomorrowMorning.getUTCDate() + 1);
  await bookingPage.clock.setFixedTime(tomorrowMorning);
  await bookingPage.goto('/login');
  await bookingPage.locator('input[name="username"]').fill('letan01');
  await bookingPage.locator('input[type="password"]').fill('Hotel@2026');
  await bookingPage.locator('button[type="submit"]').click();
  await expect(bookingPage).not.toHaveURL(/\/login$/);
  await bookingPage.goto('/reservations');
  await bookingPage.getByRole('button', { name: 'Thêm đặt phòng' }).click();
  const hourly = bookingPage.getByRole('dialog', { name: 'Tạo đặt phòng mới' });
  await hourly.getByRole('radio', { name: 'Theo giờ' }).check();
  await hourly.getByPlaceholder('Nguyễn Văn A').fill('Khách thử đặt phòng theo giờ');
  await hourly.getByPlaceholder('0901234567').fill('0901234567');
  await hourly.getByLabel('Giờ nhận phòng').fill('09:30');
  const hourlyResult = bookingPage.waitForResponse((response) =>
    new URL(response.url()).pathname === '/api/reservations' && response.request().method() === 'POST');
  await hourly.getByRole('button', { name: 'Tạo đặt phòng', exact: true }).click();
  const createdHourly = await hourlyResult;
  assert.equal(createdHourly.status(), 201);
  assert.match(createdHourly.request().headers()['idempotency-key'], /^[\da-f-]{36}$/i);
  assert.equal(createdHourly.request().postDataJSON().bookingType, 'HOURLY');
  assert.equal(createdHourly.request().postDataJSON().hourlyStartTime, '09:30');
  const { reservationCode } = await createdHourly.json();
  await expect(hourly).toBeHidden();
  await expect(bookingPage.getByRole('row').filter({ hasText: reservationCode })).toBeVisible();
  await bookingPage.close();

  console.log('PASS: Login, HTTP 400/405, room create/duplicate/edit/delete/maintenance, room-type edit and 403 handling by role, Vietnam date, permission denial, simulated expiry, logout revocation, read-only config, admin password reset, and hourly booking through the real API.');
} finally {
  await browser.close();
}
