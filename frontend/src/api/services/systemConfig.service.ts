import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { mockHandlers } from '../../mocks/mockHandlers';
import type {
  SystemConfig,
  UpdateConfigRequest,
  Holiday,
  HolidayRequest,
  Voucher,
  VoucherRequest,
} from '../../types/systemConfig.types';

export const systemConfigQueryKey = ['system-config'] as const;
export const holidaysQueryKey = ['holidays'] as const;
export const vouchersQueryKey = ['vouchers'] as const;

export const systemConfigService = {
  getConfig: async (): Promise<SystemConfig> => {
    if (isMock) return mockHandlers.getSystemConfig();
    const res = await axiosClient.get<SystemConfig>('/config');
    return res.data;
  },

  updateConfig: async (body: UpdateConfigRequest): Promise<SystemConfig> => {
    if (isMock) return mockHandlers.updateSystemConfig(body);
    const res = await axiosClient.put<SystemConfig>('/config', body);
    return res.data;
  },

  getHolidays: async (): Promise<Holiday[]> => {
    if (isMock) return mockHandlers.getHolidays();
    const res = await axiosClient.get<Holiday[]>('/holidays');
    return res.data;
  },

  createHoliday: async (body: HolidayRequest): Promise<Holiday> => {
    if (isMock) return mockHandlers.createHoliday(body);
    const res = await axiosClient.post<Holiday>('/holidays', body);
    return res.data;
  },

  updateHoliday: async (oldMonthDay: string, body: HolidayRequest): Promise<Holiday> => {
    if (isMock) return mockHandlers.updateHoliday(oldMonthDay, body);
    const res = await axiosClient.put<Holiday>(`/holidays/${encodeURIComponent(oldMonthDay)}`, body);
    return res.data;
  },

  deleteHoliday: async (monthDay: string): Promise<void> => {
    if (isMock) return mockHandlers.deleteHoliday(monthDay);
    await axiosClient.delete(`/holidays/${encodeURIComponent(monthDay)}`);
  },

  getVouchers: async (): Promise<Voucher[]> => {
    if (isMock) return mockHandlers.getVouchers();
    const res = await axiosClient.get<Voucher[]>('/vouchers');
    return res.data;
  },

  createVoucher: async (body: VoucherRequest): Promise<Voucher> => {
    if (isMock) return mockHandlers.createVoucher(body);
    const res = await axiosClient.post<Voucher>('/vouchers', body);
    return res.data;
  },

  updateVoucher: async (code: string, body: VoucherRequest): Promise<Voucher> => {
    if (isMock) return mockHandlers.updateVoucher(code, body);
    const res = await axiosClient.put<Voucher>(`/vouchers/${encodeURIComponent(code)}`, body);
    return res.data;
  },
};
