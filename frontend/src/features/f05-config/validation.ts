import type {
  HolidayRequest,
  ServiceCatalogItem,
  UpdateConfigRequest,
  VoucherRequest,
} from '../../types/systemConfig.types';

export type ConfigField = 'depositRatePercent' | 'serviceFeeRatePercent' | 'vatRatePercent';
export type HolidayField = 'monthDay' | 'name';
export type CatalogField = 'code' | 'name' | 'category' | 'unitPrice';
export type VoucherField = 'code' | 'type' | 'value' | 'maxDiscount' | 'minNights' | 'validFrom' | 'validTo';

export interface ValidationResult<TField extends string, TBody> {
  fieldErrors: Partial<Record<TField, string>>;
  body?: TBody;
}

const DECIMAL_RATE_RE = /^\d{1,3}(\.\d{1,2})?$/;
const TOO_MANY_DECIMALS_RE = /^\d+\.\d{3,}$/;
const MONTH_DAY_RE = /^\d{2}-\d{2}$/;
const CATALOG_CODE_RE = /^[A-Za-z0-9]{2,10}$/;
const VOUCHER_CODE_RE = /^[A-Z0-9]{1,30}$/;
const INTEGER_RE = /^\d+$/;
const ISO_DATE_RE = /^\d{4}-\d{2}-\d{2}$/;

const MAX_CATALOG_PRICE = 5_000_000;
const MAX_FIXED_VOUCHER_VALUE = 100_000_000;
const MAX_VOUCHER_DISCOUNT_CAP = 1_000_000_000_000_000; // 10^15
const MAX_VOUCHER_MIN_NIGHTS = 32_767;

const DAYS_IN_MONTH: Record<number, number> = {
  1: 31,
  2: 28,
  3: 31,
  4: 30,
  5: 31,
  6: 30,
  7: 31,
  8: 31,
  9: 30,
  10: 31,
  11: 30,
  12: 31,
};

function parseDecimalRate(
  raw: string,
  label: string,
  min: number,
  minInclusive: boolean,
  max: number,
): { value?: number; error?: string } {
  const trimmed = raw.trim();
  if (!trimmed) {
    return { error: `Vui lòng nhập ${label}.` };
  }
  const normalized = trimmed.replace(',', '.');
  if (TOO_MANY_DECIMALS_RE.test(normalized)) {
    return { error: `${label} tối đa 2 chữ số thập phân.` };
  }
  if (!DECIMAL_RATE_RE.test(normalized)) {
    return { error: `${label} phải là số hợp lệ (tối đa 2 chữ số thập phân).` };
  }
  const num = Number(normalized);
  const belowMin = minInclusive ? num < min : num <= min;
  if (belowMin || num > max) {
    const minText = minInclusive ? `từ ${min}%` : `lớn hơn ${min}%`;
    return { error: `${label} phải ${minText} đến ${max}%.` };
  }
  return { value: num };
}

export interface ConfigFormInput {
  depositRatePercent: string;
  serviceFeeRatePercent: string;
  vatRatePercent: string;
}

export function validateConfigForm(
  input: ConfigFormInput,
): ValidationResult<ConfigField, Required<{ [K in keyof UpdateConfigRequest]: number }>> {
  const fieldErrors: Partial<Record<ConfigField, string>> = {};

  const deposit = parseDecimalRate(input.depositRatePercent, 'Tỷ lệ cọc', 0, false, 100);
  if (deposit.error) fieldErrors.depositRatePercent = deposit.error;

  const serviceFee = parseDecimalRate(input.serviceFeeRatePercent, 'Phí dịch vụ', 0, true, 20);
  if (serviceFee.error) fieldErrors.serviceFeeRatePercent = serviceFee.error;

  const vat = parseDecimalRate(input.vatRatePercent, 'Thuế VAT', 0, true, 20);
  if (vat.error) fieldErrors.vatRatePercent = vat.error;

  if (Object.keys(fieldErrors).length > 0) {
    return { fieldErrors };
  }

  return {
    fieldErrors,
    body: {
      depositRatePercent: deposit.value!,
      serviceFeeRatePercent: serviceFee.value!,
      vatRatePercent: vat.value!,
    },
  };
}

export interface HolidayFormInput {
  monthDay: string;
  name: string;
}

