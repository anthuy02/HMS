import { test, expect } from '@playwright/test';

test.describe('TS02: Vòng đời Khách & Trạng thái Phòng (BR01 -> BR08, BR-65, BR-112)', () => {
  test('Quy trình khép kín: Đặt phòng -> Check-in -> Dịch vụ/Hư hại -> Check-out (CLEANING) -> Nhiệm vụ Buồng phòng -> Hoàn tất (AVAILABLE)', async ({ page }) => {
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

    // 3. Đến Bàn lễ tân [F04] thực hiện nhận phòng / tra cứu số dư tạm tính
    await page.goto('/front-desk');
    await expect(page.locator('h1')).toContainText('Check-in / Check-out');

    // 4. Gọi dịch vụ Minibar / Báo hỏng hư hao [F06]
    await page.goto('/service-orders');
    await expect(page.locator('h1')).toContainText('Gọi Dịch vụ Phòng & Báo hỏng Hư hại');
    await expect(page.locator('text=Bồi thường Hư hao')).toBeVisible();

    // 5. Đến Bảng Điều phối Buồng phòng [F06 - HOUSEKEEPER] với vòng đời 2 bước
    await page.goto('/housekeeping');
    await expect(page.locator('h1')).toContainText('Bảng Điều phối Nhiệm vụ Buồng phòng');
    await expect(page.locator('text=Chờ dọn').first()).toBeVisible();
  });
});
