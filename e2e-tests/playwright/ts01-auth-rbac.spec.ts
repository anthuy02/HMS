import { test, expect } from '@playwright/test';

test.describe('TS01: Xác thực & Phân quyền Truy cập (RBAC - BR-70 -> BR-75 & F01)', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/login');
  });

  test('Chọn vai trò trong hộp thoại thêm nhân viên', async ({ page }) => {
    await page.goto('/users');
    await page.getByRole('button', { name: 'Thêm nhân viên' }).click();
    const modal = page.getByRole('dialog', { name: 'Thêm nhân viên mới' });
    const role = modal.getByRole('button', { name: 'Vai trò' });
    await expect(role).toContainText('Lễ tân');
    await role.click();
    await page.keyboard.press('Escape');
    await expect(modal).toBeVisible();
    await expect(modal.getByRole('listbox')).toBeHidden();
    await role.click();
    await modal.getByRole('option', { name: 'Quản lý' }).click();
    await expect(role).toContainText('Quản lý');
  });

  test('Menu tự đóng khi chuyển qua chiều rộng desktop', async ({ page }) => {
    await page.setViewportSize({ width: 767, height: 800 });
    await page.goto('/rooms');
    await page.getByRole('button', { name: 'Mở menu điều hướng' }).click();
    const menu = page.getByRole('dialog', { name: 'Menu điều hướng' });
    await expect(menu).toBeVisible();
    await page.setViewportSize({ width: 768, height: 800 });
    await expect(menu).toBeHidden();
    await page.getByRole('button', { name: 'Thêm phòng' }).click();
    await expect(page.getByRole('dialog', { name: 'Thêm phòng mới' })).toBeVisible();
  });

  test('Đăng xuất ở tab khác kết thúc phiên đang mở', async ({ page, context }) => {
    await page.goto('/users');
    const otherTab = await context.newPage();
    await otherTab.goto('/users');
    await expect(otherTab.getByRole('heading', { name: 'Quản lý nhân viên' })).toBeVisible();
    await page.locator('.hms-navbar').getByRole('button', { name: /Quản trị viên/ }).click();
    await page.getByRole('button', { name: 'Đăng xuất' }).click();
    await expect(otherTab).toHaveURL(/\/login$/);
    await expect(otherTab.getByRole('status')).toContainText('Phiên đăng nhập đã hết hạn');
  });

  test('TC_AUTH_01: ADMIN (admin01) đăng nhập thành công và truy cập được Quản trị hệ thống & Người dùng (/users, /system-settings)', async ({ page }) => {
    await page.fill('input[name="username"]', 'admin01');
    await page.fill('input[type="password"]', 'Hotel@2026');
    await page.click('button[type="submit"]');
    await page.waitForURL((url) => !url.pathname.includes('/login'));

    // Chuyển hướng thành công và có thể vào /users
    await page.goto('/users');
    await expect(page.locator('h1')).toContainText('Quản lý nhân viên');
    await expect(page.getByText('admin01', { exact: true })).toBeVisible();

    // ADMIN có thể vào /system-settings
    await page.goto('/system-settings');
    await expect(page.locator('h1')).toContainText('Cài đặt hệ thống');
  });

  test('TC_AUTH_04: Lễ tân (letan01 - RECEPTIONIST) truy cập trái quyền /users bị điều hướng sang 403 Forbidden', async ({ page }) => {
    await page.fill('input[name="username"]', 'letan01');
    await page.fill('input[type="password"]', 'Hotel@2026');
    await page.click('button[type="submit"]');
    await page.waitForURL((url) => !url.pathname.includes('/login'));

    // Cố tình truy cập trực tiếp URL chỉ dành cho ADMIN
    await page.goto('/users');

    // Kiểm tra màn hình 403 Forbidden được kích hoạt (TC_AUTH_04)
    await expect(page.locator('h2')).toContainText('Truy cập Bị từ chối');
    await expect(page.locator('code')).toContainText('/users');
  });

  test('TC_AUTH_05: Buồng phòng (donphong01 - HOUSEKEEPER) không thể truy cập Báo cáo Doanh thu (/reports)', async ({ page }) => {
    await page.fill('input[name="username"]', 'donphong01');
    await page.fill('input[type="password"]', 'Hotel@2026');
    await page.click('button[type="submit"]');
    await page.waitForURL((url) => !url.pathname.includes('/login'));

    await page.goto('/reports');
    // BR-77: đã đăng nhập nhưng thiếu quyền -> khối 403 tại URL cũ, không đá về /login
    await expect(page).toHaveURL(/\/reports$/);
    await expect(page.locator('h2')).toContainText('Truy cập Bị từ chối');
    await expect(page.getByRole('button', { name: 'Về trang làm việc chính' })).toBeVisible();
    // Menu chỉ còn mục được phép (Phòng, Nhiệm vụ dọn phòng)
    await expect(page.locator('aside').first().getByRole('link')).toHaveCount(2);
  });
});
