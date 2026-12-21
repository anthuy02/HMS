import { isAxiosError } from 'axios';
import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { mockHandlers } from '../../mocks/mockHandlers';
import { Invoice } from '../../types/billing.types';

export const billingService = {
  getInvoices: async (): Promise<Invoice[]> => {
    if (isMock) return mockHandlers.getInvoices();
    const res = await axiosClient.get<Invoice[]>('/invoices');
    return res.data;
  },

  getInvoiceById: async (invoiceId: string): Promise<Invoice | null> => {
    if (isMock) return mockHandlers.getInvoiceById(invoiceId);
    try {
      const res = await axiosClient.get<Invoice>(`/invoices/${invoiceId}`);
      return res.data;
    } catch (error) {
      if (isAxiosError(error) && error.response?.status === 404) {
        return null;
      }
      throw error;
    }
  },

  getInvoiceByReservation: async (reservationId: string): Promise<Invoice | null> => {
    if (isMock) return mockHandlers.getInvoiceByReservation(reservationId);
    const invoices = await billingService.getInvoices();
    return invoices.find((item) => item.reservationId === reservationId) ?? null;
  },
};
