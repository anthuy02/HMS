import { test, expect } from '@playwright/test';

async function loginAs(page: import('@playwright/test').Page, username: string) {
  await page.goto('/login');
  await page.fill('input[name="username"]', username);
  await page.fill('input[type="password"]', 'Hotel@2026');
  await page.click('button[type="submit"]');
  await page.waitForURL((url) => !url.pathname.includes('/login'));
}

test.describe('TS06: Cấu hình hệ thống, Ngày lễ, Voucher & Danh mục dịch vụ (FE-08)', () => {
  test('TS06-UI-01: Admin đổi VAT thành 8, lưu, tải lại trang thì VAT hiện 8', async ({ page }) => {
    await loginAs(page, 'admin01');
    await page.goto('/system-settings');
    await expect(page.locator('h1')).toContainText('Cài đặt hệ thống');

    await page.getByRole('tab', { name: 'Cọc / Phí / VAT' }).click();
    const vatInput = page.getByLabel(/Thuế VAT/);
    await vatInput.fill('8');
    await page.getByRole('button', { name: 'Lưu tham số' }).click();
    await expect(page.getByText('Đã cập nhật tham số hệ thống thành công.')).toBeVisible();

    await page.reload();
    await page.getByRole('tab', { name: 'Cọc / Phí / VAT' }).click();
    await expect(page.getByLabel(/Thuế VAT/)).toHaveValue('8');
  });

  test('TS06-UI-02: Quản lý tạo voucher hợp lệ, tải lại trang thì voucher có trong bảng', async ({ page }) => {
    await loginAs(page, 'quanly01');
    await page.goto('/system-settings');

    await page.getByRole('tab', { name: 'Voucher' }).click();
    await page.getByRole('button', { name: 'Tạo voucher' }).click();
    const dialog = page.getByRole('dialog', { name: 'Tạo voucher mới' });

    await dialog.getByLabel(/Mã voucher/).fill('WINTER20');
    await dialog.getByLabel(/Giá trị/).fill('20');
    await dialog.getByLabel(/Trần giảm tối đa/).fill('250000');
    await dialog.getByLabel(/Số đêm tối thiểu/).fill('2');
    await dialog.getByLabel(/Hiệu lực từ/).fill('2027-01-01');
    await dialog.getByLabel(/Hiệu lực đến/).fill('2027-03-31');
    await dialog.getByRole('button', { name: 'Lưu' }).click();

    await expect(dialog).toBeHidden();
    await expect(page.getByRole('row').filter({ hasText: 'WINTER20' })).toBeVisible();

    await page.reload();
    await page.getByRole('tab', { name: 'Voucher' }).click();
    await expect(page.getByRole('row').filter({ hasText: 'WINTER20' })).toBeVisible();
  });

  test('TS06-UI-03: Lễ tân mở 3 tab cấu hình và /services không có nút ghi nào', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/system-settings');

    // Tab Cọc / Phí / VAT (mặc định của Lễ tân)
    await expect(page.getByRole('tab', { name: 'Cọc / Phí / VAT' })).toHaveAttribute('aria-selected', 'true');
    await expect(page.getByLabel(/Tỷ lệ cọc/)).toBeDisabled();
    await expect(page.getByLabel(/Phí dịch vụ/)).toBeDisabled();
    await expect(page.getByLabel(/Thuế VAT/)).toBeDisabled();
    await expect(page.getByRole('button', { name: 'Lưu tham số' })).toHaveCount(0);

    // Tab Ngày lễ
    await page.getByRole('tab', { name: 'Ngày lễ' }).click();
    await expect(page.getByRole('button', { name: 'Thêm ngày lễ' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Sửa ngày lễ/ })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Xóa ngày lễ/ })).toHaveCount(0);

    // Tab Voucher
    await page.getByRole('tab', { name: 'Voucher' }).click();
    await expect(page.getByRole('button', { name: 'Tạo voucher' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Sửa voucher/ })).toHaveCount(0);

    // Trang /services
    await page.goto('/services');
    await expect(page.getByRole('heading', { name: 'Danh mục dịch vụ' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Thêm dịch vụ' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Sửa dịch vụ/ })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Ngừng phục vụ/ })).toHaveCount(0);
  });

  test('TS06-UI-04: Chuyển đổi ngày lễ dạng cũ dd-MM trong localStorage sang MM-dd mà không ảnh hưởng ngày người dùng tự thêm', async ({ page }) => {
    await loginAs(page, 'admin01');

    // Ghi dữ liệu ngày lễ dạng cũ sau khi mockDb.init() đã seed users (tránh reset()).
    // Trình duyệt trước FE-08 chưa có dấu định dạng, nên xóa dấu mà reset() vừa ghi.
    await page.evaluate(() => {
      localStorage.removeItem('hms_mock_v12_holidays_format');
      localStorage.setItem(
        'hms_mock_v12_holidays',
        JSON.stringify([
          { monthDay: '01-01', name: 'Tết Dương lịch' },
          { monthDay: '30-04', name: 'Ngày Giải phóng miền Nam' },
          { monthDay: '01-05', name: 'Quốc tế Lao động' },
          { monthDay: '02-09', name: 'Quốc khánh' },
          { monthDay: '02-09', name: 'Ngày thử' },
        ]),
      );
    });

    await page.goto('/system-settings');
    await page.getByRole('tab', { name: 'Ngày lễ' }).click();

    await expect(page.getByRole('row').filter({ hasText: 'Tết Dương lịch' })).toContainText('01/01');
    await expect(page.getByRole('row').filter({ hasText: 'Ngày Giải phóng miền Nam' })).toContainText('30/04');
    await expect(page.getByRole('row').filter({ hasText: 'Quốc tế Lao động' })).toContainText('01/05');
    await expect(page.getByRole('row').filter({ hasText: 'Quốc khánh' })).toContainText('02/09');
    await expect(page.getByRole('row').filter({ hasText: 'Ngày thử' })).toContainText('09/02');

    await expect(page.getByText('04/30')).toHaveCount(0);
    await expect(page.getByText('05/01')).toHaveCount(0);

    const stored = await page.evaluate(() =>
      JSON.parse(localStorage.getItem('hms_mock_v12_holidays') || '[]') as { monthDay: string; name: string }[],
    );
    expect(stored).toEqual(
      expect.arrayContaining([
        { monthDay: '01-01', name: 'Tết Dương lịch' },
        { monthDay: '04-30', name: 'Ngày Giải phóng miền Nam' },
        { monthDay: '05-01', name: 'Quốc tế Lao động' },
        { monthDay: '09-02', name: 'Quốc khánh' },
        { monthDay: '02-09', name: 'Ngày thử' },
      ]),
    );
  });

  test('TS06-UI-05: Ngày đích đã có bản ghi thì giữ bản ghi đó; chuyển đổi chỉ chạy một lần', async ({ page }) => {
    await loginAs(page, 'admin01');

    // Seed cũ 02-09 "Quốc khánh" (thực ra là 2/9) và một ngày tự thêm đúng ngày đích 09-02.
    await page.evaluate(() => {
      localStorage.removeItem('hms_mock_v12_holidays_format');
      localStorage.setItem(
        'hms_mock_v12_holidays',
        JSON.stringify([
          { monthDay: '02-09', name: 'Quốc khánh' },
          { monthDay: '09-02', name: 'Lễ tùy chỉnh' },
        ]),
      );
    });

    await page.goto('/system-settings');
    await page.getByRole('tab', { name: 'Ngày lễ' }).click();

    // Ngày tự thêm ở 09-02 còn nguyên; dòng seed cũ trùng ngày đích bị bỏ.
    await expect(page.getByRole('row').filter({ hasText: 'Lễ tùy chỉnh' })).toContainText('02/09');
    await expect(page.getByRole('row').filter({ hasText: 'Quốc khánh' })).toHaveCount(0);

    // Sau chuyển đổi, Admin thêm 02-09 trùng cả mã lẫn tên seed cũ: phải giữ đúng 02-09 (9/2).
    await page.getByRole('button', { name: 'Thêm ngày lễ' }).click();
    const dialog = page.getByRole('dialog', { name: 'Thêm ngày lễ' });
    await dialog.getByLabel(/Ngày lễ/).fill('02-09');
    await dialog.getByLabel(/Tên ngày lễ/).fill('Quốc khánh');
    await dialog.getByRole('button', { name: 'Thêm ngày lễ' }).click();
    await expect(dialog).toBeHidden();

    await page.reload();
    await page.getByRole('tab', { name: 'Ngày lễ' }).click();
    await expect(page.getByRole('row').filter({ hasText: 'Quốc khánh' })).toContainText('09/02');
    await expect(page.getByRole('row').filter({ hasText: 'Lễ tùy chỉnh' })).toContainText('02/09');

    const stored = await page.evaluate(() =>
      JSON.parse(localStorage.getItem('hms_mock_v12_holidays') || '[]') as { monthDay: string; name: string }[],
    );
    expect(stored).toHaveLength(2);
    expect(stored).toEqual(
      expect.arrayContaining([
        { monthDay: '09-02', name: 'Lễ tùy chỉnh' },
        { monthDay: '02-09', name: 'Quốc khánh' },
      ]),
    );
  });
});
