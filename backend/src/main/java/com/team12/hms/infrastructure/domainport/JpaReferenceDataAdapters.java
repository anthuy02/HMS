package com.team12.hms.infrastructure.domainport;

import com.hms.domain.model.Holiday;
import com.hms.domain.model.SystemConfig;
import com.hms.domain.model.Voucher;
import com.hms.domain.model.VoucherType;
import com.hms.domain.port.HolidayRepository;
import com.hms.domain.port.SystemConfigRepository;
import com.hms.domain.port.VoucherRepository;
import com.team12.hms.infrastructure.persistence.entity.SystemConfigEntity;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/** Adapter đọc dữ liệu tham chiếu: ngày lễ, cấu hình hệ thống, voucher (BR-20, BR-33, BR-40, BR-55). */
public final class JpaReferenceDataAdapters {
    private JpaReferenceDataAdapters() {}

    @Component
    public static class Holidays implements HolidayRepository {
        private final com.team12.hms.infrastructure.persistence.repository.HolidayRepository jpa;

        public Holidays(com.team12.hms.infrastructure.persistence.repository.HolidayRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public List<Holiday> findAll() {
            return jpa.findAll().stream()
                    .map(e -> Holiday.of(Integer.parseInt(e.getMonthDay().substring(0, 2)),
                            Integer.parseInt(e.getMonthDay().substring(3, 5)), e.getHolidayName()))
                    .toList();
        }
    }

    @Component
    public static class Configs implements SystemConfigRepository {
        private final com.team12.hms.infrastructure.persistence.repository.SystemConfigRepository jpa;

        public Configs(com.team12.hms.infrastructure.persistence.repository.SystemConfigRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public SystemConfig get() {
            SystemConfigEntity e = jpa.findById(SystemConfigEntity.SINGLETON_ID)
                    .orElseThrow(() -> new com.hms.domain.exception.InvalidConfigException(
                            com.hms.domain.exception.ErrorCode.INVALID_CONFIG, "Thiếu cấu hình hệ thống (system_config)"));
            return SystemConfig.create(e.getDepositRatePercent(), e.getServiceFeeRatePercent(),
                    e.getVatRatePercent(), e.getUpdatedAt());
        }
    }

    @Component
    public static class Vouchers implements VoucherRepository {
        private final com.team12.hms.infrastructure.persistence.repository.VoucherRepository jpa;

        public Vouchers(com.team12.hms.infrastructure.persistence.repository.VoucherRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public Optional<Voucher> findByCode(String code) {
            return jpa.findById(code).map(e -> Voucher.create(e.getCode(), VoucherType.valueOf(e.getType()),
                    e.getValue(), e.getMaxDiscount(), e.getMinNights(), e.getValidFrom(), e.getValidTo()));
        }
    }
}
