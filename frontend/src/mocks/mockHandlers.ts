import { mockDb } from './mockDb';
import { AuthError, ConflictError, DISABLED_MESSAGE, LOCK_MINUTES, lockedMessage } from '../api/authError';
import { normalizePassword } from '../utils/passwordPolicy';
import { User, LoginCredentials, AuthResponse, Role } from '../types/rbac.types';
import { Room, RoomStatus, RoomType, RoomTypeDto, RoomPayload, RoomTypePayload, CleaningTask } from '../types/room.types';
import { Reservation, AvailabilityQuery, BookingType } from '../types/reservation.types';
import { Invoice, InterimBalance } from '../types/billing.types';
import {
  CreateCatalogItemRequest,
  Holiday,
  HolidayRequest,
  ServiceCatalogItem,
  SystemConfig,
  UpdateCatalogItemRequest,
  UpdateConfigRequest,
  Voucher,
  VoucherRequest,
} from '../types/systemConfig.types';
import {
  validateNightlyDates,
  validateHourlyBooking,
  calculateCancellationRefundRatio,
  calculateEarlyCheckInFee,
  calculateLateCheckOutFee,
} from '../utils/dateValidation';
import { calculateFullInvoice } from '../utils/invoiceCalculator';

interface MockHttpError extends Error {
  status: number;
  response: { status: number };
}

function createMockHttpError(status: number, message: string): MockHttpError {
  const err = new Error(message) as MockHttpError;
  err.status = status;
  err.response = { status };
  return err;
}

function getStoredMockRole(): Role | null {
  try {
    const raw = localStorage.getItem('currentUser');
    if (!raw) return null;
    const parsed = JSON.parse(raw) as { role?: Role };
    return parsed.role ?? null;
  } catch {
    return null;
  }
}

const ROOM_NUMBER_PATTERN = /^[A-Za-z0-9]{1,10}$/;

