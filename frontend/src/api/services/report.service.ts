import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { mockHandlers } from '../../mocks/mockHandlers';

export const reportService = {
  getRevenueReport: async () => {
    if (isMock) return mockHandlers.getRevenueReport();
    const res = await axiosClient.get('/reports/revenue');
    return res.data;
  },
};