export function validateHolidayForm(input: HolidayFormInput): ValidationResult<HolidayField, HolidayRequest> {
  const fieldErrors: Partial<Record<HolidayField, string>> = {};

  const monthDay = input.monthDay.trim();
  if (!monthDay) {
    fieldErrors.monthDay = 'Vui lòng nhập ngày lễ (MM-dd).';
  } else if (!MONTH_DAY_RE.test(monthDay)) {
    fieldErrors.monthDay = 'Ngày lễ phải theo định dạng MM-dd (ví dụ: 09-02).';
  } else if (monthDay === '02-29') {
    fieldErrors.monthDay = 'Không hỗ trợ ngày 02-29 làm ngày lễ hằng năm (BR-89).';
  } else {
    const month = Number(monthDay.slice(0, 2));
    const day = Number(monthDay.slice(3, 5));
    const maxDay = DAYS_IN_MONTH[month];
    if (!maxDay) {
      fieldErrors.monthDay = 'Tháng phải từ 01 đến 12.';
    } else if (day < 1 || day > maxDay) {
      fieldErrors.monthDay = `Ngày không hợp lệ trong tháng ${monthDay.slice(0, 2)}.`;
    }
  }

  const name = input.name.trim();
  if (!name) {
    fieldErrors.name = 'Vui lòng nhập tên ngày lễ.';
  } else if (name.length > 100) {
    fieldErrors.name = 'Tên ngày lễ tối đa 100 ký tự.';
  }

  if (Object.keys(fieldErrors).length > 0) {
    return { fieldErrors };
  }

  return {
    fieldErrors,
    body: { monthDay, name },
  };
}

export interface CatalogFormInput {
  code: string;
  name: string;
  category: string;
  unitPrice: string;
  active: boolean;
}

export function validateCatalogForm(
  input: CatalogFormInput,
  isEdit: boolean,
): ValidationResult<CatalogField, ServiceCatalogItem> {
  const fieldErrors: Partial<Record<CatalogField, string>> = {};

  const code = input.code.trim();
  if (!isEdit) {
    if (!code) {
      fieldErrors.code = 'Vui lòng nhập mã dịch vụ.';
    } else if (!CATALOG_CODE_RE.test(code)) {
      fieldErrors.code = 'Mã dịch vụ phải gồm 2–10 ký tự chữ và số.';
    }
  }

  const name = input.name.trim();
  if (!name) {
    fieldErrors.name = 'Vui lòng nhập tên dịch vụ.';
  } else if (name.length > 100) {
    fieldErrors.name = 'Tên dịch vụ tối đa 100 ký tự.';
  }

  if (!isEdit && input.category !== 'MINIBAR' && input.category !== 'LAUNDRY') {
    fieldErrors.category = 'Loại dịch vụ phải là Minibar hoặc Giặt ủi.';
  }

  const rawPrice = input.unitPrice.trim();
  let unitPrice = 0;
  if (!rawPrice) {
    fieldErrors.unitPrice = 'Vui lòng nhập đơn giá.';
  } else if (!INTEGER_RE.test(rawPrice)) {
    fieldErrors.unitPrice = 'Đơn giá phải là số nguyên dương (VNĐ).';
  } else {
    unitPrice = Number(rawPrice);
    if (!Number.isSafeInteger(unitPrice) || unitPrice < 1 || unitPrice > MAX_CATALOG_PRICE) {
      fieldErrors.unitPrice = 'Đơn giá phải là số nguyên từ 1 đến 5.000.000đ.';
    }
  }

  if (Object.keys(fieldErrors).length > 0) {
    return { fieldErrors };
  }

  return {
    fieldErrors,
    body: {
      code,
      name,
      category: input.category === 'LAUNDRY' ? 'LAUNDRY' : 'MINIBAR',
      unitPrice,
      active: input.active,
    },
  };
}

function isValidIsoDate(value: string): boolean {
  if (!ISO_DATE_RE.test(value)) return false;
  const year = Number(value.slice(0, 4));
  const month = Number(value.slice(5, 7));
  const day = Number(value.slice(8, 10));
  if (month < 1 || month > 12) return false;
  const isLeap = (year % 4 === 0 && year % 100 !== 0) || year % 400 === 0;
  const maxDay = month === 2 && isLeap ? 29 : DAYS_IN_MONTH[month];
  return day >= 1 && day <= maxDay;
}

export interface VoucherFormInput {
  code: string;
  type: string;
  value: string;
  maxDiscount: string;
  minNights: string;
  validFrom: string;
  validTo: string;
}

