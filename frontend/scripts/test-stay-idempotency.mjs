import assert from 'node:assert/strict';
import { chromium } from '@playwright/test';
import { createServer } from 'vite';

// Test the mounted production modals while replacing only the API boundary.
process.env.VITE_USE_MOCK = 'false';
const server = await createServer({ server: { host: '127.0.0.1', port: 0, strictPort: true } });
await server.listen();
const address = server.httpServer.address();
const browser = await chromium.launch();
try {
  const page = await browser.newPage();
  await page.goto(`http://127.0.0.1:${address.port}/login`);
  await page.evaluate(async () => {
    const React = await import('/node_modules/.vite/deps/react.js');
    const client = await import('/node_modules/.vite/deps/react-dom_client.js');
    const createRoot = client.createRoot ?? client.default.createRoot;
    const { CheckInModal } = await import('/src/features/f04-check-in-out/components/CheckInModal.tsx');
    const { CheckOutModal } = await import('/src/features/f04-check-in-out/components/CheckOutModal.tsx');
    const { stayService } = await import('/src/api/services/stay.service.ts');
    const host = document.createElement('div');
    document.body.replaceChildren(host);
    const root = createRoot(host);
    window.stayTestCalls = [];
    stayService.checkIn = async (id, roomId, key) => {
      window.stayTestCalls.push({ id, roomId, key });
      throw new Error('Thử lại check-in');
    };
    stayService.checkOut = async (id, time, key) => {
      window.stayTestCalls.push({ id, time, key });
      throw new Error('Thử lại check-out');
    };
    window.renderStayTest = (type, id, roomId = 'room-' + id) => {
      const reservation = {
        id, roomId, roomNumber: id,
        guestInfo: { fullName: 'Khách thử nghiệm' },
        checkInDate: '2026-12-15', checkOutDate: '2026-12-16',
        totalPrice: 1200000, snapNightlyRate: 600000,
      };
      root.render((React.createElement ?? React.default.createElement)(type === 'check-in' ? CheckInModal : CheckOutModal, {
        isOpen: true, reservation, onClose: () => {}, onSuccess: () => {},
      }));
    };
  });

  for (const type of ['check-in', 'check-out']) {
    const buttonName = type === 'check-in' ? 'Xác nhận Check-in' : 'Xác nhận Check-out';
    await page.evaluate((value) => { window.stayTestCalls = []; window.renderStayTest(value, 'A'); }, type);
    const button = page.getByRole('button', { name: buttonName });
    await button.click();
    await page.getByText(`Thử lại ${type}`).waitFor();
    await button.click();
    await page.waitForFunction(() => window.stayTestCalls.length === 2);
    await page.evaluate((value) => window.renderStayTest(value, 'B'), type);
    await page.getByRole('dialog', { name: type === 'check-in' ? 'Xác nhận Nhận Phòng B' : /Trả Phòng B/ }).waitFor();
    await button.click();
    await page.waitForFunction(() => window.stayTestCalls.length === 3);
    await button.click();
    await page.waitForFunction(() => window.stayTestCalls.length === 4);
    const calls = await page.evaluate(() => window.stayTestCalls);
    assert.deepEqual(calls.map((call) => call.id), ['A', 'A', 'B', 'B']);
    assert.match(calls[0].key, /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i);
    assert.equal(calls[0].key, calls[1].key, 'Retry of reservation A must reuse the key');
    assert.notEqual(calls[0].key, calls[2].key, 'A different reservation needs a different key');
    assert.equal(calls[2].key, calls[3].key, 'Retry of reservation B must reuse the key');
    if (type === 'check-in') {
      await page.evaluate(() => window.renderStayTest('check-in', 'B', 'other-room'));
      await button.click();
      await page.waitForFunction(() => window.stayTestCalls.length === 5);
      const updatedCalls = await page.evaluate(() => window.stayTestCalls);
      assert.equal(updatedCalls[4].roomId, 'other-room');
      assert.notEqual(updatedCalls[3].key, updatedCalls[4].key, 'Changing the room needs a new key');
    }
    if (type === 'check-out') {
      assert.equal(calls[0].time, calls[1].time);
      assert.equal(calls[2].time, calls[3].time);
      const input = page.locator('input[type="time"]');
      const updatedTime = (await input.inputValue()) === '10:10' ? '11:10' : '10:10';
      await input.fill(updatedTime);
      await button.click();
      await page.waitForFunction(() => window.stayTestCalls.length === 5);
      const updatedCalls = await page.evaluate(() => window.stayTestCalls);
      assert.notEqual(updatedCalls[3].key, updatedCalls[4].key, 'Changing the checkout time needs a new key');
      assert.notEqual(updatedCalls[3].time, updatedCalls[4].time);
    }
  }
  console.log('PASS: check-in and check-out preserve retry keys and use a new key for another reservation.');
} finally {
  await browser.close();
  await server.close();
}
