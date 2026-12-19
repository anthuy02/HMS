package com.team12.hms.application.port.in;

import com.hms.domain.model.Voucher;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public interface VoucherUseCase {
    List<Voucher> listVouchers();
    Voucher getVoucher(String code);
    Voucher createVoucher(String code, String type, BigDecimal value, BigDecimal maxDiscount,
                          BigDecimal minNights, LocalDate validFrom, LocalDate validTo);
    Voucher updateVoucher(String pathCode, String bodyCode, String type, BigDecimal value, BigDecimal maxDiscount,
                          BigDecimal minNights, LocalDate validFrom, LocalDate validTo);
}
