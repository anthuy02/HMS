import { isAxiosError } from 'axios';
import { useMockApi as isMock } from '../config';
import { axiosClient } from '../axiosClient';
import { getIdempotencyHeaders } from '../idempotencyHelper';
import { mockHandlers } from '../../mocks/mockHandlers';
import type { InterimBalance } from '../../types/billing.types';

export type { InterimBalance };

export interface CheckInResult {
  roomId: string;
  roomNumber: string;
}

export interface CheckOutPayload {
  paymentAmount?: number;
}

export interface CheckOutResult {
  reservationCode: string;
  status: 'CHECKED_OUT';
  invoiceId: string;
  invoiceNumber: string;
  totalAmount: number;
  amountDue: number;
  roomStatus: 'CLEANING';
}

export interface StayApiError extends Error {
  status?: number;
  code?: string;
}

const INTERIM_NUMERIC_FIELDS: ReadonlyArray<keyof InterimBalance> = [
  'roomCharge',
  'holidaySurcharge',
  'earlyCheckInSurcharge',
  'lateCheckOutSurcharge',
  'extraAdultSurcharge',
  'extraChildSurcharge',
  'discount',
  'serviceFeeBase',
  'serviceFee',
  'extraServicesTotal',
  'taxableAmount',
  'vatAmount',
  'totalAmount',
  'depositPaid',
  'amountDue',
];

function isValidInterimBalance(data: InterimBalance | null): data is InterimBalance {
  if (!data) return false;
  return INTERIM_NUMERIC_FIELDS.every((field) => Number.isFinite(data[field]));
}

function toStayApiError(error: unknown, fallbackMessage: string): StayApiError {
  if (isAxiosError<{ message?: string; code?: string }>(error)) {
    const status = error.response?.status;
    const message =
      (typeof error.response?.data?.message === 'string' && error.response.data.message.trim()) ||
      error.message ||
      fallbackMessage;
    const apiErr = new Error(message) as StayApiError;
    apiErr.status = status;
    apiErr.code = error.response?.data?.code;
    return apiErr;
  }
  if (error instanceof Error) {
    return error as StayApiError;
  }
  return new Error(fallbackMessage) as StayApiError;
}

export const stayService = {
  checkIn: async (reservationId: string, roomId: string, idempotencyKey: string): Promise<CheckInResult> => {
    if (isMock) {
      const { room } = await mockHandlers.checkIn(reservationId, roomId);
      return { roomId: room.id, roomNumber: room.roomNumber };
    }
    const res = await axiosClient.post<CheckInResult>(
      `/reservations/${reservationId}/check-in`,
      { roomId },
      { headers: getIdempotencyHeaders(idempotencyKey) }
    );
    return res.data;
  },

  getInterimBalance: async (reservationId: string): Promise<InterimBalance | null> => {
    if (isMock) return mockHandlers.getInterimBalance(reservationId);
    try {
      const { data } = await axiosClient.get<InterimBalance | null>(`/reservations/${reservationId}/interim-balance`);
      // Bản xem trước theo BR-87 cần đủ 17 trường từ máy chủ.
      if (!isValidInterimBalance(data)) {
        return null;
      }
      return data;
    } catch (error) {
      throw toStayApiError(error, 'Không thể tải số dư tạm tính.');
    }
  },

  checkOut: async (
    reservationId: string,
    payload: CheckOutPayload,
    idempotencyKey: string
  ): Promise<CheckOutResult> => {
    if (isMock) {
      return mockHandlers.checkOut(reservationId, payload, idempotencyKey);
    }
    const body =
      typeof payload.paymentAmount === 'number'
        ? { paymentAmount: payload.paymentAmount }
        : {};
    try {
      const res = await axiosClient.post<CheckOutResult>(
        `/reservations/${reservationId}/check-out`,
        body,
        { headers: getIdempotencyHeaders(idempotencyKey) }
      );
      return res.data;
    } catch (error) {
      throw toStayApiError(error, 'Lỗi khi trả phòng.');
    }
  },
};
