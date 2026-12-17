import { test, expect } from '@playwright/test';

test.describe('TS02: Vòng đời Khách & Trạng thái Phòng (BR01 -> BR08, BR-65, BR-112)', () => {
  test('Không chuyển phòng trống sang dọn dẹp từ trang Phòng', async ({ page }) => {
    await page.goto('/rooms');
    const availableRoom = page.locator('tr').filter({ hasText: 'Phòng 101' });
    await availableRoom.getByTitle('Tùy chọn trạng thái phòng').click();
    await expect(page.getByRole('button', { name: 'Đặt bảo trì' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Đổi sang dọn dẹp' })).toHaveCount(0);
  });

  test('Truy cập các màn hình lễ tân và hoàn tất nhiệm vụ buồng phòng', async ({ page }) => {
    // 1. Đăng nhập với quyền Lễ tân letan01
    await page.goto('/login');
    await page.fill('input[name="username"]', 'letan01');
    await page.fill('input[type="password"]', 'Hotel@2026');
    await page.click('button[type="submit"]');
    await page.waitForURL((url) => !url.pathname.includes('/login'));

    // 2. Vào màn hình Đặt phòng [F03] và mở form tạo đơn mới (hỗ trợ Nightly & Hourly)
    await page.goto('/reservations');
    await expect(page.locator('h1')).toContainText('Quản lý đặt phòng');
    await page.click('text=+ Thêm đặt phòng');

    // Kiểm tra tùy chọn Theo đêm và Theo giờ
    await expect(page.getByText('Theo đêm', { exact: true })).toBeVisible();
    await expect(page.getByText('Theo giờ', { exact: true })).toBeVisible();

    const booking = page.locator('dialog[open]');
    await booking.locator('button[aria-haspopup="dialog"]').first().click();
    const calendar = booking.getByRole('dialog', { name: 'Chọn ngày' });
    await calendar.getByRole('button', { name: 'Hôm nay' }).click();
    await expect(calendar).toBeHidden();
    await expect(booking).toBeVisible();

    // 3. Đến Bàn lễ tân [F04] thực hiện nhận phòng / tra cứu số dư tạm tính
    await page.goto('/front-desk');
    await expect(page.locator('h1')).toContainText('Check-in / Check-out');

    // 4. Gọi dịch vụ Minibar / Báo hỏng hư hao [F06]
    await page.goto('/service-orders');
    await expect(page.locator('h1')).toContainText('Gọi Dịch vụ Phòng & Báo hỏng Hư hại');
    await expect(page.locator('text=Bồi thường Hư hao')).toBeVisible();

    // 5. Lễ tân xem danh sách nhiệm vụ buồng phòng
    await page.goto('/housekeeping');
    await expect(page.getByRole('heading', { name: 'Công việc dọn phòng' })).toBeVisible();
    await expect(page.locator('text=Chờ dọn').first()).toBeVisible();

    // 6. Nhân viên buồng phòng nhận phòng và xác nhận đã dọn xong
    await page.goto('/login');
    await page.fill('input[name="username"]', 'donphong01');
    await page.fill('input[type="password"]', 'Hotel@2026');
    await page.click('button[type="submit"]');
    await expect(page).toHaveURL(/\/housekeeping$/);

    const task = page.getByRole('article').filter({ hasText: 'Phòng 202' });
    await task.getByRole('button', { name: 'Nhận & Bắt đầu dọn' }).click();
    await expect(task.getByText('Đang dọn', { exact: true })).toBeVisible();
    await task.getByRole('button', { name: 'Đánh dấu đã dọn xong' }).click();
    await page.getByRole('button', { name: 'Xác nhận đã dọn xong' }).click();
    await expect(task).toHaveCount(0);

    const roomStatus = await page.evaluate(() => {
      const rooms = JSON.parse(localStorage.getItem('hms_mock_v12_rooms') || '[]');
      return rooms.find((room: { roomNumber: string }) => room.roomNumber === '202')?.status;
    });
    expect(roomStatus).toBe('AVAILABLE');
  });
});