export const mockHandlers = {
  // ==========================================
  // [F01] Auth & Users (BR-70..79, BR-93, BR-94)
  // ==========================================
  login: async (credentials: LoginCredentials): Promise<AuthResponse> => {
    const users = mockDb.getUsers();
    const identifier = (credentials.username || credentials.email || '').toLowerCase().trim();
    const password = normalizePassword(credentials.password);
    const user = users.find(
      (u) => u.username.toLowerCase() === identifier || u.email.toLowerCase() === identifier
    );

    if (!user) {
      throw new AuthError('INVALID_CREDENTIALS', 'Tên đăng nhập hoặc mật khẩu không chính xác.');
    }

    if (!user.isActive) {
      throw new AuthError('ACCOUNT_DISABLED', DISABLED_MESSAGE);
    }

    // Kiểm tra khóa tài khoản 15 phút (BR-71)
    if (user.lockedUntil) {
      if (Date.now() < new Date(user.lockedUntil).getTime()) {
        throw new AuthError('ACCOUNT_LOCKED', lockedMessage(user.lockedUntil), user.lockedUntil);
      }
      user.lockedUntil = null;
      user.failedLoginAttempts = 0;
    }

    if (user.password !== password) {
      user.failedLoginAttempts = (user.failedLoginAttempts || 0) + 1;
      if (user.failedLoginAttempts >= 5) {
        user.lockedUntil = new Date(Date.now() + LOCK_MINUTES * 60 * 1000).toISOString();
        mockDb.saveUsers(users);
        throw new AuthError('ACCOUNT_LOCKED', lockedMessage(user.lockedUntil), user.lockedUntil);
      }
      mockDb.saveUsers(users);
      throw new AuthError(
        'INVALID_CREDENTIALS',
        `Tên đăng nhập hoặc mật khẩu không chính xác. Bạn còn ${5 - user.failedLoginAttempts} lần thử.`
      );
    }

    // Đăng nhập thành công -> reset bộ đếm
    user.failedLoginAttempts = 0;
    user.lockedUntil = null;
    mockDb.saveUsers(users);

    const token = `mock-token-${user.id}-${Date.now()}`;
    const { password: _password, ...safeUser } = user;
    void _password;
    return { token, user: safeUser as User };
  },

  getUsers: async (): Promise<User[]> => {
    const users = mockDb.getUsers();
    return users.map(({ password, ...u }) => {
      void password;
      return u as User;
    });
  },

  createUser: async (
    userData: Omit<User, 'id' | 'createdAt'> & { password?: string },
    operatorRole: Role = 'ADMIN'
  ): Promise<User> => {
    if (operatorRole !== 'ADMIN') {
      throw new Error('Chỉ có vai trò ADMIN mới được phép tạo tài khoản (BR-75, BR-93).');
    }

    const users = mockDb.getUsers();
    if (users.some((u) => u.username.toLowerCase() === userData.username.toLowerCase())) {
      throw new Error(`Tên đăng nhập '${userData.username}' đã tồn tại (BR-93).`);
    }

    const newUser: User & { password?: string } = {
      ...userData,
      id: `u-${Date.now()}`,
      isActive: true,
      failedLoginAttempts: 0,
      createdAt: new Date().toISOString(),
      password: userData.password || 'Hotel@2026',
    };
    users.push(newUser);
    mockDb.saveUsers(users);

    const { password, ...safe } = newUser;
    void password;
    return safe as User;
  },

  toggleUserActive: async (userId: string, currentAdminId: string): Promise<User> => {
    const users = mockDb.getUsers();
    const user = users.find((u) => u.id === userId);
    if (!user) throw new Error('Người dùng không tồn tại.');

    if (user.isActive && user.role === 'ADMIN') {
      // BR-94: Admin không được tự vô hiệu hóa chính mình
      if (user.id === currentAdminId) {
        throw new ConflictError('Quy tắc [BR-94]: Admin không được tự vô hiệu hóa tài khoản của chính mình.');
      }
      // BR-94: Luôn còn ít nhất 1 Admin hoạt động
      if (users.filter((u) => u.role === 'ADMIN' && u.isActive).length <= 1) {
        throw new ConflictError('Quy tắc [BR-94]: Hệ thống phải duy trì ít nhất 01 tài khoản ADMIN đang hoạt động.');
      }
    }

    user.isActive = !user.isActive;
    mockDb.saveUsers(users);
    const { password, ...safe } = user;
    void password;
    return safe as User;
  },

  updateUserRole: async (userId: string, role: Role, currentAdminId: string): Promise<User> => {
    const users = mockDb.getUsers();
    const user = users.find((u) => u.id === userId);
    if (!user) throw new Error('Người dùng không tồn tại.');

    if (user.role === 'ADMIN' && role !== 'ADMIN') {
      if (user.id === currentAdminId) {
        throw new ConflictError('Quy tắc [BR-94]: Admin không được tự đổi vai trò của chính mình.');
      }
      if (user.isActive && users.filter((u) => u.role === 'ADMIN' && u.isActive).length <= 1) {
        throw new ConflictError('Quy tắc [BR-94]: Hệ thống phải duy trì ít nhất 01 tài khoản ADMIN đang hoạt động.');
      }
    }

    user.role = role;
    mockDb.saveUsers(users);
    const { password, ...safe } = user;
    void password;
    return safe as User;
  },

  resetUserPassword: async (userId: string, password: string): Promise<void> => {
    const users = mockDb.getUsers();
    const user = users.find((u) => u.id === userId);
    if (!user) throw new Error('Người dùng không tồn tại.');
    user.password = normalizePassword(password);
    user.failedLoginAttempts = 0;
    user.lockedUntil = null;
    mockDb.saveUsers(users);
  },

  // ==========================================
  // [F02] Room Management (BR-65, BR-69, BR-100..104)
  // ==========================================
  getRooms: async (): Promise<Room[]> => {
    const rooms = mockDb.getRooms();
    const roomTypes = mockDb.getRoomTypes();
    const byId = new Map(roomTypes.map((rt) => [rt.id, rt]));
    const byName = new Map(roomTypes.map((rt) => [rt.name.toLowerCase(), rt]));
    return rooms.map((room) => {
      const matched =
        (room.roomTypeId ? byId.get(room.roomTypeId) : undefined) ??
        byName.get(room.type.toLowerCase());
      if (!matched) return room;
      return {
        ...room,
        roomTypeId: matched.id,
        type: matched.name,
        pricePerNight: matched.baseNightlyRate,
        maxCapacity: matched.maxCapacity,
      };
    });
  },

  createRoom: async (payload: RoomPayload, userRole: Role = 'MANAGER'): Promise<Room> => {
    if (userRole !== 'MANAGER' && userRole !== 'ADMIN') {
      throw createMockHttpError(403, 'Chỉ Quản trị viên hoặc Quản lý mới có quyền tạo phòng mới.');
    }
    const roomNumber = (payload.roomNumber || '').trim();
    if (!ROOM_NUMBER_PATTERN.test(roomNumber)) {
      throw createMockHttpError(422, 'Số phòng phải dài từ 1 đến 10 ký tự chữ và số.');
    }
    const roomTypes = mockDb.getRoomTypes();
    const roomType = roomTypes.find((rt) => rt.id === payload.roomTypeId);
    if (!roomType) {
      throw createMockHttpError(404, 'Không tìm thấy loại phòng được chọn.');
    }
    const rooms = mockDb.getRooms();
    if (rooms.some((r) => r.roomNumber.toLowerCase() === roomNumber.toLowerCase())) {
      throw createMockHttpError(409, `Số phòng ${roomNumber} đã tồn tại trong hệ thống.`);
    }
    const newRoom: Room = {
      id: `r-${roomNumber}-${Date.now()}`,
      roomNumber,
      roomTypeId: roomType.id,
      floor: 0,
      type: roomType.name,
      pricePerNight: roomType.baseNightlyRate,
      maxCapacity: roomType.maxCapacity,
      status: 'AVAILABLE',
    };
    rooms.push(newRoom);
    mockDb.saveRooms(rooms);
    return newRoom;
  },

  updateRoom: async (
    roomId: string,
    payload: RoomPayload,
    userRole: Role
  ): Promise<Room> => {
    if (userRole !== 'MANAGER' && userRole !== 'ADMIN') {
      throw createMockHttpError(403, 'Chỉ Quản trị viên hoặc Quản lý mới có quyền chỉnh sửa phòng.');
    }
    const roomNumber = (payload.roomNumber || '').trim();
    if (!ROOM_NUMBER_PATTERN.test(roomNumber)) {
      throw createMockHttpError(422, 'Số phòng phải dài từ 1 đến 10 ký tự chữ và số.');
    }
    const roomTypes = mockDb.getRoomTypes();
    const roomType = roomTypes.find((rt) => rt.id === payload.roomTypeId);
    if (!roomType) {
      throw createMockHttpError(404, 'Không tìm thấy loại phòng được chọn.');
    }

    const rooms = mockDb.getRooms();
    const index = rooms.findIndex((r) => r.id === roomId);
    if (index === -1) throw createMockHttpError(404, 'Không tìm thấy phòng.');

    if (rooms.some((r) => r.id !== roomId && r.roomNumber.toLowerCase() === roomNumber.toLowerCase())) {
      throw createMockHttpError(409, `Số phòng ${roomNumber} đã tồn tại trong hệ thống.`);
    }

    rooms[index] = {
      ...rooms[index],
      roomNumber,
      roomTypeId: roomType.id,
      type: roomType.name,
      pricePerNight: roomType.baseNightlyRate,
      maxCapacity: roomType.maxCapacity,
    };
    mockDb.saveRooms(rooms);
    return rooms[index];
  },

  deleteRoom: async (roomId: string, userRole: Role): Promise<void> => {
    if (userRole !== 'MANAGER' && userRole !== 'ADMIN') {
      throw createMockHttpError(403, 'Chỉ Quản trị viên hoặc Quản lý mới có quyền xóa phòng.');
    }
    const rooms = mockDb.getRooms();
    const index = rooms.findIndex((r) => r.id === roomId);
    if (index === -1) throw createMockHttpError(404, 'Không tìm thấy phòng.');

    const room = rooms[index];
    if (room.status !== 'AVAILABLE') {
      throw createMockHttpError(409, 'Chỉ có thể xóa phòng đang ở trạng thái Trống (AVAILABLE).');
    }
    const reservations = mockDb.getReservations();
    if (reservations.some((res) => res.roomId === roomId)) {
      throw createMockHttpError(409, 'Không thể xóa phòng đã từng có hoặc đang được gắn với đơn đặt phòng.');
    }

    rooms.splice(index, 1);
    mockDb.saveRooms(rooms);
  },

  setOutOfService: async (
    roomId: string,
    reason: string,
    userRole: Role
  ): Promise<Room> => {
    if (userRole !== 'ADMIN' && userRole !== 'MANAGER') {
      throw createMockHttpError(403, 'Quy tắc [BR-104]: Chỉ ADMIN và MANAGER mới có quyền đặt phòng bảo trì.');
    }

    const trimmedReason = (reason || '').trim();
    if (!trimmedReason || trimmedReason.length > 200) {
      throw createMockHttpError(422, 'Quy tắc [BR-104]: Bắt buộc nhập lý do bảo trì dài từ 1 đến 200 ký tự.');
    }

    const rooms = mockDb.getRooms();
    const room = rooms.find((r) => r.id === roomId);
    if (!room) throw createMockHttpError(404, 'Phòng không tồn tại.');

    // BR-69: Chỉ từ AVAILABLE hoặc CLEANING
    if (room.status !== 'AVAILABLE' && room.status !== 'CLEANING') {
      throw createMockHttpError(409, `Quy tắc [BR-69]: Không thể chuyển phòng sang OUT_OF_SERVICE khi đang ở trạng thái ${room.status}. Phải ở AVAILABLE hoặc CLEANING.`);
    }

    // BR-69 & BR-112: Hủy nhiệm vụ dọn phòng đang mở nếu có
    const cleaningTasks = mockDb.getCleaningTasks();
    cleaningTasks.forEach((t) => {
      if (t.roomId === room.id && (t.status === 'PENDING' || t.status === 'IN_PROGRESS')) {
        t.status = 'CANCELLED';
      }
    });
    mockDb.saveCleaningTasks(cleaningTasks);

    room.status = 'OUT_OF_SERVICE';
    room.maintenanceReason = trimmedReason;
    mockDb.saveRooms(rooms);
    return room;
  },

  returnToService: async (roomId: string, userRole: Role): Promise<Room> => {
    if (userRole !== 'ADMIN' && userRole !== 'MANAGER') {
      throw createMockHttpError(403, 'Quy tắc [BR-104]: Chỉ ADMIN và MANAGER mới có quyền đưa phòng trở lại hoạt động.');
    }

    const rooms = mockDb.getRooms();
    const room = rooms.find((r) => r.id === roomId);
    if (!room) throw createMockHttpError(404, 'Phòng không tồn tại.');

    if (room.status !== 'OUT_OF_SERVICE') {
      throw createMockHttpError(409, 'Phòng không ở trạng thái bảo trì.');
    }

    // BR-65: OUT_OF_SERVICE -> AVAILABLE
    room.status = 'AVAILABLE';
    room.maintenanceReason = undefined;
    mockDb.saveRooms(rooms);
    return room;
  },

  getRoomTypes: async (userRole?: Role): Promise<RoomTypeDto[]> => {
    const effectiveRole = userRole ?? getStoredMockRole();
    if (effectiveRole === 'HOUSEKEEPER') {
      throw createMockHttpError(403, 'Bạn không có quyền xem loại phòng và giá phòng.');
    }
    return mockDb.getRoomTypes();
  },

  createRoomType: async (payload: RoomTypePayload, userRole: Role): Promise<RoomTypeDto> => {
    if (userRole !== 'MANAGER') {
      throw createMockHttpError(403, 'Chỉ Quản lý (MANAGER) mới có quyền tạo loại phòng mới.');
    }
    const name = (payload.name || '').trim();
    if (!name) {
      throw createMockHttpError(422, 'Tên loại phòng không được để trống.');
    }
    if (!Number.isInteger(payload.maxCapacity) || payload.maxCapacity < 1 || payload.maxCapacity > 6) {
      throw createMockHttpError(422, 'Sức chứa tối đa phải là số nguyên từ 1 đến 6.');
    }
    if (!Number.isInteger(payload.baseNightlyRate) || payload.baseNightlyRate < 1 || payload.baseNightlyRate > 100000000) {
      throw createMockHttpError(422, 'Đơn giá cơ bản phải là số nguyên từ 1 đến 100.000.000 đ.');
    }

    const roomTypes = mockDb.getRoomTypes();
    if (roomTypes.some((rt) => rt.name.toLowerCase() === name.toLowerCase())) {
      throw createMockHttpError(409, `Loại phòng '${name}' đã tồn tại.`);
    }

    const created: RoomTypeDto = {
      id: `rt-${Date.now()}`,
      name,
      maxCapacity: payload.maxCapacity,
      baseNightlyRate: payload.baseNightlyRate,
    };
    roomTypes.push(created);
    mockDb.saveRoomTypes(roomTypes);
    return created;
  },

  updateRoomType: async (id: string, payload: RoomTypePayload, userRole: Role): Promise<RoomTypeDto> => {
    if (userRole !== 'ADMIN' && userRole !== 'MANAGER') {
      throw createMockHttpError(403, 'Chỉ Quản trị viên hoặc Quản lý mới có quyền sửa loại phòng.');
    }
    const roomTypes = mockDb.getRoomTypes();
    const index = roomTypes.findIndex((rt) => rt.id === id);
    if (index === -1) throw createMockHttpError(404, 'Không tìm thấy loại phòng.');

    const existing = roomTypes[index];
    if (userRole === 'ADMIN' && payload.baseNightlyRate !== existing.baseNightlyRate) {
      throw createMockHttpError(403, 'Chỉ Quản lý (MANAGER) mới được phép thay đổi giá phòng.');
    }

    const name = (payload.name || '').trim();
    if (!name) {
      throw createMockHttpError(422, 'Tên loại phòng không được để trống.');
    }
    if (!Number.isInteger(payload.maxCapacity) || payload.maxCapacity < 1 || payload.maxCapacity > 6) {
      throw createMockHttpError(422, 'Sức chứa tối đa phải là số nguyên từ 1 đến 6.');
    }
    if (!Number.isInteger(payload.baseNightlyRate) || payload.baseNightlyRate < 1 || payload.baseNightlyRate > 100000000) {
      throw createMockHttpError(422, 'Đơn giá cơ bản phải là số nguyên từ 1 đến 100.000.000 đ.');
    }
    if (roomTypes.some((rt) => rt.id !== id && rt.name.toLowerCase() === name.toLowerCase())) {
      throw createMockHttpError(409, `Loại phòng '${name}' đã tồn tại.`);
    }

    const updated: RoomTypeDto = {
      ...existing,
      name,
      maxCapacity: payload.maxCapacity,
      baseNightlyRate: payload.baseNightlyRate,
    };
    roomTypes[index] = updated;
    mockDb.saveRoomTypes(roomTypes);

    // Sync rooms referencing this room type
    const rooms = mockDb.getRooms();
    let changed = false;
    rooms.forEach((r) => {
      if (r.roomTypeId === id || r.type.toLowerCase() === existing.name.toLowerCase()) {
        r.roomTypeId = id;
        r.type = updated.name;
        r.maxCapacity = updated.maxCapacity;
        r.pricePerNight = updated.baseNightlyRate;
        changed = true;
      }
    });
    if (changed) mockDb.saveRooms(rooms);

    return updated;
  },

  deleteRoomType: async (id: string, userRole: Role): Promise<void> => {
    if (userRole !== 'ADMIN' && userRole !== 'MANAGER') {
      throw createMockHttpError(403, 'Chỉ Quản trị viên hoặc Quản lý mới có quyền xóa loại phòng.');
    }
    const roomTypes = mockDb.getRoomTypes();
    const index = roomTypes.findIndex((rt) => rt.id === id);
    if (index === -1) throw createMockHttpError(404, 'Không tìm thấy loại phòng.');

    const existing = roomTypes[index];
    const rooms = mockDb.getRooms();
    if (rooms.some((r) => r.roomTypeId === id || r.type.toLowerCase() === existing.name.toLowerCase())) {
      throw createMockHttpError(409, 'Không thể xóa loại phòng vẫn còn phòng trực thuộc.');
    }

    roomTypes.splice(index, 1);
    mockDb.saveRoomTypes(roomTypes);
  },

  // ==========================================
  // [F03] Reservations (BR-01..09, BR-20..27, BR-60..64)
  // ==========================================
  checkAvailability: async (query: AvailabilityQuery): Promise<Room[]> => {
    const { bookingType, checkInDate, checkOutDate, hourlyStartTime, hourlyDurationHours, guestCount = 1, roomType } = query;

    if (bookingType === 'NIGHTLY') {
      const v = validateNightlyDates(checkInDate, checkOutDate);
      if (!v.isValid) throw new Error(v.error);
    } else {
      const v = validateHourlyBooking(checkInDate, hourlyStartTime || '09:00', hourlyDurationHours || 2, guestCount);
      if (!v.isValid) throw new Error(v.error);
    }

    const rooms = mockDb.getRooms();
    const reservations = mockDb.getReservations();

    // Nguồn cung = các phòng không bị OUT_OF_SERVICE (BR-61)
    return rooms.filter((room) => {
      if (room.status === 'OUT_OF_SERVICE') return false;
      if (roomType && room.type !== roomType) return false;
      if (room.maxCapacity < guestCount) return false;

      // Kiểm tra xung đột lịch với các đơn CONFIRMED hoặc CHECKED_IN
      const hasConflict = reservations.some((res) => {
        if (res.roomId !== room.id) return false;
        if (res.status === 'CANCELLED' || res.status === 'CHECKED_OUT' || res.status === 'NO_SHOW') return false;

        if (bookingType === 'NIGHTLY' && res.bookingType === 'NIGHTLY') {
          const startA = new Date(checkInDate).getTime();
          const endA = new Date(checkOutDate).getTime();
          const startB = new Date(res.checkInDate).getTime();
          const endB = new Date(res.checkOutDate).getTime();
          // BR-60: Overlap khi max(startA, startB) < min(endA, endB)
          return Math.max(startA, startB) < Math.min(endA, endB);
        }

        // Nếu trùng ngày với đơn theo giờ hoặc giao nhau
        if (checkInDate === res.checkInDate) {
          return true;
        }

        return false;
      });

      return !hasConflict;
    });
  },

  getReservations: async (): Promise<Reservation[]> => {
    return mockDb.getReservations();
  },

  createReservation: async (
    data: Omit<
      Reservation,
      | 'id'
      | 'reservationCode'
      | 'status'
      | 'depositRequired'
      | 'depositPaid'
      | 'snapNightlyRate'
      | 'snapDepositRatePercent'
      | 'snapServiceFeeRatePercent'
      | 'snapVATRatePercent'
      | 'createdAt'
    >
  ): Promise<Reservation> => {
    // 1. Kiểm tra thông tin khách (BR-09)
    const name = (data.guestInfo.fullName || '').trim();
    if (!name || name.length > 100) {
      throw new Error('Quy tắc [BR-09]: Tên khách hàng bắt buộc và dài từ 1 đến 100 ký tự.');
    }
    const phone = (data.guestInfo.phone || '').trim();
    if (!/^\d{9,11}$/.test(phone)) {
      throw new Error('Quy tắc [BR-09]: Số điện thoại phải gồm 9 đến 11 chữ số.');
    }

    // 2. Validate ngày theo loại (BR-03, BR-04)
    let nights = 1;
    if (data.bookingType === 'NIGHTLY') {
      const v = validateNightlyDates(data.checkInDate, data.checkOutDate);
      if (!v.isValid) throw new Error(v.error);
      nights = v.nights || 1;
    } else {
      const v = validateHourlyBooking(
        data.checkInDate,
        data.hourlyStartTime || '09:00',
        data.hourlyDurationHours || 2,
        data.guestCount
      );
      if (!v.isValid) throw new Error(v.error);
    }

    // 3. Tìm phòng theo category và kiểm tra nguồn cung (BR-61, BR-64)
    const rooms = mockDb.getRooms();
    const availableRooms = await mockHandlers.checkAvailability({
      bookingType: data.bookingType,
      checkInDate: data.checkInDate,
      checkOutDate: data.checkOutDate,
      hourlyStartTime: data.hourlyStartTime,
      hourlyDurationHours: data.hourlyDurationHours,
      guestCount: data.guestCount,
      roomType: data.roomType,
    });

    if (availableRooms.length === 0) {
      throw new Error(`Quy tắc [BR-63, BR-64]: Loại phòng ${data.roomType} đã hết phòng trong thời gian yêu cầu.`);
    }

    const assignedRoom = data.roomId ? rooms.find((r) => r.id === data.roomId) : availableRooms[0];
    if (!assignedRoom) throw new Error('Không tìm thấy phòng phù hợp.');

    // 4. Lấy cấu hình hệ thống hiện hành để đóng băng snapshot (BR-55)
    const config = mockDb.getConfig();
    const baseRate = assignedRoom.pricePerNight;

    // Tính tiền phòng cơ sở
    let roomCharge = 0;
    if (data.bookingType === 'NIGHTLY') {
      roomCharge = nights * baseRate;
    } else {
      const duration = data.hourlyDurationHours || 2;
      const ratio = duration <= 3 ? 0.3 : Math.min(1.0, 0.3 + (duration - 3) * 0.1);
      roomCharge = Math.round(baseRate * ratio);
    }

    // Tiền cọc yêu cầu 30% (BR-20)
    const depositRequired = Math.round((roomCharge * config.depositRatePercent) / 100);

    const reservations = mockDb.getReservations();
    const newRes: Reservation = {
      ...data,
      id: `res-${Date.now()}`,
      reservationCode: `RSV-${assignedRoom.roomNumber}-${Date.now().toString().slice(-4)}`,
      roomId: assignedRoom.id,
      roomNumber: assignedRoom.roomNumber,
      status: 'CONFIRMED',
      snapNightlyRate: baseRate,
      snapDepositRatePercent: config.depositRatePercent,
      snapServiceFeeRatePercent: config.serviceFeeRatePercent,
      snapVATRatePercent: config.vatRatePercent,
      depositRequired,
      depositPaid: depositRequired, // Thu cọc thành công qua Mock Gateway (BR-26)
      createdAt: new Date().toISOString(),
    };

    reservations.push(newRes);
    mockDb.saveReservations(reservations);

    // Gán phòng trước -> chuyển sang RESERVED (BR-08)
    if (assignedRoom.status === 'AVAILABLE') {
      assignedRoom.status = 'RESERVED';
      assignedRoom.assignedReservationId = newRes.id;
      mockDb.saveRooms(rooms);
    }

    return newRes;
  },

  // Đổi lịch đơn theo đêm (BR-25)
  rescheduleReservation: async (
    reservationId: string,
    newCheckIn: string,
    newCheckOut: string
  ): Promise<Reservation> => {
    const reservations = mockDb.getReservations();
    const res = reservations.find((r) => r.id === reservationId);
    if (!res) throw new Error('Không tìm thấy đơn đặt phòng.');

    if (res.bookingType !== 'NIGHTLY') {
      throw new Error('Quy tắc [BR-25]: Chỉ đơn đặt phòng theo đêm (NIGHTLY) mới được phép đổi lịch.');
    }

    if (res.status !== 'CONFIRMED') {
      throw new Error('Quy tắc [BR-25]: Chỉ đơn ở trạng thái CONFIRMED mới được đổi lịch.');
    }

    // Kiểm tra H >= 24h
    const refundInfo = calculateCancellationRefundRatio(res.checkInDate);
    if (refundInfo.hoursRemaining < 24.0) {
      throw new Error('Quy tắc [BR-25]: Đổi lịch phải thực hiện trước ít nhất 24 giờ so với 14:00 ngày nhận phòng cũ.');
    }

    const v = validateNightlyDates(newCheckIn, newCheckOut);
    if (!v.isValid) throw new Error(v.error);

    // Bỏ gán phòng cũ (nếu có)
    const rooms = mockDb.getRooms();
    if (res.roomId) {
      const oldRoom = rooms.find((r) => r.id === res.roomId);
      if (oldRoom && oldRoom.status === 'RESERVED') {
        oldRoom.status = 'AVAILABLE';
        oldRoom.assignedReservationId = undefined;
      }
    }

    // Cập nhật ngày và tính cọc chênh lệch
    const nights = v.nights || 1;
    const newRoomCharge = nights * res.snapNightlyRate;
    const newDepositRequired = Math.round((newRoomCharge * res.snapDepositRatePercent) / 100);

    res.checkInDate = newCheckIn;
    res.checkOutDate = newCheckOut;
    res.depositRequired = newDepositRequired;
    res.depositPaid = newDepositRequired; // điều chỉnh chênh lệch qua gateway
    res.roomId = undefined;
    res.roomNumber = undefined;

    mockDb.saveRooms(rooms);
    mockDb.saveReservations(reservations);
    return res;
  },

  // Hủy đơn đặt phòng kèm hoàn cọc theo mốc (BR-21, BR-22, BR-23)
  cancelReservation: async (reservationId: string): Promise<{ reservation: Reservation; refundAmount: number; refundPercentLabel: string }> => {
    const reservations = mockDb.getReservations();
    const res = reservations.find((r) => r.id === reservationId);
    if (!res) throw new Error('Không tìm thấy đơn đặt phòng.');

    if (res.status !== 'CONFIRMED') {
      throw new Error(`Quy tắc [BR-23]: Chỉ có thể hủy đơn ở trạng thái CONFIRMED (Trạng thái hiện tại: ${res.status}).`);
    }

    const refundCalc = calculateCancellationRefundRatio(res.checkInDate);
    const refundAmount = Math.round(res.depositPaid * refundCalc.refundRatio);

    res.status = 'CANCELLED';
    res.cancelledAt = new Date().toISOString();
    res.depositRefunded = refundAmount;

    // Trả phòng RESERVED về AVAILABLE (BR-08)
    if (res.roomId) {
      const rooms = mockDb.getRooms();
      const room = rooms.find((r) => r.id === res.roomId);
      if (room && room.status === 'RESERVED') {
        room.status = 'AVAILABLE';
        room.assignedReservationId = undefined;
        mockDb.saveRooms(rooms);
      }
    }

    mockDb.saveReservations(reservations);
    return { reservation: res, refundAmount, refundPercentLabel: refundCalc.refundPercentLabel };
  },

  // Cập nhật thông tin khách đại diện (BR-27)
  updateGuestProfile: async (
    reservationId: string,
    guestInfo: { fullName: string; phone: string; email?: string }
  ): Promise<Reservation> => {
    const reservations = mockDb.getReservations();
    const res = reservations.find((r) => r.id === reservationId);
    if (!res) throw new Error('Không tìm thấy đơn đặt phòng.');

    if (res.status !== 'CONFIRMED' && res.status !== 'CHECKED_IN') {
      throw new Error('Quy tắc [BR-27]: Chỉ được sửa thông tin khách đối với đơn CONFIRMED hoặc CHECKED_IN.');
    }

    const name = (guestInfo.fullName || '').trim();
    if (!name || name.length > 100) throw new Error('Tên khách hàng từ 1 đến 100 ký tự (BR-09).');
    const phone = (guestInfo.phone || '').trim();
    if (!/^\d{9,11}$/.test(phone)) throw new Error('Số điện thoại gồm 9 đến 11 chữ số (BR-09).');

    res.guestInfo = {
      fullName: name,
      phone,
      email: guestInfo.email?.trim(),
    };

    mockDb.saveReservations(reservations);
    return res;
  },

  // Cập nhật đầy đủ thông tin đơn đặt phòng (Chế độ Sửa giống form Tạo đặt phòng)
  updateReservation: async (
    reservationId: string,
    data: {
      bookingType: BookingType;
      roomType: Room['type'];
      guestInfo: { fullName: string; phone: string; email?: string };
      checkInDate: string;
      checkOutDate: string;
      hourlyStartTime?: string;
      hourlyDurationHours?: number;
      adultCount: number;
      child6to11Count: number;
      childUnder6Count: number;
      guestCount: number;
      vipGuest?: boolean;
      snapVoucherCode?: string;
      snapVoucherType?: 'PERCENT' | 'FIXED';
      snapVoucherValue?: number;
      snapVoucherMaxDiscount?: number;
      notes?: string;
    }
  ): Promise<Reservation> => {
    const reservations = mockDb.getReservations();
    const res = reservations.find((r) => r.id === reservationId);
    if (!res) throw new Error('Không tìm thấy đơn đặt phòng.');

    if (res.status === 'CANCELLED' || res.status === 'CHECKED_OUT') {
      throw new Error('Không thể chỉnh sửa đơn đặt phòng đã hủy hoặc đã trả phòng.');
    }

    const name = (data.guestInfo.fullName || '').trim();
    if (!name || name.length > 100) {
      throw new Error('Quy tắc [BR-09]: Tên khách hàng bắt buộc và dài từ 1 đến 100 ký tự.');
    }
    const phone = (data.guestInfo.phone || '').trim();
    if (!/^\d{9,11}$/.test(phone)) {
      throw new Error('Quy tắc [BR-09]: Số điện thoại phải gồm 9 đến 11 chữ số.');
    }

    let nights = 1;
    if (data.bookingType === 'NIGHTLY') {
      const v = validateNightlyDates(data.checkInDate, data.checkOutDate);
      if (!v.isValid) throw new Error(v.error);
      nights = v.nights || 1;
    } else {
      const v = validateHourlyBooking(
        data.checkInDate,
        data.hourlyStartTime || '09:00',
        data.hourlyDurationHours || 2,
        data.guestCount
      );
      if (!v.isValid) throw new Error(v.error);
    }

    const rooms = mockDb.getRooms();
    const categoryRoom = rooms.find((r) => r.type === data.roomType && r.pricePerNight > 0);
    const rate = categoryRoom?.pricePerNight || res.snapNightlyRate;

    // Nếu thay đổi hạng phòng khi đơn đang CONFIRMED & đã gán phòng khác hạng
    if (res.status === 'CONFIRMED' && res.roomType !== data.roomType && res.roomId) {
      const oldRoom = rooms.find((r) => r.id === res.roomId);
      if (oldRoom && oldRoom.status === 'RESERVED') {
        oldRoom.status = 'AVAILABLE';
        oldRoom.assignedReservationId = undefined;
      }
      const nextRoom = rooms.find((r) => r.type === data.roomType && r.status === 'AVAILABLE');
      if (nextRoom) {
        nextRoom.status = 'RESERVED';
        nextRoom.assignedReservationId = res.id;
        res.roomId = nextRoom.id;
        res.roomNumber = nextRoom.roomNumber;
      } else {
        res.roomId = undefined;
        res.roomNumber = undefined;
      }
      mockDb.saveRooms(rooms);
    }

    let subtotal = 0;
    if (data.bookingType === 'NIGHTLY') {
      subtotal = nights * rate;
    } else {
      const duration = data.hourlyDurationHours || 2;
      const ratio = duration <= 3 ? 0.3 : Math.min(1.0, 0.3 + (duration - 3) * 0.1);
      subtotal = Math.round(rate * ratio);
    }

    const vipDiscount =
      data.bookingType === 'NIGHTLY' && Boolean(data.vipGuest) && nights >= 3
        ? Math.round(subtotal * 0.1)
        : 0;
    let voucherDiscount = 0;
    if (data.snapVoucherCode && data.snapVoucherValue) {
      if (data.snapVoucherType === 'PERCENT') {
        const raw = Math.round((subtotal * data.snapVoucherValue) / 100);
        voucherDiscount = data.snapVoucherMaxDiscount ? Math.min(raw, data.snapVoucherMaxDiscount) : raw;
      } else {
        voucherDiscount = Math.min(subtotal, data.snapVoucherValue);
      }
    }
    const afterDiscount = Math.max(0, subtotal - Math.min(subtotal, vipDiscount + voucherDiscount));
    const depositRequired = Math.round((afterDiscount * (res.snapDepositRatePercent || 30)) / 100);

    res.bookingType = data.bookingType;
    res.roomType = data.roomType;
    res.guestInfo = {
      fullName: name,
      phone,
      email: data.guestInfo.email?.trim() || undefined,
    };
    res.checkInDate = data.checkInDate;
    res.checkOutDate = data.bookingType === 'HOURLY' ? data.checkInDate : data.checkOutDate;
    res.hourlyStartTime = data.bookingType === 'HOURLY' ? data.hourlyStartTime : undefined;
    res.hourlyDurationHours = data.bookingType === 'HOURLY' ? data.hourlyDurationHours : undefined;
    res.adultCount = data.adultCount;
    res.child6to11Count = data.child6to11Count;
    res.childUnder6Count = data.childUnder6Count;
    res.guestCount = data.guestCount;
    res.vipGuest = Boolean(data.vipGuest);
    res.snapNightlyRate = rate;
    res.snapVoucherCode = data.snapVoucherCode;
    res.snapVoucherType = data.snapVoucherType;
    res.snapVoucherValue = data.snapVoucherValue;
    res.snapVoucherMaxDiscount = data.snapVoucherMaxDiscount;
    res.totalPrice = afterDiscount;
    res.depositRequired = depositRequired;
    res.notes = data.notes?.trim() || undefined;

    mockDb.saveReservations(reservations);
    return res;
  },

  // Gán phòng trước cho đơn CONFIRMED (BR-08)
  preAssignRoom: async (reservationId: string, roomId: string): Promise<Reservation> => {
    const reservations = mockDb.getReservations();
    const res = reservations.find((r) => r.id === reservationId);
    if (!res) throw new Error('Không tìm thấy đơn đặt phòng.');

    const rooms = mockDb.getRooms();
    const targetRoom = rooms.find((r) => r.id === roomId);
    if (!targetRoom) throw new Error('Phòng không tồn tại.');

    if (targetRoom.status !== 'AVAILABLE') {
      throw new Error(`Phòng ${targetRoom.roomNumber} đang ở trạng thái ${targetRoom.status}, không thể gán.`);
    }

    if (targetRoom.type !== res.roomType) {
      throw new Error(`Phòng ${targetRoom.roomNumber} (${targetRoom.type}) không khớp loại phòng đã đặt (${res.roomType}).`);
    }

    // Nếu trước đó đã gán phòng khác -> giải phóng phòng cũ
    if (res.roomId) {
      const oldRoom = rooms.find((r) => r.id === res.roomId);
      if (oldRoom && oldRoom.status === 'RESERVED') {
        oldRoom.status = 'AVAILABLE';
        oldRoom.assignedReservationId = undefined;
      }
    }

    res.roomId = targetRoom.id;
    res.roomNumber = targetRoom.roomNumber;
    targetRoom.status = 'RESERVED';
    targetRoom.assignedReservationId = res.id;

    mockDb.saveRooms(rooms);
    mockDb.saveReservations(reservations);
    return res;
  },

  // ==========================================
  // [F04] Check-in / Check-out (BR-80..84, BR-10, BR-11)
  // ==========================================
  checkIn: async (reservationId: string, assignedRoomId?: string): Promise<{ reservation: Reservation; room: Room }> => {
    const reservations = mockDb.getReservations();
    const res = reservations.find((r) => r.id === reservationId);
    if (!res) throw new Error('Không tìm thấy đơn đặt phòng.');

    if (res.status !== 'CONFIRMED') {
      throw new Error(`Quy tắc [BR-80]: Chỉ đơn CONFIRMED mới được nhận phòng (Hiện tại: ${res.status}).`);
    }

    const rooms = mockDb.getRooms();
    const targetRoomId = assignedRoomId || res.roomId;
    if (!targetRoomId) throw new Error('Vui lòng chọn phòng để nhận.');

    const room = rooms.find((r) => r.id === targetRoomId);
    if (!room) throw new Error('Phòng không tồn tại.');

    // BR-81: Phải ở trạng thái AVAILABLE hoặc RESERVED cho chính đơn này
    if (room.status !== 'AVAILABLE' && !(room.status === 'RESERVED' && room.assignedReservationId === res.id)) {
      throw new Error(`Quy tắc [BR-81]: Phòng ${room.roomNumber} không sẵn sàng nhận (Trạng thái: ${room.status}).`);
    }

    // Chuyển đổi trạng thái (BR-65, BR-66, BR-81)
    room.status = 'OCCUPIED';
    room.assignedReservationId = res.id;
    res.status = 'CHECKED_IN';
    res.roomId = room.id;
    res.roomNumber = room.roomNumber;
    res.actualCheckInTime = new Date().toISOString();

    mockDb.saveRooms(rooms);
    mockDb.saveReservations(reservations);

    // Khởi tạo Draft Invoice nếu chưa có
    const invoices = mockDb.getInvoices();
    let invoice = invoices.find((inv) => inv.reservationId === res.id);
    if (!invoice) {
      const nights = Math.max(1, (new Date(res.checkOutDate).getTime() - new Date(res.checkInDate).getTime()) / (1000 * 3600 * 24));
      const calc = calculateFullInvoice({
        bookingType: res.bookingType,
        nightlyRate: res.snapNightlyRate,
        nights,
        hourlyDurationHours: res.hourlyDurationHours || 2,
        actualCheckInTime: res.actualCheckInTime,
        depositPaid: res.depositPaid,
      });

      invoice = {
        id: `inv-${res.id}`,
        invoiceNumber: `INV-${new Date().getFullYear()}${String(new Date().getMonth() + 1).padStart(2, '0')}-${room.roomNumber}`,
        reservationId: res.id,
        reservationCode: res.reservationCode,
        roomNumber: room.roomNumber,
        guestName: res.guestInfo.fullName,
        bookingType: res.bookingType,
        checkInDate: res.checkInDate,
        checkOutDate: res.checkOutDate,
        items: [
          {
            id: `it-${Date.now()}-room`,
            description: `Tiền phòng ${room.roomNumber} (${res.bookingType === 'NIGHTLY' ? `${nights} đêm` : `${res.hourlyDurationHours} giờ`})`,
            quantity: nights,
            unitPrice: res.snapNightlyRate,
            total: calc.roomCharge,
            type: 'ROOM',
          },
        ],
        roomCharge: calc.roomCharge,
        holidaySurcharge: calc.holidaySurcharge,
        earlyCheckInSurcharge: calc.earlyCheckInSurcharge,
        lateCheckOutSurcharge: calc.lateCheckOutSurcharge,
        extraAdultSurcharge: calc.extraAdultSurcharge,
        extraChildSurcharge: calc.extraChildSurcharge,
        discount: calc.discount,
        serviceFeeBase: calc.serviceFeeBase,
        serviceFee: calc.serviceFee,
        extraServicesTotal: 0,
        taxableAmount: calc.taxableAmount,
        vatAmount: calc.vatAmount,
        totalAmount: calc.totalAmount,
        depositPaid: res.depositPaid,
        amountDue: calc.amountDue,
        status: 'DRAFT',
        issuedAt: new Date().toISOString(),
        payments: [
          {
            id: `pay-init-${Date.now()}`,
            type: 'DEPOSIT_CHARGE',
            amount: res.depositPaid,
            method: 'BANK_TRANSFER',
            transactionDate: res.createdAt,
            idempotencyKey: `init-${res.id}`,
            note: 'Tiền đặt cọc đã thu',
            status: 'SUCCEEDED',
          },
        ],
        createdAt: new Date().toISOString(),
      };
      invoices.push(invoice);
      mockDb.saveInvoices(invoices);
    }

    return { reservation: res, room };
  },

  // Xem số dư tạm tính tại thời điểm hiện tại (BR-87) - đủ 17 trường
  getInterimBalance: async (reservationId: string): Promise<InterimBalance> => {
    const reservations = mockDb.getReservations();
    const res = reservations.find((r) => r.id === reservationId);
    if (!res) {
      throw createMockHttpError(404, 'Không tìm thấy đơn đặt phòng.');
    }
    if (res.status !== 'CHECKED_IN') {
      throw createMockHttpError(409, 'Quy tắc [BR-87]: Chỉ xem số dư tạm tính đối với phòng đang ở (CHECKED_IN).');
    }

    const invoices = mockDb.getInvoices();
    const existing = invoices.find((inv) => inv.reservationId === res.id);
    if (existing) {
      return {
        reservationId: res.id,
        asOf: new Date().toISOString(),
        roomCharge: existing.roomCharge,
        holidaySurcharge: existing.holidaySurcharge,
        earlyCheckInSurcharge: existing.earlyCheckInSurcharge,
        lateCheckOutSurcharge: existing.lateCheckOutSurcharge,
        extraAdultSurcharge: existing.extraAdultSurcharge,
        extraChildSurcharge: existing.extraChildSurcharge,
        discount: existing.discount,
        serviceFeeBase: existing.serviceFeeBase,
        serviceFee: existing.serviceFee,
        extraServicesTotal: existing.extraServicesTotal,
        taxableAmount: existing.taxableAmount,
        vatAmount: existing.vatAmount,
        totalAmount: existing.totalAmount,
        depositPaid: existing.depositPaid,
        amountDue: existing.amountDue,
      };
    }

    const nights = Math.max(
      1,
      Math.round((new Date(res.checkOutDate).getTime() - new Date(res.checkInDate).getTime()) / (1000 * 3600 * 24))
    );
    const calc = calculateFullInvoice({
      bookingType: res.bookingType,
      nightlyRate: res.snapNightlyRate,
      nights,
      hourlyDurationHours: res.hourlyDurationHours || 2,
      actualCheckInTime: res.actualCheckInTime,
      depositPaid: res.depositPaid,
    });

    return {
      reservationId: res.id,
      asOf: new Date().toISOString(),
      roomCharge: calc.roomCharge,
      holidaySurcharge: calc.holidaySurcharge,
      earlyCheckInSurcharge: calc.earlyCheckInSurcharge,
      lateCheckOutSurcharge: calc.lateCheckOutSurcharge,
      extraAdultSurcharge: calc.extraAdultSurcharge,
      extraChildSurcharge: calc.extraChildSurcharge,
      discount: calc.discount,
      serviceFeeBase: calc.serviceFeeBase,
      serviceFee: calc.serviceFee,
      extraServicesTotal: calc.servicesTotal,
      taxableAmount: calc.taxableAmount,
      vatAmount: calc.vatAmount,
      totalAmount: calc.totalAmount,
      depositPaid: res.depositPaid,
      amountDue: calc.amountDue,
    };
  },

  // Check-out xử lý 3 nhánh amountDue & chuyển phòng sang CLEANING (BR-83, BR-84, BR-111)
  checkOut: async (
    reservationId: string,
    payload: { paymentAmount?: number } = {},
    idempotencyKey?: string
  ): Promise<{
    reservationCode: string;
    status: 'CHECKED_OUT';
    invoiceId: string;
    invoiceNumber: string;
    totalAmount: number;
    amountDue: number;
    roomStatus: 'CLEANING';
  }> => {
    void idempotencyKey;
    const reservations = mockDb.getReservations();
    const res = reservations.find((r) => r.id === reservationId);
    if (!res) throw createMockHttpError(404, 'Không tìm thấy đơn đặt phòng.');
    if (res.status !== 'CHECKED_IN') {
      throw createMockHttpError(409, 'Quy tắc [BR-83]: Chỉ được trả phòng cho đơn đang ở (CHECKED_IN).');
    }

    const balance = await mockHandlers.getInterimBalance(reservationId);
    if (balance.amountDue > 0 && payload.paymentAmount !== balance.amountDue) {
      throw createMockHttpError(422, 'Số tiền thanh toán không khớp số dư hiện tại.');
    }

    const rooms = mockDb.getRooms();
    const room = rooms.find((r) => r.id === res.roomId || r.roomNumber === res.roomNumber);
    const nowIso = new Date().toISOString();
    res.actualCheckOutTime = nowIso;

    const invoices = mockDb.getInvoices();
    let invoice = invoices.find((inv) => inv.reservationId === res.id);
    const roomNumber = room?.roomNumber || res.roomNumber || '---';

    if (!invoice) {
      invoice = {
        id: `inv-${res.id}`,
        invoiceNumber: `INV-${new Date().getFullYear()}${String(new Date().getMonth() + 1).padStart(2, '0')}-${roomNumber}`,
        reservationId: res.id,
        reservationCode: res.reservationCode,
        roomNumber,
        guestName: res.guestInfo.fullName,
        bookingType: res.bookingType,
        checkInDate: res.checkInDate,
        checkOutDate: res.checkOutDate,
        roomCharge: balance.roomCharge,
        holidaySurcharge: balance.holidaySurcharge,
        earlyCheckInSurcharge: balance.earlyCheckInSurcharge,
        lateCheckOutSurcharge: balance.lateCheckOutSurcharge,
        extraAdultSurcharge: balance.extraAdultSurcharge,
        extraChildSurcharge: balance.extraChildSurcharge,
        discount: balance.discount,
        serviceFeeBase: balance.serviceFeeBase,
        serviceFee: balance.serviceFee,
        extraServicesTotal: balance.extraServicesTotal,
        taxableAmount: balance.taxableAmount,
        vatAmount: balance.vatAmount,
        totalAmount: balance.totalAmount,
        depositPaid: balance.depositPaid,
        amountDue: balance.amountDue,
        status: 'ISSUED',
        issuedAt: nowIso,
        createdAt: nowIso,
      };
      invoices.push(invoice);
    } else {
      invoice.reservationCode = res.reservationCode;
      invoice.roomCharge = balance.roomCharge;
      invoice.holidaySurcharge = balance.holidaySurcharge;
      invoice.earlyCheckInSurcharge = balance.earlyCheckInSurcharge;
      invoice.lateCheckOutSurcharge = balance.lateCheckOutSurcharge;
      invoice.extraAdultSurcharge = balance.extraAdultSurcharge;
      invoice.extraChildSurcharge = balance.extraChildSurcharge;
      invoice.discount = balance.discount;
      invoice.serviceFeeBase = balance.serviceFeeBase;
      invoice.serviceFee = balance.serviceFee;
      invoice.extraServicesTotal = balance.extraServicesTotal;
      invoice.taxableAmount = balance.taxableAmount;
      invoice.vatAmount = balance.vatAmount;
      invoice.totalAmount = balance.totalAmount;
      invoice.depositPaid = balance.depositPaid;
      invoice.amountDue = balance.amountDue;
      invoice.status = 'ISSUED';
      invoice.issuedAt = nowIso;
    }

    // BR-65, BR-66: Phòng chuyển sang CLEANING, đơn sang CHECKED_OUT
    if (room) {
      room.status = 'CLEANING';
      room.assignedReservationId = undefined;
      const cleaningTasks = mockDb.getCleaningTasks();
      const newTask: CleaningTask = {
        id: `task-${room.roomNumber}-${Date.now().toString().slice(-4)}`,
        roomId: room.id,
        roomNumber: room.roomNumber,
        reservationId: res.id,
        status: 'PENDING',
        createdAt: nowIso,
      };
      cleaningTasks.push(newTask);
      mockDb.saveCleaningTasks(cleaningTasks);
      mockDb.saveRooms(rooms);
    }

    res.status = 'CHECKED_OUT';
    mockDb.saveReservations(reservations);
    mockDb.saveInvoices(invoices);

    return {
      reservationCode: res.reservationCode,
      status: 'CHECKED_OUT',
      invoiceId: invoice.id,
      invoiceNumber: invoice.invoiceNumber,
      totalAmount: invoice.totalAmount,
      amountDue: invoice.amountDue,
      roomStatus: 'CLEANING',
    };
  },

  // ==========================================
  // [F05] Billing & Invoices (BR-50, BR-54)
  // ==========================================
  getInvoices: async (): Promise<Invoice[]> => {
    return mockDb.getInvoices().filter((inv) => inv.status === 'ISSUED');
  },

  getInvoiceById: async (invoiceId: string): Promise<Invoice | null> => {
    const invoices = mockDb.getInvoices();
    return invoices.find((inv) => inv.id === invoiceId || inv.invoiceNumber === invoiceId) || null;
  },

  getInvoiceByReservation: async (reservationId: string): Promise<Invoice | null> => {
    const invoices = mockDb.getInvoices();
    return invoices.find((inv) => inv.reservationId === reservationId && inv.status === 'ISSUED') || null;
  },

  // ==========================================
  // [F06] Service & Housekeeping (BR-34..36, BR-110..114)
  // ==========================================
  getCatalogItems: async (): Promise<ServiceCatalogItem[]> => {
    const role = getStoredMockRole();
    if (role === 'HOUSEKEEPER') {
      throw createMockHttpError(403, 'Bạn không có quyền xem danh mục dịch vụ.');
    }
    return mockDb.getCatalog();
  },

  createCatalogItem: async (body: CreateCatalogItemRequest): Promise<ServiceCatalogItem> => {
    if (getStoredMockRole() !== 'ADMIN') {
      throw createMockHttpError(403, 'Chỉ Quản trị viên được thay đổi danh mục dịch vụ.');
    }
    const catalog = mockDb.getCatalog();
    const code = body.code.trim();
    const name = body.name.trim();
    if (!/^[A-Za-z0-9]{2,10}$/.test(code)) {
      throw createMockHttpError(422, 'Mã dịch vụ phải có từ 2 đến 10 ký tự chữ hoặc số.');
    }
    if (catalog.some((entry) => entry.code.toLowerCase() === code.toLowerCase())) {
      throw createMockHttpError(409, 'Mã dịch vụ này đã tồn tại.');
    }
    if (!name || name.length > 100) {
      throw createMockHttpError(422, 'Tên dịch vụ phải có từ 1 đến 100 ký tự.');
    }
    if (body.category !== 'MINIBAR' && body.category !== 'LAUNDRY') {
      throw createMockHttpError(422, 'Loại dịch vụ phải là Minibar hoặc Giặt ủi.');
    }
    if (!Number.isInteger(body.unitPrice) || body.unitPrice < 1 || body.unitPrice > 5_000_000) {
      throw createMockHttpError(422, 'Đơn giá phải là số nguyên từ 1 đến 5.000.000đ.');
    }
    const created: ServiceCatalogItem = {
      code,
      name,
      category: body.category,
      unitPrice: body.unitPrice,
      active: body.active ?? true,
    };
    mockDb.saveCatalog([...catalog, created]);
    return created;
  },

  updateCatalogItem: async (
    code: string,
    body: UpdateCatalogItemRequest,
  ): Promise<ServiceCatalogItem> => {
    if (getStoredMockRole() !== 'ADMIN') {
      throw createMockHttpError(403, 'Chỉ Quản trị viên được thay đổi danh mục dịch vụ.');
    }
    const catalog = mockDb.getCatalog();
    const current = catalog.find((entry) => entry.code === code);
    if (!current) {
      throw createMockHttpError(404, 'Không tìm thấy dịch vụ cần cập nhật.');
    }
    let nextName = current.name;
    if (body.name !== undefined && body.name !== null) {
      const trimmed = body.name.trim();
      if (!trimmed || trimmed.length > 100) {
        throw createMockHttpError(422, 'Tên dịch vụ phải có từ 1 đến 100 ký tự.');
      }
      nextName = trimmed;
    }
    let nextPrice = current.unitPrice;
    if (body.unitPrice !== undefined && body.unitPrice !== null) {
      if (!Number.isInteger(body.unitPrice) || body.unitPrice < 1 || body.unitPrice > 5_000_000) {
        throw createMockHttpError(422, 'Đơn giá phải là số nguyên từ 1 đến 5.000.000đ.');
      }
      nextPrice = body.unitPrice;
    }
    const nextActive = body.active !== undefined && body.active !== null ? body.active : current.active;
    const updated: ServiceCatalogItem = {
      code: current.code,
      name: nextName,
      category: current.category,
      unitPrice: nextPrice,
      active: nextActive,
    };
    mockDb.saveCatalog(catalog.map((entry) => (entry.code === current.code ? updated : entry)));
    return updated;
  },

  orderService: async (roomNumber: string, itemCode: string, quantity: number): Promise<Invoice> => {
    const rooms = mockDb.getRooms();
    const room = rooms.find((r) => r.roomNumber === roomNumber);
    if (!room || room.status !== 'OCCUPIED') {
      throw new Error('Quy tắc [BR-37]: Chỉ có thể thêm dịch vụ vào phòng đang có khách ở (OCCUPIED).');
    }

    const catalog = mockDb.getCatalog();
    const item = catalog.find((i) => i.code === itemCode && i.active);
    if (!item) throw new Error('Mặt hàng dịch vụ không tồn tại hoặc đã ngừng phục vụ (BR-110).');

    if (quantity < 1 || quantity > 99) {
      throw new Error('Quy tắc [BR-34, BR-35]: Số lượng dịch vụ từ 1 đến 99.');
    }

    const invoices = mockDb.getInvoices();
    const invoice = invoices.find((inv) => inv.roomNumber === roomNumber && inv.status === 'DRAFT');
    if (!invoice) throw new Error('Không tìm thấy hóa đơn chưa xuất của phòng.');

    const lineTotal = item.unitPrice * quantity;
    invoice.items = invoice.items ?? [];
    invoice.items.push({
      id: `it-${Date.now()}-${item.code}`,
      description: `${item.name} (${item.code})`,
      quantity,
      unitPrice: item.unitPrice,
      total: lineTotal,
      type: 'SERVICE',
      serviceType: item.category,
    });

    invoice.extraServicesTotal += lineTotal;
    // Cập nhật lại các chỉ số hóa đơn
    const calc = calculateFullInvoice({
      bookingType: invoice.bookingType ?? 'NIGHTLY',
      nightlyRate: invoice.roomCharge,
      servicesTotal: invoice.extraServicesTotal,
      depositPaid: invoice.depositPaid,
    });

    invoice.serviceFeeBase = calc.serviceFeeBase;
    invoice.serviceFee = calc.serviceFee;
    invoice.taxableAmount = calc.taxableAmount;
    invoice.vatAmount = calc.vatAmount;
    invoice.totalAmount = calc.totalAmount;
    invoice.amountDue = calc.amountDue;

    mockDb.saveInvoices(invoices);
    return invoice;
  },

  // Ghi nhận bồi thường hư hao tài sản (BR-36)
  recordDamage: async (roomNumber: string, amount: number, note: string): Promise<Invoice> => {
    const rooms = mockDb.getRooms();
    const room = rooms.find((r) => r.roomNumber === roomNumber);
    if (!room || room.status !== 'OCCUPIED') {
      throw new Error('Quy tắc [BR-37]: Chỉ có thể ghi nhận bồi thường hư hao vào phòng đang ở (OCCUPIED).');
    }

    if (amount < 1 || amount > 50000000 || !Number.isInteger(amount)) {
      throw new Error('Quy tắc [BR-36]: Tiền bồi thường hư hao phải là số nguyên từ 1 đến 50.000.000 VNĐ.');
    }

    const trimmedNote = (note || '').trim();
    if (!trimmedNote || trimmedNote.length > 200) {
      throw new Error('Quy tắc [BR-36]: Ghi chú giải trình hư hại bắt buộc và dài từ 1 đến 200 ký tự.');
    }

    const invoices = mockDb.getInvoices();
    const invoice = invoices.find((inv) => inv.roomNumber === roomNumber && inv.status === 'DRAFT');
    if (!invoice) throw new Error('Không tìm thấy hóa đơn của phòng.');

    invoice.items = invoice.items ?? [];
    invoice.items.push({
      id: `it-${Date.now()}-damage`,
      description: `Bồi thường hư hại tài sản: ${trimmedNote}`,
      quantity: 1,
      unitPrice: amount,
      total: amount,
      type: 'SERVICE',
      serviceType: 'DAMAGE',
      damageNote: trimmedNote,
    });

    invoice.extraServicesTotal += amount;
    const calc = calculateFullInvoice({
      bookingType: invoice.bookingType ?? 'NIGHTLY',
      nightlyRate: invoice.roomCharge,
      servicesTotal: invoice.extraServicesTotal,
      depositPaid: invoice.depositPaid,
    });

    invoice.taxableAmount = calc.taxableAmount;
    invoice.vatAmount = calc.vatAmount;
    invoice.totalAmount = calc.totalAmount;
    invoice.amountDue = calc.amountDue;

    mockDb.saveInvoices(invoices);
    return invoice;
  },

  // Quản lý nhiệm vụ dọn phòng vòng đời 2 bước (BR-111, BR-112)
  getCleaningTasks: async (): Promise<CleaningTask[]> => {
    const roomTypes = new Map(mockDb.getRooms().map((room) => [room.id, room.type]));
    return mockDb.getCleaningTasks().map((task) => ({
      ...task,
      roomType: roomTypes.get(task.roomId) ?? task.roomType,
    }));
  },

  assignCleaningTask: async (taskId: string, housekeeperId: string): Promise<CleaningTask> => {
    const tasks = mockDb.getCleaningTasks();
    const task = tasks.find((item) => item.id === taskId);
    if (!task) throw new Error('Nhiệm vụ không tồn tại.');
    if (task.status !== 'PENDING' && task.status !== 'IN_PROGRESS') throw new Error('Nhiệm vụ đã kết thúc.');
    const housekeeper = mockDb.getUsers().find((user) => user.id === housekeeperId && user.role === 'HOUSEKEEPER' && user.isActive);
    if (!housekeeper) throw new Error('Nhân viên buồng phòng không tồn tại hoặc đã ngừng hoạt động.');
    task.assignedHousekeeperId = housekeeper.id;
    task.assignedHousekeeperName = housekeeper.fullName || housekeeper.username;
    mockDb.saveCleaningTasks(tasks);
    return task;
  },

  startCleaningTask: async (taskId: string, housekeeperId: string, housekeeperName: string): Promise<CleaningTask> => {
    const tasks = mockDb.getCleaningTasks();
    const task = tasks.find((t) => t.id === taskId);
    if (!task) throw new Error('Nhiệm vụ không tồn tại.');
    if (task.assignedHousekeeperId && task.assignedHousekeeperId !== housekeeperId) {
      throw new Error('Nhiệm vụ đã được giao cho nhân viên khác.');
    }

    if (task.status !== 'PENDING') {
      throw new Error(`Quy tắc [BR-112]: Chỉ nhiệm vụ PENDING mới có thể chuyển sang IN_PROGRESS (Hiện tại: ${task.status}).`);
    }

    // Chuyển bước 1: PENDING -> IN_PROGRESS
    task.status = 'IN_PROGRESS';
    task.assignedHousekeeperId = housekeeperId;
    task.assignedHousekeeperName = housekeeperName;
    mockDb.saveCleaningTasks(tasks);
    return task;
  },

  completeCleaningTask: async (taskId: string, housekeeperId: string): Promise<{ task: CleaningTask; room: Room }> => {
    const tasks = mockDb.getCleaningTasks();
    const task = tasks.find((t) => t.id === taskId);
    if (!task) throw new Error('Nhiệm vụ không tồn tại.');
    if (task.assignedHousekeeperId !== housekeeperId) {
      throw new Error('Chỉ nhân viên đang phụ trách mới có thể hoàn thành nhiệm vụ.');
    }

    if (task.status !== 'IN_PROGRESS') {
      throw new Error(`Quy tắc [BR-112]: Chỉ nhiệm vụ IN_PROGRESS mới có thể chuyển sang DONE (Hiện tại: ${task.status}). Không nhảy bước!`);
    }

    const rooms = mockDb.getRooms();
    const room = rooms.find((r) => r.id === task.roomId);
    if (!room) throw new Error('Phòng không tồn tại.');
    if (room.status !== 'CLEANING') throw new Error('Phòng không còn ở trạng thái chờ dọn.');

    // Chuyển bước 2: IN_PROGRESS -> DONE & Phòng từ CLEANING -> AVAILABLE (BR-65, BR-112)
    task.status = 'DONE';
    task.completedAt = new Date().toISOString();
    room.status = 'AVAILABLE';

    mockDb.saveCleaningTasks(tasks);
    mockDb.saveRooms(rooms);
    return { task, room };
  },

  confirmRoomCleaned: async (roomId: string): Promise<Room> => {
    const rooms = mockDb.getRooms();
    const room = rooms.find((r) => r.id === roomId || r.roomNumber === roomId);
    if (!room) throw new Error('Phòng không tồn tại.');
    room.status = 'AVAILABLE';
    mockDb.saveRooms(rooms);
    return room;
  },

  // ==========================================
  // [F07] Reports & Settings (BR-88, BR-89, BR-120..124)
  // ==========================================
  getSystemConfig: async (): Promise<SystemConfig> => {
    if (getStoredMockRole() === 'HOUSEKEEPER') {
      throw createMockHttpError(403, 'Bạn không có quyền xem tham số hệ thống.');
    }
    return mockDb.getConfig();
  },

  updateSystemConfig: async (configData: UpdateConfigRequest): Promise<SystemConfig> => {
    if (getStoredMockRole() !== 'ADMIN') {
      throw createMockHttpError(403, 'Chỉ Quản trị viên mới được cấu hình tham số hệ thống.');
    }

    const hasMaxTwoDecimals = (val: number) => /^\d+(\.\d{1,2})?$/.test(String(val));
    const config = mockDb.getConfig();

    if (configData.depositRatePercent !== undefined && configData.depositRatePercent !== null) {
      const val = configData.depositRatePercent;
      if (typeof val !== 'number' || Number.isNaN(val)) {
        throw createMockHttpError(400, 'Tỷ lệ cọc phải là số hợp lệ.');
      }
      if (val <= 0 || val > 100 || !hasMaxTwoDecimals(val)) {
        throw createMockHttpError(422, 'Tỷ lệ cọc phải lớn hơn 0% và tối đa 100% (tối đa 2 chữ số thập phân).');
      }
      config.depositRatePercent = val;
    }

    if (configData.serviceFeeRatePercent !== undefined && configData.serviceFeeRatePercent !== null) {
      const val = configData.serviceFeeRatePercent;
      if (typeof val !== 'number' || Number.isNaN(val)) {
        throw createMockHttpError(400, 'Phí dịch vụ phải là số hợp lệ.');
      }
      if (val < 0 || val > 20 || !hasMaxTwoDecimals(val)) {
        throw createMockHttpError(422, 'Phí dịch vụ phải từ 0% đến 20% (tối đa 2 chữ số thập phân).');
      }
      config.serviceFeeRatePercent = val;
    }

    if (configData.vatRatePercent !== undefined && configData.vatRatePercent !== null) {
      const val = configData.vatRatePercent;
      if (typeof val !== 'number' || Number.isNaN(val)) {
        throw createMockHttpError(400, 'Thuế VAT phải là số hợp lệ.');
      }
      if (val < 0 || val > 20 || !hasMaxTwoDecimals(val)) {
        throw createMockHttpError(422, 'Thuế VAT phải từ 0% đến 20% (tối đa 2 chữ số thập phân).');
      }
      config.vatRatePercent = val;
    }

    config.updatedAt = new Date().toISOString();
    mockDb.saveConfig(config);
    return config;
  },

  getHolidays: async (): Promise<Holiday[]> => {
    if (getStoredMockRole() === 'HOUSEKEEPER') {
      throw createMockHttpError(403, 'Bạn không có quyền xem danh sách ngày lễ.');
    }
    return [...mockDb.getHolidays()].sort((a, b) => a.monthDay.localeCompare(b.monthDay));
  },

  createHoliday: async (body: HolidayRequest): Promise<Holiday> => {
    if (getStoredMockRole() !== 'ADMIN') {
      throw createMockHttpError(403, 'Chỉ Quản trị viên mới được quản lý ngày lễ.');
    }
    const monthDay = body.monthDay.trim();
    const name = body.name.trim();
    if (!/^\d{2}-\d{2}$/.test(monthDay)) {
      throw createMockHttpError(400, 'Định dạng ngày lễ phải là MM-dd.');
    }
    const daysByMonth: Record<number, number> = { 1: 31, 2: 28, 3: 31, 4: 30, 5: 31, 6: 30, 7: 31, 8: 31, 9: 30, 10: 31, 11: 30, 12: 31 };
    const month = Number(monthDay.slice(0, 2));
    const day = Number(monthDay.slice(3, 5));
    if (monthDay === '02-29' || !daysByMonth[month] || day < 1 || day > daysByMonth[month]) {
      throw createMockHttpError(422, 'Ngày lễ không hợp lệ.');
    }
    if (!name || name.length > 100) {
      throw createMockHttpError(422, 'Tên ngày lễ phải dài từ 1 đến 100 ký tự.');
    }
    const holidays = mockDb.getHolidays();
    if (holidays.some((h) => h.monthDay === monthDay)) {
      throw createMockHttpError(409, 'Ngày lễ đã tồn tại.');
    }
    const created: Holiday = { monthDay, name };
    mockDb.saveHolidays([...holidays, created].sort((a, b) => a.monthDay.localeCompare(b.monthDay)));
    return created;
  },

  updateHoliday: async (oldMonthDay: string, body: HolidayRequest): Promise<Holiday> => {
    if (getStoredMockRole() !== 'ADMIN') {
      throw createMockHttpError(403, 'Chỉ Quản trị viên mới được quản lý ngày lễ.');
    }
    const holidays = mockDb.getHolidays();
    const existing = holidays.find((h) => h.monthDay === oldMonthDay);
    if (!existing) {
      throw createMockHttpError(404, 'Không tìm thấy ngày lễ.');
    }
    const monthDay = body.monthDay.trim();
    const name = body.name.trim();
    if (!/^\d{2}-\d{2}$/.test(monthDay)) {
      throw createMockHttpError(400, 'Định dạng ngày lễ phải là MM-dd.');
    }
    const daysByMonth: Record<number, number> = { 1: 31, 2: 28, 3: 31, 4: 30, 5: 31, 6: 30, 7: 31, 8: 31, 9: 30, 10: 31, 11: 30, 12: 31 };
    const month = Number(monthDay.slice(0, 2));
    const day = Number(monthDay.slice(3, 5));
    if (monthDay === '02-29' || !daysByMonth[month] || day < 1 || day > daysByMonth[month]) {
      throw createMockHttpError(422, 'Ngày lễ không hợp lệ.');
    }
    if (!name || name.length > 100) {
      throw createMockHttpError(422, 'Tên ngày lễ phải dài từ 1 đến 100 ký tự.');
    }
    if (monthDay !== oldMonthDay && holidays.some((h) => h.monthDay === monthDay)) {
      throw createMockHttpError(409, 'Ngày lễ đã tồn tại.');
    }
    const updated: Holiday = { monthDay, name };
    mockDb.saveHolidays(
      holidays
        .map((h) => (h.monthDay === oldMonthDay ? updated : h))
        .sort((a, b) => a.monthDay.localeCompare(b.monthDay)),
    );
    return updated;
  },

  deleteHoliday: async (monthDay: string): Promise<void> => {
    if (getStoredMockRole() !== 'ADMIN') {
      throw createMockHttpError(403, 'Chỉ Quản trị viên mới được quản lý ngày lễ.');
    }
    const holidays = mockDb.getHolidays();
    if (!holidays.some((h) => h.monthDay === monthDay)) {
      throw createMockHttpError(404, 'Không tìm thấy ngày lễ.');
    }
    mockDb.saveHolidays(holidays.filter((h) => h.monthDay !== monthDay));
  },

  getVouchers: async (): Promise<Voucher[]> => {
    if (getStoredMockRole() === 'HOUSEKEEPER') {
      throw createMockHttpError(403, 'Bạn không có quyền xem danh sách voucher.');
    }
    return mockDb.getVouchers();
  },

  createVoucher: async (body: VoucherRequest): Promise<Voucher> => {
    if (getStoredMockRole() !== 'MANAGER') {
      throw createMockHttpError(403, 'Chỉ Quản lý mới được tạo voucher.');
    }
    const code = body.code.trim();
    if (!/^[A-Z0-9]{1,30}$/.test(code)) {
      throw createMockHttpError(400, 'Mã voucher không hợp lệ (chỉ chữ IN HOA và số, 1–30 ký tự).');
    }
    const vouchers = mockDb.getVouchers();
    if (vouchers.some((v) => v.code === code)) {
      throw createMockHttpError(400, 'Mã voucher đã tồn tại.');
    }
    if (body.type === 'PERCENT') {
      if (body.value <= 0 || body.value > 100 || !/^\d+(\.\d{1,2})?$/.test(String(body.value))) {
        throw createMockHttpError(400, 'Giá trị voucher phần trăm không hợp lệ.');
      }
      if (body.maxDiscount !== null && (body.maxDiscount <= 0 || body.maxDiscount >= 1e15)) {
        throw createMockHttpError(400, 'Trần giảm voucher không hợp lệ.');
      }
    } else if (body.type === 'FIXED') {
      if (!Number.isInteger(body.value) || body.value <= 0 || body.value >= 100_000_000) {
        throw createMockHttpError(400, 'Giá trị voucher cố định không hợp lệ.');
      }
    } else {
      throw createMockHttpError(400, 'Loại voucher không hợp lệ.');
    }
    if (!Number.isInteger(body.minNights) || body.minNights < 1 || body.minNights > 32767) {
      throw createMockHttpError(400, 'Số đêm tối thiểu phải là số nguyên từ 1 đến 32.767.');
    }
    if (!body.validFrom || !body.validTo || body.validFrom > body.validTo) {
      throw createMockHttpError(400, 'Khoảng thời gian hiệu lực không hợp lệ.');
    }
    const created: Voucher = {
      code,
      type: body.type,
      value: body.value,
      maxDiscount: body.type === 'FIXED' ? null : body.maxDiscount,
      minNights: body.minNights,
      validFrom: body.validFrom,
      validTo: body.validTo,
    };
    mockDb.saveVouchers([...vouchers, created]);
    return created;
  },

  updateVoucher: async (code: string, body: VoucherRequest): Promise<Voucher> => {
    if (getStoredMockRole() !== 'MANAGER') {
      throw createMockHttpError(403, 'Chỉ Quản lý mới được chỉnh sửa voucher.');
    }
    if (body.code && body.code.trim() !== code) {
      throw createMockHttpError(400, 'Mã voucher trong dữ liệu không khớp với đường dẫn.');
    }
    const vouchers = mockDb.getVouchers();
    if (!vouchers.some((v) => v.code === code)) {
      throw createMockHttpError(404, 'Không tìm thấy voucher.');
    }
    if (body.type === 'PERCENT') {
      if (body.value <= 0 || body.value > 100 || !/^\d+(\.\d{1,2})?$/.test(String(body.value))) {
        throw createMockHttpError(400, 'Giá trị voucher phần trăm không hợp lệ.');
      }
      if (body.maxDiscount !== null && (body.maxDiscount <= 0 || body.maxDiscount >= 1e15)) {
        throw createMockHttpError(400, 'Trần giảm voucher không hợp lệ.');
      }
    } else if (body.type === 'FIXED') {
      if (!Number.isInteger(body.value) || body.value <= 0 || body.value >= 100_000_000) {
        throw createMockHttpError(400, 'Giá trị voucher cố định không hợp lệ.');
      }
    } else {
      throw createMockHttpError(400, 'Loại voucher không hợp lệ.');
    }
    if (!Number.isInteger(body.minNights) || body.minNights < 1 || body.minNights > 32767) {
      throw createMockHttpError(400, 'Số đêm tối thiểu phải là số nguyên từ 1 đến 32.767.');
    }
    if (!body.validFrom || !body.validTo || body.validFrom > body.validTo) {
      throw createMockHttpError(400, 'Khoảng thời gian hiệu lực không hợp lệ.');
    }
    const updated: Voucher = {
      code,
      type: body.type,
      value: body.value,
      maxDiscount: body.type === 'FIXED' ? null : body.maxDiscount,
      minNights: body.minNights,
      validFrom: body.validFrom,
      validTo: body.validTo,
    };
    mockDb.saveVouchers(vouchers.map((v) => (v.code === code ? updated : v)));
    return updated;
  },

  getRevenueReport: async () => {
    const invoices = mockDb.getInvoices();
    const rooms = mockDb.getRooms();
    const reservations = mockDb.getReservations();

    // BR-122: Doanh thu = tổng total của các hóa đơn ISSUED
    const issuedInvoices = invoices.filter((inv) => inv.status === 'ISSUED');
    const totalRevenue = issuedInvoices.reduce((acc, inv) => acc + inv.totalAmount, 0);

    // Tiền hoàn và cọc mất báo riêng biệt (BR-122)
    const totalRefunded = reservations.reduce((acc, r) => acc + (r.depositRefunded || 0), 0);
    const totalForfeited = reservations
      .filter((r) => r.status === 'NO_SHOW')
      .reduce((acc, r) => acc + r.depositPaid, 0);

    // BR-120: Phân bố 5 trạng thái phòng
    const distribution = {
      AVAILABLE: rooms.filter((r) => r.status === 'AVAILABLE').length,
      RESERVED: rooms.filter((r) => r.status === 'RESERVED').length,
      OCCUPIED: rooms.filter((r) => r.status === 'OCCUPIED').length,
      CLEANING: rooms.filter((r) => r.status === 'CLEANING').length,
      OUT_OF_SERVICE: rooms.filter((r) => r.status === 'OUT_OF_SERVICE').length,
      TOTAL: rooms.length,
    };

    const occupancyRate = Math.round((distribution.OCCUPIED / rooms.length) * 100);

    return {
      totalRevenue,
      totalRefunded,
      totalForfeited,
      distribution,
      occupancyRate,
      monthlyData: [
        { month: 'T07', revenue: 45000000 },
        { month: 'T08', revenue: 52000000 },
        { month: 'T09', revenue: 48000000 },
        { month: 'T10', revenue: 61000000 },
        { month: 'T11', revenue: totalRevenue + 28000000 },
      ],
    };
  },
};
