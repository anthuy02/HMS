import {
  SEED_USERS,
  SEED_ROOM_TYPES,
  SEED_ROOMS,
  SEED_CATALOG_ITEMS,
  SEED_VOUCHERS,
  SEED_CONFIG,
  SEED_HOLIDAYS,
  SEED_RESERVATIONS,
  SEED_CLEANING_TASKS,
  SEED_INVOICES,
} from './seedData';
import { User } from '../types/rbac.types';
import { Room, RoomTypeDto, CleaningTask } from '../types/room.types';
import { Reservation } from '../types/reservation.types';
import { Invoice } from '../types/billing.types';
import { SystemConfig, Holiday, ServiceCatalogItem, Voucher } from '../types/systemConfig.types';

const STORAGE_KEYS = {
  USERS: 'hms_mock_v12_users',
  ROOM_TYPES: 'hms_mock_v12_room_types',
  ROOMS: 'hms_mock_v12_rooms',
  CATALOG: 'hms_mock_v12_catalog',
  VOUCHERS: 'hms_mock_v12_vouchers',
  CONFIG: 'hms_mock_v12_config',
  HOLIDAYS: 'hms_mock_v12_holidays',
  RESERVATIONS: 'hms_mock_v12_reservations',
  CLEANING_TASKS: 'hms_mock_v12_cleaning_tasks',
  INVOICES: 'hms_mock_v12_invoices',
};

/** Đánh dấu danh sách ngày lễ đã ở dạng MM-dd, để chuyển đổi dữ liệu cũ chỉ chạy một lần. */
const HOLIDAYS_FORMAT_KEY = 'hms_mock_v12_holidays_format';
const HOLIDAYS_FORMAT = 'MM-dd';

/** Ba dòng seed cũ lưu theo dd-MM trước FE-08, kèm ngày MM-dd tương ứng. */
const LEGACY_HOLIDAY_SEED: Record<string, { name: string; nextMonthDay: string }> = {
  '30-04': { name: 'Ngày Giải phóng miền Nam', nextMonthDay: '04-30' },
  '01-05': { name: 'Quốc tế Lao động', nextMonthDay: '05-01' },
  '02-09': { name: 'Quốc khánh', nextMonthDay: '09-02' },
};

class MockDatabase {
  constructor() {
    this.init();
  }

  init() {
    // If not exists or legacy, seed initial data
    if (!localStorage.getItem(STORAGE_KEYS.USERS)) {
      this.reset();
    }
  }

  getUsers(): (User & { password?: string })[] {
    return JSON.parse(localStorage.getItem(STORAGE_KEYS.USERS) || '[]');
  }
  saveUsers(users: (User & { password?: string })[]) {
    localStorage.setItem(STORAGE_KEYS.USERS, JSON.stringify(users));
  }

  getRoomTypes(): RoomTypeDto[] {
    const raw = localStorage.getItem(STORAGE_KEYS.ROOM_TYPES);
    if (!raw) {
      this.saveRoomTypes(SEED_ROOM_TYPES);
      return SEED_ROOM_TYPES;
    }
    return JSON.parse(raw);
  }
  saveRoomTypes(roomTypes: RoomTypeDto[]) {
    localStorage.setItem(STORAGE_KEYS.ROOM_TYPES, JSON.stringify(roomTypes));
  }

  getRooms(): Room[] {
    return JSON.parse(localStorage.getItem(STORAGE_KEYS.ROOMS) || '[]');
  }
  saveRooms(rooms: Room[]) {
    localStorage.setItem(STORAGE_KEYS.ROOMS, JSON.stringify(rooms));
  }

  getCatalog(): ServiceCatalogItem[] {
    return JSON.parse(localStorage.getItem(STORAGE_KEYS.CATALOG) || '[]');
  }
  saveCatalog(items: ServiceCatalogItem[]) {
    localStorage.setItem(STORAGE_KEYS.CATALOG, JSON.stringify(items));
  }

  getVouchers(): Voucher[] {
    const raw = localStorage.getItem(STORAGE_KEYS.VOUCHERS);
    if (!raw) {
      this.saveVouchers(SEED_VOUCHERS);
      return SEED_VOUCHERS;
    }
    const parsed = JSON.parse(raw) as Voucher[];
    if (parsed.length === 0) {
      this.saveVouchers(SEED_VOUCHERS);
      return SEED_VOUCHERS;
    }
    return parsed.map((v) => ({
      ...v,
      maxDiscount: v.maxDiscount ?? null,
    }));
  }
  saveVouchers(vouchers: Voucher[]) {
    localStorage.setItem(STORAGE_KEYS.VOUCHERS, JSON.stringify(vouchers));
  }

