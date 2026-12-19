package com.team12.hms.web.controller;

import com.hms.domain.model.Voucher;
import com.team12.hms.application.port.in.VoucherUseCase;
import com.team12.hms.web.dto.SystemConfigDtos;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/vouchers")
public class VoucherController {

    private final VoucherUseCase voucherUseCase;

    public VoucherController(VoucherUseCase voucherUseCase) {
        this.voucherUseCase = voucherUseCase;
    }

    @GetMapping
    public ResponseEntity<List<SystemConfigDtos.VoucherDto>> listVouchers() {
        List<SystemConfigDtos.VoucherDto> list = voucherUseCase.listVouchers().stream()
                .map(VoucherController::toDto)
                .toList();
        return ResponseEntity.ok(list);
    }

    @GetMapping("/{code}")
    public ResponseEntity<SystemConfigDtos.VoucherDto> getVoucher(@PathVariable String code) {
        return ResponseEntity.ok(toDto(voucherUseCase.getVoucher(code)));
    }

    @PostMapping
    public ResponseEntity<SystemConfigDtos.VoucherDto> createVoucher(
            @RequestBody SystemConfigDtos.CreateVoucherRequest req) {
        Voucher created = voucherUseCase.createVoucher(
                req.code(),
                req.type(),
                req.value(),
                req.maxDiscount(),
                req.minNights(),
                req.validFrom(),
                req.validTo()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(created));
    }

    @PutMapping("/{code}")
    public ResponseEntity<SystemConfigDtos.VoucherDto> updateVoucher(
            @PathVariable String code,
            @RequestBody SystemConfigDtos.UpdateVoucherRequest req) {
        Voucher updated = voucherUseCase.updateVoucher(
                code,
                req.code(),
                req.type(),
                req.value(),
                req.maxDiscount(),
                req.minNights(),
                req.validFrom(),
                req.validTo()
        );
        return ResponseEntity.ok(toDto(updated));
    }

    private static SystemConfigDtos.VoucherDto toDto(Voucher v) {
        return new SystemConfigDtos.VoucherDto(
                v.getCode(),
                v.getType().name(),
                v.getValue(),
                v.getMaxDiscount(),
                v.getMinNights(),
                v.getValidFrom(),
                v.getValidTo()
        );
    }
}
