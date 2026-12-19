package com.team12.hms.web.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public class SystemConfigDtos {
    public record SystemConfigDto(
            int id,
            BigDecimal depositRatePercent,
            BigDecimal serviceFeeRatePercent,
            BigDecimal vatRatePercent,
            Instant updatedAt
    ) {}

    public record UpdateSystemConfigRequest(
            BigDecimal depositRatePercent,
            BigDecimal serviceFeeRatePercent,
            BigDecimal vatRatePercent
    ) {}

    public record HolidayDto(
            String monthDay,
            String name
    ) {}

    public record HolidayRequest(
            String monthDay,
            String name
    ) {}

    public record ServiceCatalogItemDto(
            String code,
            String name,
            String category,
            BigDecimal unitPrice,
            boolean active
    ) {}

    public record CreateServiceCatalogRequest(
            String code,
            String name,
            String category,
            BigDecimal unitPrice,
            Boolean active
    ) {}

    public record UpdateServiceCatalogRequest(
            String name,
            String category,
            BigDecimal unitPrice,
            Boolean active
    ) {}

    public record VoucherDto(
            String code,
            String type,
            BigDecimal value,
            BigDecimal maxDiscount,
            int minNights,
            LocalDate validFrom,
            LocalDate validTo
    ) {}

    public record CreateVoucherRequest(
            String code,
            String type,
            BigDecimal value,
            BigDecimal maxDiscount,
            BigDecimal minNights,
            LocalDate validFrom,
            LocalDate validTo
    ) {}

    public record UpdateVoucherRequest(
            String code,
            String type,
            BigDecimal value,
            BigDecimal maxDiscount,
            BigDecimal minNights,
            LocalDate validFrom,
            LocalDate validTo
    ) {}

    public record RevenueReportDto(
            BigDecimal totalRevenue,
            BigDecimal totalRefunds,
            BigDecimal totalForfeitedDeposits,
            double occupancyRate
    ) {}
}