  getConfig(): SystemConfig {
    return JSON.parse(localStorage.getItem(STORAGE_KEYS.CONFIG) || JSON.stringify(SEED_CONFIG));
  }
  saveConfig(config: SystemConfig) {
    localStorage.setItem(STORAGE_KEYS.CONFIG, JSON.stringify(config));
  }

  getHolidays(): Holiday[] {
    const raw = localStorage.getItem(STORAGE_KEYS.HOLIDAYS);
    if (!raw) {
      this.saveHolidays(SEED_HOLIDAYS);
      return SEED_HOLIDAYS;
    }
    const parsed = JSON.parse(raw) as Holiday[];
    if (localStorage.getItem(HOLIDAYS_FORMAT_KEY) === HOLIDAYS_FORMAT) {
      return parsed;
    }
    // Dữ liệu lưu trước khi seed đổi sang MM-dd: chuyển đúng một lần các dòng seed cũ
    // (khớp cả ngày lẫn tên). Nếu ngày đích đã có bản ghi khác thì giữ bản ghi đó và bỏ dòng seed cũ.
    const legacyRows = parsed.filter((h) => LEGACY_HOLIDAY_SEED[h.monthDay]?.name === h.name);
    const keptRows = parsed.filter((h) => !legacyRows.includes(h));
    const occupied = new Set(keptRows.map((h) => h.monthDay));
    const migrated = parsed.flatMap((h) => {
      if (!legacyRows.includes(h)) return [h];
      const target = LEGACY_HOLIDAY_SEED[h.monthDay].nextMonthDay;
      if (occupied.has(target)) return [];
      occupied.add(target);
      return [{ ...h, monthDay: target }];
    });
    this.saveHolidays(migrated);
    return migrated;
  }
  saveHolidays(holidays: Holiday[]) {
    localStorage.setItem(STORAGE_KEYS.HOLIDAYS, JSON.stringify(holidays));
    localStorage.setItem(HOLIDAYS_FORMAT_KEY, HOLIDAYS_FORMAT);
  }

  getReservations(): Reservation[] {
    const raw = localStorage.getItem(STORAGE_KEYS.RESERVATIONS);
    const data: Reservation[] = raw ? JSON.parse(raw) : [];
    if (!data || data.length < 5) {
      this.saveReservations(SEED_RESERVATIONS);
      return SEED_RESERVATIONS;
    }
    return data;
  }
  saveReservations(reservations: Reservation[]) {
    localStorage.setItem(STORAGE_KEYS.RESERVATIONS, JSON.stringify(reservations));
  }

  getCleaningTasks(): CleaningTask[] {
    return JSON.parse(localStorage.getItem(STORAGE_KEYS.CLEANING_TASKS) || '[]');
  }
  saveCleaningTasks(tasks: CleaningTask[]) {
    localStorage.setItem(STORAGE_KEYS.CLEANING_TASKS, JSON.stringify(tasks));
  }

  getInvoices(): Invoice[] {
    return JSON.parse(localStorage.getItem(STORAGE_KEYS.INVOICES) || '[]');
  }
  saveInvoices(invoices: Invoice[]) {
    localStorage.setItem(STORAGE_KEYS.INVOICES, JSON.stringify(invoices));
  }

  reset() {
    localStorage.setItem(STORAGE_KEYS.USERS, JSON.stringify(SEED_USERS));
    localStorage.setItem(STORAGE_KEYS.ROOM_TYPES, JSON.stringify(SEED_ROOM_TYPES));
    localStorage.setItem(STORAGE_KEYS.ROOMS, JSON.stringify(SEED_ROOMS));
    localStorage.setItem(STORAGE_KEYS.CATALOG, JSON.stringify(SEED_CATALOG_ITEMS));
    localStorage.setItem(STORAGE_KEYS.VOUCHERS, JSON.stringify(SEED_VOUCHERS));
    localStorage.setItem(STORAGE_KEYS.CONFIG, JSON.stringify(SEED_CONFIG));
    this.saveHolidays(SEED_HOLIDAYS);
    localStorage.setItem(STORAGE_KEYS.RESERVATIONS, JSON.stringify(SEED_RESERVATIONS));
    localStorage.setItem(STORAGE_KEYS.CLEANING_TASKS, JSON.stringify(SEED_CLEANING_TASKS));
    localStorage.setItem(STORAGE_KEYS.INVOICES, JSON.stringify(SEED_INVOICES));
  }
}

export const mockDb = new MockDatabase();
