package com.team12.hms.web.controller;

import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Pool Hikari 2 kết nối, connection-timeout 3 giây (xem {@link SmallPoolReservationIntegrationBase}). */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_small_pool_2",
        "spring.datasource.hikari.maximum-pool-size=2",
        "spring.datasource.hikari.minimum-idle=2",
        "spring.datasource.hikari.connection-timeout=3000"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SmallPool2ReservationIntegrationTest extends SmallPoolReservationIntegrationBase {
    @Override int poolSize() { return 2; }
}
