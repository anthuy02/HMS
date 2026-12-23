import { test, expect, Page } from '@playwright/test';

async function loginAs(page: Page, username: string) {
  await page.goto('/login');
  await page.fill('input[name="username"]', username);
  await page.fill('input[type="password"]', 'Hotel@2026');
  await page.click('button[type="submit"]');
  await page.waitForURL((url) => !url.pathname.includes('/login'));
}

async function searchReservationRow(page: Page, code: string) {
  const searchInput = page.getByPlaceholder('Tìm kiếm mã, khách hàng...');
  await searchInput.fill(code);
  const row = page.locator('tbody tr').filter({ hasText: code });
  await expect(row).toBeVisible();
  return row;
}

test.describe('TS02: Thao tác trên đơn đặt phòng & Hiển thị No-Show (FE-05)', () => {
  test('TS02-UI-01: Lễ tân mở hủy cho đơn NIGHTLY CONFIRMED', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/reservations');
    await expect(page.locator('h1')).toContainText('Quản lý đặt phòng');

    const row = await searchReservationRow(page, 'DP00201');
    await row.getByRole('button', { name: 'Hủy đơn' }).click();

    const dialog = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn DP00201/ });
    await expect(dialog).toBeVisible();
    await expect(dialog).toContainText(
      '≥ 24 giờ trước 14:00 ngày nhận phòng hoàn 100%; 12–24 giờ hoàn 50%; dưới 12 giờ hoặc sau giờ nhận phòng không hoàn',
    );
    // Không có số tiền dự kiến trong modal hủy
    await expect(dialog).not.toContainText('600.000');

    await dialog.getByRole('button', { name: 'Xác nhận Hủy phòng' }).click();
    await expect(dialog).toBeHidden();

    // Thông báo chứa refundAmount định dạng vi-VN lấy từ mock (600.000 đ)
    await expect(page.getByText(/Đã hoàn 600\.000 đ/)).toBeVisible();
    await expect(row).toContainText('Đã hủy');
    await expect(row.getByRole('button', { name: 'Hủy đơn' })).toHaveCount(0);
    await expect(row.getByRole('button', { name: 'Đổi lịch' })).toHaveCount(0);
    await expect(row.getByRole('button', { name: 'Sửa khách' })).toHaveCount(0);
  });

  test('TS02-UI-02: Nút theo trạng thái CHECKED_IN, CHECKED_OUT, CANCELLED, NO_SHOW', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/reservations');

    const checkedInRow = await searchReservationRow(page, 'DP00123');
    await expect(checkedInRow.getByRole('button', { name: 'Hủy đơn' })).toHaveCount(0);
    await expect(checkedInRow.getByRole('button', { name: 'Sửa khách' })).toHaveCount(1);
    await expect(checkedInRow.getByRole('button', { name: 'Đổi lịch' })).toHaveCount(0);

    for (const code of ['DP00205', 'DP00118', 'DP00204']) {
      const row = await searchReservationRow(page, code);
      await expect(row.getByRole('button', { name: 'Hủy đơn' })).toHaveCount(0);
      await expect(row.getByRole('button', { name: 'Sửa khách' })).toHaveCount(0);
      await expect(row.getByRole('button', { name: 'Đổi lịch' })).toHaveCount(0);
    }
  });

  test('TS02-UI-03: Đơn NO_SHOW có depositForfeited hiển thị nhãn Không đến và Cọc mất', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/reservations');

    const cancelledRow = await searchReservationRow(page, 'DP00118');
    const cancelledBadge = cancelledRow.locator('[data-status="CANCELLED"]');
    await expect(cancelledBadge).toHaveText('Đã hủy');
    const cancelledColors = await cancelledBadge.evaluate((el) => {
      const style = window.getComputedStyle(el);
      return { bg: style.backgroundColor, color: style.color };
    });

    const noShowRow = await searchReservationRow(page, 'DP00204');
    const noShowBadge = noShowRow.locator('[data-status="NO_SHOW"]');
    await expect(noShowBadge).toHaveText('Không đến');
    const noShowColors = await noShowBadge.evaluate((el) => {
      const style = window.getComputedStyle(el);
      return { bg: style.backgroundColor, color: style.color };
    });
    expect(noShowColors.bg).not.toBe(cancelledColors.bg);
    expect(noShowColors.color).not.toBe(cancelledColors.color);

    await noShowRow.getByRole('button', { name: 'Xem chi tiết đơn đặt phòng' }).click();
    const detailDialog = page.getByRole('dialog', { name: /Chi tiết Đơn DP00204/ });
    await expect(detailDialog).toBeVisible();
    await expect(detailDialog).toContainText('Cọc mất: 300.000 đ');
  });

  test('TS02-UI-04: Đơn HOURLY CONFIRMED không có nút Đổi lịch', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/reservations');

    const row = await searchReservationRow(page, 'DP00203');
    await expect(row.getByRole('button', { name: 'Đổi lịch' })).toHaveCount(0);
    await expect(row.getByRole('button', { name: 'Hủy đơn' })).toHaveCount(1);
    await expect(row.getByRole('button', { name: 'Sửa khách' })).toHaveCount(1);
  });

  test('TS02-UI-13: Tab chờ thanh toán chỉ hiện đơn đang hoạt động còn thiếu tiền', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/reservations');
    const storageKey = 'hms_mock_v12_reservations';
    await page.waitForFunction((key) => localStorage.getItem(key), storageKey);
    await page.evaluate((key) => {
      const [sample] = JSON.parse(localStorage.getItem(key) ?? '[]');
      const base = { ...sample, totalPrice: 600000, depositRequired: 180000, depositPaid: 180000 };
      const cases = [
        { reservationCode: 'CONFIRMED-DUE', status: 'CONFIRMED' },
        { reservationCode: 'CHECKED-IN-DUE', status: 'CHECKED_IN' },
        { reservationCode: 'DEPOSIT-DUE', status: 'CONFIRMED', totalPrice: undefined, depositPaid: 100000 },
        { reservationCode: 'COVERED', status: 'CHECKED_IN', depositPaid: 600000 },
        { reservationCode: 'CHECKED-OUT', status: 'CHECKED_OUT' },
        { reservationCode: 'CANCELLED', status: 'CANCELLED', depositPaid: 0 },
        { reservationCode: 'NO-SHOW', status: 'NO_SHOW' },
      ];
      localStorage.setItem(key, JSON.stringify(cases.map((item) => ({ ...base, ...item, id: item.reservationCode }))));
    }, storageKey);
    await page.reload();

    const paymentTab = page.getByRole('button', { name: /Chờ thanh toán \/ cọc/ });
    await expect(paymentTab).toHaveText(/3$/);
    await paymentTab.click();
    await expect(page.locator('tbody tr td:first-child')).toHaveText(['CONFIRMED-DUE', 'CHECKED-IN-DUE', 'DEPOSIT-DUE']);
  });

  test('TS02-UI-05: Đổi lịch đơn có voucher lần lượt chọn Giữ, Gỡ, Dùng mã khác', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/reservations');

    const row = await searchReservationRow(page, 'DP00202');

    // 1. Giữ mã hiện tại (SALE10), đổi ngày trả 17 -> 18/06/2027 (3 đêm, 600k*3 = 1.800k, giảm 10% = 180k -> 1.620k, cọc 30% = 486.000 đ)
    await row.getByRole('button', { name: 'Đổi lịch' }).click();
    let dialog = page.getByRole('dialog', { name: /Đổi lịch đặt phòng - DP00202/ });
    await expect(dialog).toBeVisible();
    const keepRadio = dialog.getByRole('radio', { name: /Giữ mã hiện tại \(SALE10\)/ });
    await expect(keepRadio).toBeVisible();
    await expect(keepRadio).toBeChecked();

    // Chọn ngày trả mới 18/06/2027
    await dialog.locator('button[aria-haspopup="dialog"]').nth(1).click();
    const cal1 = dialog.getByRole('dialog', { name: 'Chọn ngày' });
    await cal1.getByRole('button', { name: '18', exact: true }).click();

    await dialog.getByRole('button', { name: 'Xác nhận đổi lịch' }).click();
    await expect(dialog).toBeHidden();
    await expect(page.getByText(/Cọc yêu cầu mới: 486\.000 đ/)).toBeVisible();
    await expect(page.getByText(/Phòng đã gán trước \(nếu có\) đã được bỏ gán/)).toBeVisible();

    await row.getByRole('button', { name: 'Xem chi tiết đơn đặt phòng' }).click();
    let detail = page.getByRole('dialog', { name: /Chi tiết Đơn DP00202/ });
    await expect(detail).toContainText('Mã khuyến mãi: SALE10');
    await detail.getByRole('button', { name: 'Đóng', exact: true }).click();

    // 2. Gỡ mã (3 đêm không mã: 1.800k, cọc 30% = 540.000 đ)
    await row.getByRole('button', { name: 'Đổi lịch' }).click();
    dialog = page.getByRole('dialog', { name: /Đổi lịch đặt phòng - DP00202/ });
    await dialog.getByRole('radio', { name: 'Gỡ mã' }).check();
    await dialog.getByRole('button', { name: 'Xác nhận đổi lịch' }).click();
    await expect(dialog).toBeHidden();
    await expect(page.getByText(/Cọc yêu cầu mới: 540\.000 đ/)).toBeVisible();

    await row.getByRole('button', { name: 'Xem chi tiết đơn đặt phòng' }).click();
    detail = page.getByRole('dialog', { name: /Chi tiết Đơn DP00202/ });
    await expect(detail).toContainText('Mã khuyến mãi: Không có');
    await detail.getByRole('button', { name: 'Đóng', exact: true }).click();

    // 3. Dùng mã khác (OFF300K: 1.800k - 300k = 1.500k, cọc 30% = 450.000 đ)
    await row.getByRole('button', { name: 'Đổi lịch' }).click();
    dialog = page.getByRole('dialog', { name: /Đổi lịch đặt phòng - DP00202/ });
    await dialog.getByRole('radio', { name: 'Dùng mã khác' }).check();
    await dialog.getByLabel(/Nhập mã khuyến mãi/).fill('OFF300K');
    await dialog.getByRole('button', { name: 'Xác nhận đổi lịch' }).click();
    await expect(dialog).toBeHidden();
    await expect(page.getByText(/Cọc yêu cầu mới: 450\.000 đ/)).toBeVisible();

    await row.getByRole('button', { name: 'Xem chi tiết đơn đặt phòng' }).click();
    detail = page.getByRole('dialog', { name: /Chi tiết Đơn DP00202/ });
    await expect(detail).toContainText('Mã khuyến mãi: OFF300K');
  });

  test('TS02-UI-06: Đổi lịch đơn không có voucher không hiện radio Giữ mã hiện tại', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/reservations');

    const row = await searchReservationRow(page, 'DP00201');
    await row.getByRole('button', { name: 'Đổi lịch' }).click();

    const dialog = page.getByRole('dialog', { name: /Đổi lịch đặt phòng - DP00201/ });
    await expect(dialog).toBeVisible();
    await expect(dialog.getByRole('radio', { name: /Giữ mã hiện tại/ })).toHaveCount(0);
    await expect(dialog.getByRole('radio', { name: 'Không dùng mã' })).toBeChecked();
  });

  test('TS02-UI-07: Sửa khách kiểm tra họ tên rỗng, email sai dạng, và lưu hợp lệ', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/reservations');

    const row = await searchReservationRow(page, 'DP00201');
    await row.getByRole('button', { name: 'Sửa khách' }).click();

    const dialog = page.getByRole('dialog', { name: /Sửa thông tin khách - DP00201/ });
    await expect(dialog).toBeVisible();

    // 1. Họ tên rỗng -> báo lỗi tại trường, không gửi
    await dialog.locator('input[name="guestName"]').fill('   ');
    await dialog.getByRole('button', { name: 'Lưu thông tin khách' }).click();
    await expect(dialog.getByText('Vui lòng nhập họ tên khách hàng.')).toBeVisible();
    const countAfterEmptyName = await page.evaluate(() => {
      const counts = JSON.parse(localStorage.getItem('hms_mock_action_counts') || '{}');
      return counts.updateGuest || 0;
    });
    expect(countAfterEmptyName).toBe(0);

    // 2. Email sai dạng -> báo lỗi tại trường, không gửi
    await dialog.locator('input[name="guestName"]').fill('Đặng Minh Khôi Mới');
    await dialog.locator('input[name="guestEmail"]').fill('khong-phai-email');
    await dialog.getByRole('button', { name: 'Lưu thông tin khách' }).click();
    await expect(dialog.getByText('Email không đúng định dạng.')).toBeVisible();
    const countAfterBadEmail = await page.evaluate(() => {
      const counts = JSON.parse(localStorage.getItem('hms_mock_action_counts') || '{}');
      return counts.updateGuest || 0;
    });
    expect(countAfterBadEmail).toBe(0);

    // 3. Dữ liệu hợp lệ -> đóng modal, dòng đơn hiện tên mới
    await dialog.locator('input[name="guestEmail"]').fill('khoi.moi@example.com');
    await dialog.getByRole('button', { name: 'Lưu thông tin khách' }).click();
    await expect(dialog).toBeHidden();
    await expect(row).toContainText('Đặng Minh Khôi Mới');
  });

  test('TS02-UI-08: Gán phòng trước lọc đúng phòng AVAILABLE cùng loại, rồi bỏ gán trả phòng về Trống', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/reservations');

    // DP00201 là DELUXE (rt-deluxe) chưa gán; seed có r-201 (DELUXE, AVAILABLE), r-202 (DELUXE, CLEANING), r-101 (STANDARD, AVAILABLE), r-301 (SUITE, AVAILABLE)
    const row = await searchReservationRow(page, 'DP00201');
    await row.getByRole('button', { name: 'Gán phòng trước' }).click();

    const dialog = page.getByRole('dialog', { name: /Gán Phòng Trước Cho Đơn DP00201/ });
    await expect(dialog).toBeVisible();
    await dialog.locator('button[aria-haspopup="listbox"]').click();

    await expect(page.getByRole('option', { name: /Phòng 201/ })).toBeVisible();
    await expect(page.getByRole('option', { name: /Phòng 202/ })).toHaveCount(0);
    await expect(page.getByRole('option', { name: /Phòng 101/ })).toHaveCount(0);
    await expect(page.getByRole('option', { name: /Phòng 301/ })).toHaveCount(0);

    await page.getByRole('option', { name: /Phòng 201/ }).click();
    await dialog.getByRole('button', { name: 'Xác nhận gán phòng' }).click();
    await expect(dialog).toBeHidden();

    await expect(row).toContainText('Phòng 201');
    await expect(row.getByRole('button', { name: 'Bỏ gán phòng' })).toBeVisible();

    // Bỏ gán phòng
    await row.getByRole('button', { name: 'Bỏ gán phòng' }).click();
    const unassignDialog = page.getByRole('dialog', { name: /Bỏ gán phòng - DP00201/ });
    await expect(unassignDialog).toBeVisible();
    await unassignDialog.getByRole('button', { name: 'Xác nhận bỏ gán' }).click();
    await expect(unassignDialog).toBeHidden();

    await expect(row).toContainText('Chưa gán');

    // Kiểm tra phòng 201 về trạng thái Trống trên /rooms
    await page.goto('/rooms');
    const room201Row = page.locator('tr').filter({ hasText: 'Phòng 201' });
    await expect(room201Row).toContainText('Trống');
  });

  test('TS02-UI-09: Mock trả 409 khi sửa khách giữ modal mở, giữ dữ liệu đã nhập và tải lại danh sách', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/reservations');

    const row = await searchReservationRow(page, 'DP00201');
    await row.getByRole('button', { name: 'Sửa khách' }).click();

    const dialog = page.getByRole('dialog', { name: /Sửa thông tin khách - DP00201/ });
    await dialog.locator('input[name="guestName"]').fill('Tên Đang Nhập Dở');
    await dialog.locator('input[name="guestPhone"]').fill('0999888777');

    // Cấu hình lỗi 409 một lần và thay đổi tên khác trong storage để xác nhận invalidateQueries tải lại danh sách
    await page.evaluate(() => {
      localStorage.setItem(
        'hms_mock_next_error',
        JSON.stringify({
          action: 'updateGuest',
          status: 409,
          message: 'Xung đột cập nhật đồng thời từ máy khác.',
        }),
      );
      const list = JSON.parse(localStorage.getItem('hms_mock_v12_reservations') || '[]');
      const target = list.find((r: { reservationCode: string }) => r.reservationCode === 'DP00201');
      if (target) {
        target.guestInfo.fullName = 'Tên Từ Phiên Khác';
        localStorage.setItem('hms_mock_v12_reservations', JSON.stringify(list));
      }
    });

    await dialog.getByRole('button', { name: 'Lưu thông tin khách' }).click();

    await expect(dialog).toBeVisible();
    await expect(dialog.getByRole('alert')).toContainText('Xung đột cập nhật đồng thời từ máy khác.');
    await expect(dialog.locator('input[name="guestName"]')).toHaveValue('Tên Đang Nhập Dở');
    await expect(dialog.locator('input[name="guestPhone"]')).toHaveValue('0999888777');

    // Danh sách phía sau đã được tải lại với dữ liệu mới nhất
    await expect(row).toContainText('Tên Từ Phiên Khác');
  });

  test('TS02-UI-10: Bấm đúp nhanh nút xác nhận hủy chỉ gửi một lần hủy', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/reservations');

    const row = await searchReservationRow(page, 'DP00201');
    await row.getByRole('button', { name: 'Hủy đơn' }).click();

    const dialog = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn DP00201/ });
    const confirmBtn = dialog.getByRole('button', { name: 'Xác nhận Hủy phòng' });

    // Bấm đúp nhanh
    await confirmBtn.evaluate((btn) => {
      (btn as HTMLButtonElement).click();
      (btn as HTMLButtonElement).click();
    });

    await expect(dialog).toBeHidden();
    await expect(row).toContainText('Đã hủy');

    const cancelCount = await page.evaluate(() => {
      const counts = JSON.parse(localStorage.getItem('hms_mock_action_counts') || '{}');
      return counts.cancel || 0;
    });
    expect(cancelCount).toBe(1);
  });

  test('TS02-UI-12: Cọc mất của NO_SHOW vẫn hiện khi danh sách không có depositForfeited (dạng GET /reservations thật)', async ({ page }) => {
    await loginAs(page, 'letan01');
    await page.goto('/reservations');
    await searchReservationRow(page, 'DP00204');

    // GET /reservations của backend không trả depositForfeited; bỏ cờ khỏi dữ liệu mock cho giống API thật.
    await page.evaluate(() => {
      const list = JSON.parse(localStorage.getItem('hms_mock_v12_reservations') || '[]');
      for (const r of list as Array<{ reservationCode: string; depositForfeited?: boolean }>) {
        if (r.reservationCode === 'DP00204') delete r.depositForfeited;
      }
      localStorage.setItem('hms_mock_v12_reservations', JSON.stringify(list));
    });
    await page.reload();

    const noShowRow = await searchReservationRow(page, 'DP00204');
    await noShowRow.getByRole('button', { name: 'Xem chi tiết đơn đặt phòng' }).click();
    const detail = page.getByRole('dialog', { name: /Chi tiết Đơn DP00204/ });
    await expect(detail).toContainText('Cọc mất: 300.000 đ');
    await detail.getByRole('button', { name: 'Đóng', exact: true }).click();

    // Hủy được hoàn 100% (BR-21): depositPaid còn 0, không có cọc mất.
    const row = await searchReservationRow(page, 'DP00201');
    await row.getByRole('button', { name: 'Hủy đơn' }).click();
    const cancelDialog = page.getByRole('dialog', { name: /Xác Nhận Hủy Đơn DP00201/ });
    await cancelDialog.getByRole('button', { name: 'Xác nhận Hủy phòng' }).click();
    await expect(cancelDialog).toBeHidden();
    await expect(row).toContainText('Đã hủy');
    await row.getByRole('button', { name: 'Xem chi tiết đơn đặt phòng' }).click();
    const cancelledDetail = page.getByRole('dialog', { name: /Chi tiết Đơn DP00201/ });
    await expect(cancelledDetail).toBeVisible();
    await expect(cancelledDetail).not.toContainText('Cọc mất');
  });

  test('TS02-UI-11: Quản lý có đủ các nút thao tác như Lễ tân', async ({ page }) => {
    await loginAs(page, 'quanly01');
    await page.goto('/reservations');

    const unassignedRow = await searchReservationRow(page, 'DP00201');
    await expect(unassignedRow.getByRole('button', { name: 'Sửa khách' })).toBeVisible();
    await expect(unassignedRow.getByRole('button', { name: 'Đổi lịch' })).toBeVisible();
    await expect(unassignedRow.getByRole('button', { name: 'Gán phòng trước' })).toBeVisible();
    await expect(unassignedRow.getByRole('button', { name: 'Hủy đơn' })).toBeVisible();

    const assignedRow = await searchReservationRow(page, 'DP00202');
    await expect(assignedRow.getByRole('button', { name: 'Bỏ gán phòng' })).toBeVisible();
  });
});
