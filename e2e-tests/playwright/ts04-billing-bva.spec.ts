import { test, expect } from '@playwright/test';

test.describe('TS04: Hóa đơn chỉ đọc & Check-out 11 bước (BR-50, BR-53, BR-54, BR-84)', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/login');
    await page.fill('input[name="username"]', 'letan01');
    await page.fill('input[type="password"]', 'Hotel@2026');
    await page.click('button[type="submit"]');
    await page.waitForURL((url) => !url.pathname.includes('/login'));
  });

  test('TS04-UI-01: Sổ cái /billing hiển thị đúng cột G6 và không có nút Thanh toán / Chiết khấu / Sửa', async ({ page }) => {
    await page.goto('/billing');
    await expect(page.locator('h1')).toContainText('Hóa đơn / Quyết toán');

    for (const label of ['Số hóa đơn', 'Mã đơn', 'Phòng', 'Khách', 'Tổng', 'Cọc', 'Số dư sau cọc', 'Ngày phát hành']) {
      await expect(page.getByRole('columnheader', { name: label, exact: true })).toHaveCount(1);
    }

    await expect(page.getByText('Đã thu').first()).toBeVisible();
    await expect(page.getByText('Không phát sinh').first()).toBeVisible();
    await expect(page.getByText('Đã hoàn').first()).toBeVisible();

    await expect(page.getByRole('button', { name: /Thanh toán|Thu tiền/i })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Chiết khấu/i })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Sửa|Chỉnh sửa/i })).toHaveCount(0);
  });

  test('TS04-UI-02: Chi tiết hóa đơn mock hiển thị đủ 11 dòng theo đúng số oracle và chỉ đọc', async ({ page }) => {
    await page.goto('/billing/inv-201');
    await expect(page.locator('h1')).toContainText('INV-202610-201');

    const expectedRows: Record<string, string> = {
      roomCharge: '3.000.000 đ',
      holidaySurcharge: '0 đ',
      earlyCheckInSurcharge: '0 đ',
      lateCheckOutSurcharge: '300.000 đ',
      extraAdultSurcharge: '0 đ',
      extraChildSurcharge: '300.000 đ',
      discount: '- 200.000 đ',
      serviceFeeBase: '3.400.000 đ',
      serviceFee: '170.000 đ',
      extraServicesTotal: '200.000 đ',
      taxableAmount: '3.770.000 đ',
      vatAmount: '377.000 đ',
      totalAmount: '4.147.000 đ',
      depositPaid: '900.000 đ',
      amountDue: '3.247.000 đ',
    };

    for (const [key, value] of Object.entries(expectedRows)) {
      await expect(page.locator(`[data-breakdown-row="${key}"]`)).toContainText(value);
    }

    await expect(page.getByRole('button', { name: /Thanh toán|Thu tiền/i })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Chiết khấu|Áp dụng/i })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Sửa|Chỉnh sửa/i })).toHaveCount(0);
  });

  test('TS04-UI-03: Bấm In hóa đơn hiển thị bản in đủ thông tin và đúng 11 dòng như trang chi tiết', async ({ page }) => {
    await page.goto('/billing/inv-201');
    const detailValues = await page.locator('[data-breakdown-row] td').allInnerTexts();
    expect(detailValues.length).toBe(15);

    await page.getByRole('button', { name: 'In hóa đơn' }).click();
    const printArticle = page.locator('article.printable-invoice');
    await expect(printArticle).toBeVisible();
    await expect(printArticle).toContainText('INV-202610-201');
    await expect(printArticle).toContainText('DP00201');
    await expect(printArticle).toContainText('Nguyễn Minh Quân');
    await expect(printArticle).toContainText('Phòng 201');

    const printValues = await printArticle.locator('[data-breakdown-row] td').allInnerTexts();
    expect(printValues).toEqual(detailValues);
  });

  test('TS04-UI-04: Mở /billing/khong-ton-tai hiển thị Không tìm thấy hóa đơn và nút về danh sách', async ({ page }) => {
    await page.goto('/billing/khong-ton-tai');
    await expect(page.getByRole('heading', { name: 'Không tìm thấy hóa đơn' })).toBeVisible();

    const backButton = page.getByRole('button', { name: /Quay lại danh sách hóa đơn/i });
    await expect(backButton).toBeVisible();
    await backButton.click();
    await expect(page).toHaveURL(/\/billing$/);
  });

  test('TS04-UI-05: Bàn lễ tân (mock) check-out đơn CHECKED_IN và hóa đơn mới xuất hiện ở /billing với cùng tổng tiền', async ({ page }) => {
    await page.goto('/front-desk?tab=CHECK_OUT&date=2026-10-30');
    const row = page.getByRole('row').filter({ hasText: 'DP00123' });
    await expect(row).toBeVisible();

    await row.getByRole('button', { name: 'Check-out' }).click();
    const dialog = page.getByRole('dialog', { name: /Trả Phòng 101/ });
    await expect(dialog).toBeVisible();
    await expect(dialog.locator('[data-breakdown-row]')).toHaveCount(15);

    const previewTotal = (await dialog.locator('[data-breakdown-row="totalAmount"] td').innerText()).trim();
    expect(previewTotal).toMatch(/đ$/);

    await dialog.getByRole('button', { name: /check-out/i }).click();
    const successDialog = page.getByRole('dialog', { name: /Check-out thành công/ });
    await expect(successDialog).toBeVisible();
    await expect(successDialog).toContainText(previewTotal);

    await page.goto('/billing');
    const newInvoiceRow = page.getByRole('row').filter({ hasText: 'DP00123' });
    await expect(newInvoiceRow).toBeVisible();
    await expect(newInvoiceRow).toContainText(previewTotal);
  });
});
