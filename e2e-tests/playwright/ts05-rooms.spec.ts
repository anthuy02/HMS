import { test, expect, Page } from '@playwright/test';

async function loginAs(page: Page, username: string) {
  await page.goto('/login');
  await page.fill('input[name="username"]', username);
  await page.fill('input[type="password"]', 'Hotel@2026');
  await page.click('button[type="submit"]');
  await page.waitForURL((url) => !url.pathname.includes('/login'));
}

test.describe('TS05: Quản lý Phòng, Loại phòng & Bảo trì (F02 - BR-65, BR-69, BR-79, BR-100..104)', () => {
  test('TS05-UI-01: Quản lý tạo phòng với số dài 10 ký tự thành công và hiện nhãn Trống', async ({ page }) => {
    await loginAs(page, 'quanly01');
    await page.goto('/rooms');

    await page.getByRole('button', { name: 'Thêm phòng' }).click();
    const dialog = page.getByRole('dialog', { name: 'Thêm phòng mới', exact: true });
    await expect(dialog).toBeVisible();

    await dialog.getByPlaceholder('Ví dụ: 104, 203...').fill('VIP1234567');
    await dialog.getByRole('button', { name: 'Tạo phòng mới', exact: true }).click();

    await expect(dialog).toBeHidden();
    const newRow = page.locator('tr').filter({ hasText: 'Phòng VIP1234567' });
    await expect(newRow).toBeVisible();
    await expect(newRow).toContainText('Trống');
  });

  test('TS05-UI-02: Tạo phòng với số dài 11 ký tự, có ký tự cấm, hoặc để rỗng bị chặn và giữ dữ liệu', async ({ page }) => {
    await loginAs(page, 'quanly01');
    await page.goto('/rooms');

    await page.getByRole('button', { name: 'Thêm phòng' }).click();
    const dialog = page.getByRole('dialog', { name: 'Thêm phòng mới', exact: true });
    const roomInput = dialog.getByPlaceholder('Ví dụ: 104, 203...');
    const submitBtn = dialog.getByRole('button', { name: 'Tạo phòng mới', exact: true });

    // 1. Để rỗng
    await roomInput.fill('');
    await submitBtn.click();
    await expect(dialog).toBeVisible();
    await expect(dialog.getByRole('alert')).toBeVisible();
    await expect(roomInput).toHaveValue('');

    // 2. Dài 11 ký tự
    await roomInput.fill('12345678901');
    await submitBtn.click();
    await expect(dialog).toBeVisible();
    await expect(dialog.getByRole('alert')).toBeVisible();
    await expect(roomInput).toHaveValue('12345678901');

    // 3. Có ký tự cấm
    await roomInput.fill('101-A!');
    await submitBtn.click();
    await expect(dialog).toBeVisible();
    await expect(dialog.getByRole('alert')).toBeVisible();
    await expect(roomInput).toHaveValue('101-A!');
  });

  test('TS05-UI-03: Tạo phòng trùng số khác hoa thường báo lỗi, giữ modal và dữ liệu đã nhập', async ({ page }) => {
    await loginAs(page, 'quanly01');
    await page.goto('/rooms');

    // Tạo phòng A1 trước
    await page.getByRole('button', { name: 'Thêm phòng' }).click();
    let dialog = page.getByRole('dialog', { name: 'Thêm phòng mới', exact: true });
    await dialog.getByPlaceholder('Ví dụ: 104, 203...').fill('A1');
    await dialog.getByRole('button', { name: 'Tạo phòng mới', exact: true }).click();
    await expect(dialog).toBeHidden();
    await expect(page.locator('tr').filter({ hasText: 'Phòng A1' })).toBeVisible();

    // Tạo lại phòng a1 (trùng không phân biệt hoa thường)
    await page.getByRole('button', { name: 'Thêm phòng' }).click();
    dialog = page.getByRole('dialog', { name: 'Thêm phòng mới', exact: true });
    const roomInput = dialog.getByPlaceholder('Ví dụ: 104, 203...');
    await roomInput.fill('a1');
    await dialog.getByRole('button', { name: 'Tạo phòng mới', exact: true }).click();

    await expect(dialog).toBeVisible();
    await expect(dialog.getByRole('alert')).toContainText('đã tồn tại');
    await expect(roomInput).toHaveValue('a1');
  });

  test('TS05-UI-04: Lý do bảo trì toàn khoảng trắng hoặc dài 201 ký tự sau trim không gửi được', async ({ page }) => {
    await loginAs(page, 'quanly01');
    await page.goto('/rooms');

    const row = page.locator('tr').filter({ hasText: 'Phòng 101' });
    await row.getByTitle('Tùy chọn trạng thái phòng').click();
    const maintenanceBtn = page.getByRole('button', { name: 'Đặt bảo trì', exact: true });
    await expect(maintenanceBtn).toBeVisible();
    await maintenanceBtn.click();

    const dialog = page.getByRole('dialog', { name: 'Đặt phòng 101 bảo trì', exact: true });
    const textarea = dialog.getByPlaceholder('Ví dụ: Sửa đường ống nước vệ sinh, bảo dưỡng điều hòa...');
    const submitBtn = dialog.getByRole('button', { name: 'Xác nhận bảo trì', exact: true });

    // 1. Toàn khoảng trắng
    await textarea.fill('     ');
    await expect(dialog).toContainText('0/200 ký tự');
    await submitBtn.click();
    await expect(dialog).toBeVisible();
    await expect(dialog.getByRole('alert')).toBeVisible();

    // 2. Dài 201 ký tự sau trim
    const tooLong = `  ${'a'.repeat(201)}  `;
    await textarea.fill(tooLong);
    await expect(dialog).toContainText('201/200 ký tự');
    await submitBtn.click();
    await expect(dialog).toBeVisible();
    await expect(dialog.getByRole('alert')).toBeVisible();
    await expect(textarea).toHaveValue(tooLong);
  });

  test('TS05-UI-05: Lý do bảo trì dài 200 ký tự thành công, phòng hiện Bảo trì và đổi nút sang Mở lại', async ({ page }) => {
    await loginAs(page, 'quanly01');
    await page.goto('/rooms');

    const row = page.locator('tr').filter({ hasText: 'Phòng 101' });
    await row.getByTitle('Tùy chọn trạng thái phòng').click();
    const maintenanceBtn = page.getByRole('button', { name: 'Đặt bảo trì', exact: true });
    await expect(maintenanceBtn).toBeVisible();
    await maintenanceBtn.click();

    const dialog = page.getByRole('dialog', { name: 'Đặt phòng 101 bảo trì', exact: true });
    const textarea = dialog.getByPlaceholder('Ví dụ: Sửa đường ống nước vệ sinh, bảo dưỡng điều hòa...');
    await textarea.fill('b'.repeat(200));
    await expect(dialog).toContainText('200/200 ký tự');
    await dialog.getByRole('button', { name: 'Xác nhận bảo trì', exact: true }).click();

    await expect(dialog).toBeHidden();
    await expect(row).toContainText('Bảo trì');

    // Mở lại menu thao tác: có Mở lại, không có Đặt bảo trì
    await row.getByTitle('Tùy chọn trạng thái phòng').click();
    await expect(page.getByRole('button', { name: 'Mở lại phòng', exact: true })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Đặt bảo trì', exact: true })).toHaveCount(0);
  });

  test('TS05-UI-06: Phòng RESERVED và OCCUPIED không có nút Đặt bảo trì và không có Xóa phòng', async ({ page }) => {
    await loginAs(page, 'quanly01');
    await page.goto('/rooms');

    // Kiểm tra trên danh sách
    const reservedRow = page.locator('tr').filter({ hasText: 'Phòng 102' });
    await expect(reservedRow).toContainText('Đã giữ chỗ');
    await expect(reservedRow.getByTitle('Tùy chọn trạng thái phòng')).toHaveCount(0);

    const occupiedRow = page.locator('tr').filter({ hasText: 'Phòng 103' });
    await expect(occupiedRow).toContainText('Đang sử dụng');
    await expect(occupiedRow.getByTitle('Tùy chọn trạng thái phòng')).toHaveCount(0);

    // Kiểm tra trên chế độ Sơ đồ
    await page.getByRole('button', { name: 'Sơ đồ', exact: true }).click();
    const reservedCard = page.getByRole('article').filter({ hasText: 'Phòng 102' });
    await expect(reservedCard.getByRole('button', { name: 'Đặt bảo trì', exact: true })).toHaveCount(0);
    await expect(reservedCard.getByRole('button', { name: 'Xóa phòng', exact: true })).toHaveCount(0);

    const occupiedCard = page.getByRole('article').filter({ hasText: 'Phòng 103' });
    await expect(occupiedCard.getByRole('button', { name: 'Đặt bảo trì', exact: true })).toHaveCount(0);
    await expect(occupiedCard.getByRole('button', { name: 'Xóa phòng', exact: true })).toHaveCount(0);
  });

  test('TS05-UI-07: Xóa phòng AVAILABLE mới tạo qua hộp xác nhận', async ({ page }) => {
    await loginAs(page, 'quanly01');
    await page.goto('/rooms');

    // Tạo phòng mới AVAILABLE
    await page.getByRole('button', { name: 'Thêm phòng' }).click();
    const createDialog = page.getByRole('dialog', { name: 'Thêm phòng mới', exact: true });
    await createDialog.getByPlaceholder('Ví dụ: 104, 203...').fill('DEL99');
    await createDialog.getByRole('button', { name: 'Tạo phòng mới', exact: true }).click();
    await expect(createDialog).toBeHidden();

    const newRow = page.locator('tr').filter({ hasText: 'Phòng DEL99' });
    await expect(newRow).toBeVisible();

    // Xóa qua menu và ConfirmModal
    await newRow.getByTitle('Tùy chọn trạng thái phòng').click();
    const deleteRoomBtn = page.getByRole('button', { name: 'Xóa phòng', exact: true });
    await expect(deleteRoomBtn).toBeVisible();
    await deleteRoomBtn.click();

    const confirmDialog = page.getByRole('dialog', { name: 'Xóa Phòng DEL99', exact: true });
    await expect(confirmDialog).toBeVisible();
    await confirmDialog.getByRole('button', { name: 'Xóa phòng', exact: true }).click();

    await expect(confirmDialog).toBeHidden();
    await expect(page.locator('tr').filter({ hasText: 'Phòng DEL99' })).toHaveCount(0);
  });

  test('TS05-UI-08: Lễ tân vào /rooms không có Thêm phòng, không có nút thao tác, vẫn thấy cột giá', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/rooms');

    await expect(page.getByRole('heading', { name: 'Quản lý phòng', exact: true })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Thêm phòng' })).toHaveCount(0);
    await expect(page.getByTitle('Chỉnh sửa thông tin phòng')).toHaveCount(0);
    await expect(page.getByTitle('Tùy chọn trạng thái phòng')).toHaveCount(0);

    // Vẫn thấy cột giá
    await expect(page.locator('th', { hasText: 'GIÁ (VNĐ/ĐÊM)' })).toBeVisible();
    await expect(page.locator('tr').filter({ hasText: 'Phòng 101' })).toContainText('600.000');
  });

  test('TS05-UI-09: Nhân viên dọn phòng vào /rooms thấy trạng thái phòng, không thấy giá, loại phòng hay nút thao tác', async ({ page }) => {
    await loginAs(page, 'donphong01');
    await page.goto('/rooms');

    // BR-79, PL-01: HOUSEKEEPER được xem trạng thái phòng; /room-types trả 403 nên loại và giá không hiện
    await expect(page).toHaveURL(/\/rooms$/);
    await expect(page.getByRole('heading', { name: 'Quản lý phòng', exact: true })).toBeVisible();
    const row = page.locator('tr').filter({ hasText: 'Phòng 101' });
    await expect(row).toBeVisible();
    await expect(row).toContainText('Trống');
    await expect(row).toContainText('Chưa xác định');
    await expect(row).not.toContainText('600.000');

    await expect(page.locator('th', { hasText: 'GIÁ (VNĐ/ĐÊM)' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Loại phòng', exact: true })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Thêm phòng' })).toHaveCount(0);
    await expect(page.getByTitle('Chỉnh sửa thông tin phòng')).toHaveCount(0);
    await expect(page.getByTitle('Tùy chọn trạng thái phòng')).toHaveCount(0);
  });

  test('TS05-UI-10: Admin sửa loại phòng có ô giá bị khóa, sửa sức chứa được, không có nút Thêm loại phòng', async ({ page }) => {
    await loginAs(page, 'admin01');
    await page.goto('/rooms');

    await page.getByRole('button', { name: 'Loại phòng', exact: true }).click();
    await expect(page.getByRole('heading', { name: /Danh mục loại phòng/ })).toBeVisible();
    await expect(page.getByRole('button', { name: /Thêm loại phòng/ })).toHaveCount(0);

    const standardRow = page.locator('tr').filter({ hasText: 'Standard' });
    await standardRow.getByRole('button', { name: 'Sửa', exact: true }).click();

    const dialog = page.getByRole('dialog', { name: /Chỉnh sửa loại phòng/ });
    await expect(dialog).toBeVisible();

    const rateInput = dialog.locator('input[name="baseNightlyRate"]');
    await expect(rateInput).toBeDisabled();

    const capInput = dialog.locator('input[name="maxCapacity"]');
    await expect(capInput).toBeEnabled();
    await capInput.fill('3');
    await dialog.getByRole('button', { name: 'Lưu thay đổi', exact: true }).click();

    await expect(dialog).toBeHidden();
    await expect(standardRow).toContainText('3 khách');
  });

  test('TS05-UI-11: Quản lý tạo loại phòng với sức chứa 0/7 hoặc giá 0/100.000.001 bị chặn', async ({ page }) => {
    await loginAs(page, 'quanly01');
    await page.goto('/rooms');

    await page.getByRole('button', { name: 'Loại phòng', exact: true }).click();
    await page.getByRole('button', { name: /Thêm loại phòng/ }).click();

    const dialog = page.getByRole('dialog', { name: 'Thêm loại phòng mới', exact: true });
    const nameInput = dialog.locator('input[name="name"]');
    const capInput = dialog.locator('input[name="maxCapacity"]');
    const rateInput = dialog.locator('input[name="baseNightlyRate"]');
    const submitBtn = dialog.getByRole('button', { name: 'Tạo loại phòng', exact: true });

    const invalidCases = [
      { name: 'InvalidCap0', cap: '0', rate: '500000' },
      { name: 'InvalidCap7', cap: '7', rate: '500000' },
      { name: 'InvalidRate0', cap: '2', rate: '0' },
      { name: 'InvalidRateOver', cap: '2', rate: '100000001' },
    ];

    for (const c of invalidCases) {
      await nameInput.fill(c.name);
      await capInput.fill(c.cap);
      await rateInput.fill(c.rate);
      await submitBtn.click();
      await expect(dialog).toBeVisible();
      await expect(dialog.getByRole('alert')).toBeVisible();
    }
  });

  test('TS05-UI-12: Quản lý tạo loại phòng với sức chứa 1/6 và giá 1/100.000.000 thành công', async ({ page }) => {
    await loginAs(page, 'quanly01');
    await page.goto('/rooms');

    await page.getByRole('button', { name: 'Loại phòng', exact: true }).click();

    // Biên dưới: sức chứa 1, giá 1
    await page.getByRole('button', { name: /Thêm loại phòng/ }).click();
    let dialog = page.getByRole('dialog', { name: 'Thêm loại phòng mới', exact: true });
    await dialog.locator('input[name="name"]').fill('MinBoundary');
    await dialog.locator('input[name="maxCapacity"]').fill('1');
    await dialog.locator('input[name="baseNightlyRate"]').fill('1');
    await dialog.getByRole('button', { name: 'Tạo loại phòng', exact: true }).click();
    await expect(dialog).toBeHidden();
    const minRow = page.locator('tr').filter({ hasText: 'MinBoundary' });
    await expect(minRow).toBeVisible();
    await expect(minRow).toContainText('1 khách');

    // Biên trên: sức chứa 6, giá 100.000.000
    await page.getByRole('button', { name: /Thêm loại phòng/ }).click();
    dialog = page.getByRole('dialog', { name: 'Thêm loại phòng mới', exact: true });
    await dialog.locator('input[name="name"]').fill('MaxBoundary');
    await dialog.locator('input[name="maxCapacity"]').fill('6');
    await dialog.locator('input[name="baseNightlyRate"]').fill('100000000');
    await dialog.getByRole('button', { name: 'Tạo loại phòng', exact: true }).click();
    await expect(dialog).toBeHidden();
    const maxRow = page.locator('tr').filter({ hasText: 'MaxBoundary' });
    await expect(maxRow).toBeVisible();
    await expect(maxRow).toContainText('6 khách');
    await expect(maxRow).toContainText('100.000.000');
  });

  test('TS05-UI-13: Chuyển sang chế độ Sơ đồ hiển thị đủ phòng và nhóm theo tầng dữ liệu', async ({ page }) => {
    await loginAs(page, 'quanly01');
    await page.goto('/rooms');

    // Tạo thêm 1 phòng mới (mock gán floor = 0 -> vào nhóm Chưa phân tầng)
    await page.getByRole('button', { name: 'Thêm phòng' }).click();
    const createDialog = page.getByRole('dialog', { name: 'Thêm phòng mới', exact: true });
    await createDialog.getByPlaceholder('Ví dụ: 104, 203...').fill('F01');
    await createDialog.getByRole('button', { name: 'Tạo phòng mới', exact: true }).click();
    await expect(createDialog).toBeHidden();

    // Đợi danh sách cập nhật đủ 7 phòng (6 seed + 1 mới)
    await expect(page.locator('tbody tr')).toHaveCount(7);

    // Chuyển sang Sơ đồ
    await page.getByRole('button', { name: 'Sơ đồ', exact: true }).click();

    await expect(page.getByRole('heading', { name: /Tầng 3 \(1 phòng\)/ })).toBeVisible();
    await expect(page.getByRole('heading', { name: /Tầng 2 \(2 phòng\)/ })).toBeVisible();
    await expect(page.getByRole('heading', { name: /Tầng 1 \(3 phòng\)/ })).toBeVisible();
    await expect(page.getByRole('heading', { name: /Chưa phân tầng \(1 phòng\)/ })).toBeVisible();

    await expect(page.getByRole('article')).toHaveCount(7);
  });
  test('TS05-UI-14: Xóa phòng duy nhất của trang cuối thì bảng quay về trang còn dữ liệu', async ({ page }) => {
    await loginAs(page, 'quanly01');
    await page.goto('/rooms');

    // 6 phòng mẫu + 4 phòng mới = 10 phòng, trang 2 (9 phòng/trang) chỉ có phòng P4
    for (const roomNumber of ['P1', 'P2', 'P3', 'P4']) {
      await page.getByRole('button', { name: 'Thêm phòng' }).click();
      const dialog = page.getByRole('dialog', { name: 'Thêm phòng mới', exact: true });
      await dialog.getByPlaceholder('Ví dụ: 104, 203...').fill(roomNumber);
      await dialog.getByRole('button', { name: 'Tạo phòng mới', exact: true }).click();
      await expect(dialog).toBeHidden();
    }

    await page.getByRole('button', { name: '2', exact: true }).click();
    await expect(page.locator('tbody tr')).toHaveCount(1);
    const lastRow = page.locator('tr').filter({ hasText: 'Phòng P4' });
    await expect(lastRow).toBeVisible();

    await lastRow.getByTitle('Tùy chọn trạng thái phòng').click();
    const deleteRoomBtn = page.getByRole('button', { name: 'Xóa phòng', exact: true });
    await expect(deleteRoomBtn).toBeVisible();
    await deleteRoomBtn.click();
    const confirmDialog = page.getByRole('dialog', { name: 'Xóa Phòng P4', exact: true });
    await confirmDialog.getByRole('button', { name: 'Xóa phòng', exact: true }).click();
    await expect(confirmDialog).toBeHidden();

    // Còn 9 phòng: bảng hiện trang 1 đủ 9 dòng, không trống
    await expect(page.locator('tbody tr')).toHaveCount(9);
    await expect(page.locator('tr').filter({ hasText: 'Phòng 101' })).toBeVisible();
    await expect(page.getByText('Không tìm thấy phòng phù hợp')).toHaveCount(0);
    await expect(page.getByRole('button', { name: '2', exact: true })).toHaveCount(0);
  });
});
