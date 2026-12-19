package com.team12.hms.application.service;

import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidConfigException;
import com.hms.domain.model.Voucher;
import com.hms.domain.model.VoucherType;
import com.team12.hms.application.port.in.VoucherUseCase;
import com.team12.hms.application.port.out.VoucherPort;
import jakarta.persistence.EntityExistsException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

@Service
public class VoucherAppService implements VoucherUseCase {

    private final VoucherPort voucherPort;

    public VoucherAppService(VoucherPort voucherPort) {
        this.voucherPort = voucherPort;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Voucher> listVouchers() {
        return voucherPort.findAllOrdered();
    }

    @Override
    @Transactional(readOnly = true)
    public Voucher getVoucher(String code) {
        return voucherPort.findByCode(code)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy voucher: " + code));
    }

    @Override
    @Transactional
    public Voucher createVoucher(String code, String type, BigDecimal value, BigDecimal maxDiscount,
                                 BigDecimal minNights, LocalDate validFrom, LocalDate validTo) {
        Voucher voucher = buildAndValidate(code, type, value, maxDiscount, minNights, validFrom, validTo);

        if (voucherPort.existsByCode(voucher.getCode())) {
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Mã voucher đã tồn tại: " + voucher.getCode());
        }

        try {
            return voucherPort.create(voucher);
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateKey(ex)) {
                throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Mã voucher đã tồn tại: " + voucher.getCode());
            }
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Giá trị voucher vượt giới hạn lưu trữ cho phép");
        }
    }

    @Override
    @Transactional
    public Voucher updateVoucher(String pathCode, String bodyCode, String type, BigDecimal value, BigDecimal maxDiscount,
                                 BigDecimal minNights, LocalDate validFrom, LocalDate validTo) {
        if (bodyCode != null && !bodyCode.trim().equals(pathCode)) {
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Mã voucher trong body không khớp với đường dẫn");
        }
        if (!voucherPort.existsByCode(pathCode)) {
            throw new EntityNotFoundException("Không tìm thấy voucher: " + pathCode);
        }

        Voucher updated = buildAndValidate(pathCode, type, value, maxDiscount, minNights, validFrom, validTo);
        try {
            return voucherPort.update(updated);
        } catch (DataIntegrityViolationException ex) {
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Giá trị voucher vượt giới hạn lưu trữ cho phép");
        }
    }

    private static Voucher buildAndValidate(String code, String type, BigDecimal value, BigDecimal maxDiscount,
                                            BigDecimal minNights, LocalDate validFrom, LocalDate validTo) {
        VoucherType voucherType = parseVoucherType(type);
        if (value == null) {
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Giá trị voucher không được để trống");
        }
        if (validFrom == null || validTo == null) {
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Thời hạn hiệu lực voucher không được để trống");
        }
        return Voucher.create(code, voucherType, value, maxDiscount, toWholeNights(minNights), validFrom, validTo);
    }

    /**
     * Nhận minNights dạng số để không bị Jackson cắt phần lẻ (1.9 thành 1). Chỉ kiểm kiểu số nguyên và
     * giới hạn cột SMALLINT; điều kiện minNights >= 1 của BR-44 vẫn do Voucher.create kiểm.
     */
    private static int toWholeNights(BigDecimal minNights) {
        if (minNights == null) {
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Số đêm tối thiểu minNights không được để trống");
        }
        if (minNights.signum() != 0 && minNights.stripTrailingZeros().scale() > 0) {
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Số đêm tối thiểu minNights phải là số nguyên");
        }
        if (minNights.compareTo(BigDecimal.valueOf(Short.MAX_VALUE)) > 0
                || minNights.compareTo(BigDecimal.valueOf(Short.MIN_VALUE)) < 0) {
            throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Số đêm tối thiểu minNights không hợp lệ");
        }
        return minNights.intValueExact();
    }

    private static VoucherType parseVoucherType(String type) {
        if ("PERCENT".equals(type)) {
            return VoucherType.PERCENT;
        }
        if ("FIXED".equals(type)) {
            return VoucherType.FIXED;
        }
        throw new InvalidConfigException(ErrorCode.INVALID_CONFIG, "Loại voucher phải là PERCENT hoặc FIXED");
    }

    private static boolean isDuplicateKey(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof EntityExistsException) {
                return true;
            }
            if (current instanceof ConstraintViolationException cve && "23505".equals(cve.getSQLState())) {
                return true;
            }
            if (current instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
