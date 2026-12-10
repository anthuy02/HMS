package com.team12.hms.infrastructure.persistence;

import com.team12.hms.infrastructure.persistence.entity.SystemConfigEntity;
import com.team12.hms.infrastructure.persistence.repository.HolidayRepository;
import com.team12.hms.infrastructure.persistence.repository.ReservationRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import com.team12.hms.infrastructure.persistence.repository.ServiceCatalogItemRepository;
import com.team12.hms.infrastructure.persistence.repository.SystemConfigRepository;
import com.team12.hms.infrastructure.persistence.repository.UserRepository;
import com.team12.hms.infrastructure.persistence.repository.VoucherRepository;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Table;
import jakarta.persistence.metamodel.EntityType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaMappingValidationTest extends AbstractPersistenceIntegrationTest {

    private static final Set<String> EXPECTED_V1_TABLES = Set.of(
            "users",
            "auth_tokens",
            "room_types",
            "rooms",
            "reservations",
            "reservation_holiday_nights",
            "vouchers",
            "system_config",
            "holidays",
            "service_catalog_items",
            "service_charge_lines",
            "cleaning_tasks",
            "invoices",
            "payment_transactions",
            "idempotency_records"
    );

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoomTypeRepository roomTypeRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private VoucherRepository voucherRepository;

    @Autowired
    private HolidayRepository holidayRepository;

    @Autowired
    private ServiceCatalogItemRepository serviceCatalogItemRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private SystemConfigRepository systemConfigRepository;

    @Test
    void t1_contextStartsWithValidateAndMetamodelMapsAll15V1Tables() {
        Set<EntityType<?>> entities = entityManagerFactory.getMetamodel().getEntities();
        assertThat(entities).hasSize(15);

        Set<String> mappedTables = entities.stream()
                .map(entityType -> {
                    Table tableAnnotation = entityType.getJavaType().getAnnotation(Table.class);
                    assertThat(tableAnnotation)
                            .as("Entity %s must declare @Table", entityType.getJavaType().getSimpleName())
                            .isNotNull();
                    return tableAnnotation.name();
                })
                .collect(Collectors.toSet());

        assertThat(mappedTables).containsExactlyInAnyOrderElementsOf(EXPECTED_V1_TABLES);
    }

    @Test
    @Transactional(readOnly = true)
    void t2_seedV2CountsAndSystemConfigMatchMigration() {
        assertThat(userRepository.count()).isEqualTo(5L);
        assertThat(roomTypeRepository.count()).isEqualTo(3L);
        assertThat(roomRepository.count()).isEqualTo(6L);
        assertThat(voucherRepository.count()).isEqualTo(2L);
        assertThat(holidayRepository.count()).isEqualTo(4L);
        assertThat(serviceCatalogItemRepository.count()).isEqualTo(6L);
        assertThat(reservationRepository.count()).isEqualTo(0L);

        List<SystemConfigEntity> configs = systemConfigRepository.findAll();
        assertThat(configs).hasSize(1);
        SystemConfigEntity config = configs.get(0);
        assertThat(config.getId()).isEqualTo((short) 1);
        assertThat(config.getDepositRatePercent()).isEqualTo(new BigDecimal("30.00"));
        assertThat(config.getServiceFeeRatePercent()).isEqualTo(new BigDecimal("5.00"));
        assertThat(config.getVatRatePercent()).isEqualTo(new BigDecimal("10.00"));
        assertThat(config.getUpdatedAt()).isNotNull();
    }
}
