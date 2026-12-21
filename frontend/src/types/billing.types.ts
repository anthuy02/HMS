export type PaymentStatus = 'UNPAID' | 'PARTIALLY_PAID' | 'PAID' | 'REFUNDED';
export type PaymentMethod = 'CASH' | 'CREDIT_CARD' | 'BANK_TRANSFER';
export type ServiceChargeType = 'MINIBAR' | 'LAUNDRY' | 'DAMAGE';

export interface InvoiceItem {
  id: string;
  description: string;
  quantity: number;
  unitPrice: number;
  total: number;
  type: 'ROOM' | 'SERVICE' | 'SURCHARGE';
  serviceType?: ServiceChargeType;
  damageNote?: string;
}

export interface PaymentRecord {
  id: string;
  type: 'DEPOSIT_CHARGE' | 'DEPOSIT_REFUND' | 'CHECKOUT_CHARGE' | 'CHECKOUT_REFUND';
  amount: number;
  method: PaymentMethod;
  transactionDate: string;
  idempotencyKey: string;
  note?: string;
  status: 'SUCCEEDED' | 'FAILED';
}

export interface InvoiceBreakdown {
  roomCharge: number;
  holidaySurcharge: number;
  earlyCheckInSurcharge: number;
  lateCheckOutSurcharge: number;
  extraAdultSurcharge: number;
  extraChildSurcharge: number;
  discount: number;
  serviceFeeBase: number;
  serviceFee: number;
  extraServicesTotal: number;
  taxableAmount: number;
  vatAmount: number;
  totalAmount: number;
  depositPaid: number;
  amountDue: number; // positive = customer owes; zero = balanced; negative = refund due to customer (BR-84)
}

export interface InterimBalance extends InvoiceBreakdown {
  reservationId: string;
  asOf: string;
}

export interface Invoice extends InvoiceBreakdown {
  id: string;
  invoiceNumber: string;
  reservationId: string;
  reservationCode: string;
  roomNumber: string;
  guestName: string;
  status: 'ISSUED' | 'DRAFT';
  issuedAt: string;

  // Optional fields used only by legacy mock helpers
  bookingType?: 'NIGHTLY' | 'HOURLY';
  checkInDate?: string;
  checkOutDate?: string;
  items?: InvoiceItem[];
  payments?: PaymentRecord[];
  createdAt?: string;
}