export function validateVoucherForm(
  input: VoucherFormInput,
  isEdit: boolean,
): ValidationResult<VoucherField, VoucherRequest> {
  const fieldErrors: Partial<Record<VoucherField, string>> = {};

  const code = input.code.trim();
  if (!isEdit) {
    if (!code) {
      fieldErrors.code = 'Vui lòng nhập mã voucher.';
    } else if (!VOUCHER_CODE_RE.test(code)) {
      fieldErrors.code = 'Mã voucher gồm 1–30 ký tự, chỉ chữ IN HOA và số (không khoảng trắng).';
    }
  }

  const type = input.type === 'FIXED' ? 'FIXED' : input.type === 'PERCENT' ? 'PERCENT' : null;
  if (!type) {
    fieldErrors.type = 'Loại voucher không hợp lệ.';
  }

  const rawValue = input.value.trim();
  let parsedValue = 0;
  if (type === 'PERCENT') {
    const res = parseDecimalRate(rawValue, 'Giá trị giảm', 0, false, 100);
    if (res.error) {
      fieldErrors.value = res.error;
    } else {
      parsedValue = res.value!;
    }
  } else if (type === 'FIXED') {
    if (!rawValue) {
      fieldErrors.value = 'Vui lòng nhập số tiền giảm.';
    } else if (!INTEGER_RE.test(rawValue)) {
      fieldErrors.value = 'Số tiền giảm phải là số nguyên dương.';
    } else {
      parsedValue = Number(rawValue);
      if (!Number.isSafeInteger(parsedValue) || parsedValue <= 0 || parsedValue >= MAX_FIXED_VOUCHER_VALUE) {
        fieldErrors.value = 'Số tiền giảm phải lớn hơn 0 và nhỏ hơn 100.000.000đ.';
      }
    }
  }

  let parsedMaxDiscount: number | null = null;
  if (type === 'PERCENT') {
    const rawMax = input.maxDiscount.trim();
    if (rawMax) {
      if (!INTEGER_RE.test(rawMax)) {
        fieldErrors.maxDiscount = 'Trần giảm phải là số nguyên dương.';
      } else {
        const cap = Number(rawMax);
        if (!Number.isSafeInteger(cap) || cap <= 0 || cap >= MAX_VOUCHER_DISCOUNT_CAP) {
          fieldErrors.maxDiscount = 'Trần giảm phải lớn hơn 0 và nhỏ hơn 10^15.';
        } else {
          parsedMaxDiscount = cap;
        }
      }
    }
  }

  const rawMinNights = input.minNights.trim();
  let parsedMinNights = 1;
  if (!rawMinNights) {
    fieldErrors.minNights = 'Vui lòng nhập số đêm tối thiểu.';
  } else if (!INTEGER_RE.test(rawMinNights)) {
    fieldErrors.minNights = 'Số đêm tối thiểu phải là số nguyên từ 1 đến 32.767.';
  } else {
    parsedMinNights = Number(rawMinNights);
    if (!Number.isSafeInteger(parsedMinNights) || parsedMinNights < 1 || parsedMinNights > MAX_VOUCHER_MIN_NIGHTS) {
      fieldErrors.minNights = 'Số đêm tối thiểu phải là số nguyên từ 1 đến 32.767.';
    }
  }

  const validFrom = input.validFrom.trim();
  const validTo = input.validTo.trim();
  const fromValid = isValidIsoDate(validFrom);
  const toValid = isValidIsoDate(validTo);

  if (!validFrom) {
    fieldErrors.validFrom = 'Vui lòng chọn ngày bắt đầu hiệu lực.';
  } else if (!fromValid) {
    fieldErrors.validFrom = 'Ngày bắt đầu không hợp lệ (YYYY-MM-DD).';
  }

  if (!validTo) {
    fieldErrors.validTo = 'Vui lòng chọn ngày kết thúc hiệu lực.';
  } else if (!toValid) {
    fieldErrors.validTo = 'Ngày kết thúc không hợp lệ (YYYY-MM-DD).';
  }

  if (fromValid && toValid && validFrom > validTo) {
    fieldErrors.validTo = 'Ngày kết thúc phải lớn hơn hoặc bằng ngày bắt đầu.';
  }

  if (Object.keys(fieldErrors).length > 0 || !type) {
    return { fieldErrors };
  }

  return {
    fieldErrors,
    body: {
      code,
      type,
      value: parsedValue,
      maxDiscount: type === 'FIXED' ? null : parsedMaxDiscount,
      minNights: parsedMinNights,
      validFrom,
      validTo,
    },
  };
}
