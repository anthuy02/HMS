package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hms.domain.common.ClockProvider;
import com.hms.domain.port.GatewayResult;
import com.hms.domain.port.PaymentGateway;
import com.team12.hms.infrastructure.domainport.JpaInvoiceRepositoryAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_checkout_be10",
        "spring.datasource.hikari.maximum-pool-size=2",
        "spring.datasource.hikari.connection-timeout=5000"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CheckOutApiIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @MockBean ClockProvider clock;
    @MockBean PaymentGateway gateway;
    @SpyBean JpaInvoiceRepositoryAdapter invoices;

    private String receptionist;
    private UUID receptionistId;
    private UUID standard;

    @BeforeEach
    void setUp() throws Exception {
        when(clock.now()).thenReturn(Instant.parse("2026-12-20T03:00:00Z"));
        when(clock.getBusinessZone()).thenReturn(ZoneId.of("Asia/Ho_Chi_Minh"));
        when(clock.today()).thenReturn(LocalDate.of(2026, 12, 20));
        when(gateway.charge(anyString(), any())).thenAnswer(inv ->
                new GatewayResult(true, inv.getArgument(0), null));
        when(gateway.refund(anyString(), any())).thenAnswer(inv ->
                new GatewayResult(true, inv.getArgument(0), null));
        receptionist = login("letan01");
        receptionistId = jdbc.queryForObject("select user_id from users where username='letan01'", UUID.class);
        standard = jdbc.queryForObject("select room_type_id from room_types where room_type_name='STANDARD'", UUID.class);
    }

    @Test
    void checkoutCreatesInvoicePaymentAndCleaningTaskAndReplays() throws Exception {
        UUID room = room();
        UUID reservation = reservation(room, 180000);
        String key = UUID.randomUUID().toString();
        String first = mvc.perform(checkout(reservation, key, 513000)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CHECKED_OUT"))
                .andExpect(jsonPath("$.roomStatus").value("CLEANING"))
                .andReturn().getResponse().getContentAsString();
        UUID invoice = UUID.fromString(json.readTree(first).get("invoiceId").asText());
        String replay = mvc.perform(checkout(reservation, key, 513000)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(replay)).isEqualTo(json.readTree(first));
        mvc.perform(checkout(reservation, key, 513001)).andExpect(status().isUnprocessableEntity());
        mvc.perform(checkout(reservation, UUID.randomUUID().toString(), 513000)).andExpect(status().isConflict());
        mvc.perform(get("/invoices/{id}", invoice).header("Authorization", receptionist))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invoiceNumber").value("INV-" + invoice.toString().toUpperCase()))
                .andExpect(jsonPath("$.reservationCode").isNotEmpty());
        String list = mvc.perform(get("/invoices").header("Authorization", receptionist))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var listed = json.readTree(list).findValuesAsText("invoiceNumber");
        assertThat(listed).contains("INV-" + invoice.toString().toUpperCase());
        assertThat(count("select count(*) from invoices where reservation_id=?", reservation)).isEqualTo(1);
        assertThat(count("select count(*) from cleaning_tasks where reservation_id=? and status='PENDING'", reservation)).isEqualTo(1);
        assertThat(count("select count(*) from payment_transactions where reservation_id=? and type='CHECKOUT_CHARGE' and status='SUCCEEDED' and invoice_id is not null", reservation)).isEqualTo(1);
        verify(gateway, times(1)).charge(anyString(), any());
    }

    @Test
    void gatewayFailureLeavesStayUnchangedAndRetryCanComplete() throws Exception {
        UUID room = room();
        UUID reservation = reservation(room, 180000);
        String key = UUID.randomUUID().toString();
        when(gateway.charge(anyString(), any())).thenAnswer(inv ->
                new GatewayResult(false, inv.getArgument(0), "DECLINED"))
                .thenAnswer(inv -> new GatewayResult(true, inv.getArgument(0), null));
        mvc.perform(checkout(reservation, key, 513000)).andExpect(status().isBadGateway());
        assertThat(jdbc.queryForObject("select status from reservations where reservation_id=?", String.class, reservation)).isEqualTo("CHECKED_IN");
        assertThat(jdbc.queryForObject("select status from rooms where room_id=?", String.class, room)).isEqualTo("OCCUPIED");
        assertThat(count("select count(*) from invoices where reservation_id=?", reservation)).isZero();
        mvc.perform(post("/reservations/{id}/services", reservation).header("Authorization", receptionist)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"MB01\",\"quantity\":1}"))
                .andExpect(status().isConflict());
        mvc.perform(checkout(reservation, key, 513000)).andExpect(status().isOk());
        verify(gateway, times(2)).charge(anyString(), any());
    }

    @Test
    void zeroBalanceSkipsGatewayAndNegativeBalanceRefunds() throws Exception {
        UUID zero = reservation(room(), 693000);
        mvc.perform(post("/reservations/{id}/check-out", zero)
                        .header("Authorization", receptionist).header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amountDue").value(0));
        assertThat(count("select count(*) from payment_transactions where reservation_id=? and type like 'CHECKOUT%'", zero)).isZero();

        UUID refund = reservation(room(), 800000);
        mvc.perform(checkout(refund, UUID.randomUUID().toString(), -107000)).andExpect(status().isOk())
                .andExpect(jsonPath("$.amountDue").value(-107000));
        assertThat(count("select count(*) from payment_transactions where reservation_id=? and type='CHECKOUT_REFUND' and status='SUCCEEDED'", refund)).isEqualTo(1);
        verify(gateway, never()).charge(anyString(), any());
        verify(gateway, times(1)).refund(anyString(), any());
    }

    @Test
    void rejectsMissingOrIncorrectAmountWithoutChangingStay() throws Exception {
        UUID reservation = reservation(room(), 180000);
        mvc.perform(post("/reservations/{id}/check-out", reservation)
                        .header("Authorization", receptionist).header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(checkout(reservation, UUID.randomUUID().toString(), 1))
                .andExpect(status().isUnprocessableEntity());
        assertThat(count("select count(*) from invoices where reservation_id=?", reservation)).isZero();
        assertThat(jdbc.queryForObject("select status from reservations where reservation_id=?", String.class, reservation))
                .isEqualTo("CHECKED_IN");
        verify(gateway, never()).charge(anyString(), any());
    }

    @Test
    void rejectsUnexpectedRoomStateBeforeCallingGateway() throws Exception {
        UUID room = room();
        UUID reservation = reservation(room, 180000);
        jdbc.update("update rooms set status='AVAILABLE' where room_id=?", room);
        mvc.perform(checkout(reservation, UUID.randomUUID().toString(), 513000))
                .andExpect(status().isConflict());
        assertThat(count("select count(*) from invoices where reservation_id=?", reservation)).isZero();
        assertThat(count("select count(*) from payment_transactions where reservation_id=? and type like 'CHECKOUT%'", reservation)).isZero();
        verify(gateway, never()).charge(anyString(), any());
    }

    @Test
    void validatesKeyAndOnlyAllowsReceptionOrManagement() throws Exception {
        UUID reservation = reservation(room(), 180000);
        mvc.perform(post("/reservations/{id}/check-out", reservation))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/reservations/{id}/check-out", reservation).header("Authorization", receptionist)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"paymentAmount\":513000}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
        for (String username : List.of("donphong01", "admin01")) {
            mvc.perform(post("/reservations/{id}/check-out", reservation)
                            .header("Authorization", login(username))
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"paymentAmount\":513000}"))
                    .andExpect(status().isForbidden());
        }
        assertThat(count("select count(*) from invoices where reservation_id=?", reservation)).isZero();
    }

    @Test
    void concurrentCheckoutsCreateOneInvoiceAndOnePayment() throws Exception {
        UUID reservation = reservation(room(), 180000);
        var executor = Executors.newFixedThreadPool(2);
        var barrier = new CyclicBarrier(2);
        try {
            var first = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return mvc.perform(checkout(reservation, UUID.randomUUID().toString(), 513000))
                        .andReturn().getResponse().getStatus();
            });
            var second = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return mvc.perform(checkout(reservation, UUID.randomUUID().toString(), 513000))
                        .andReturn().getResponse().getStatus();
            });
            assertThat(List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
            assertThat(count("select count(*) from invoices where reservation_id=?", reservation)).isEqualTo(1);
            assertThat(count("select count(*) from payment_transactions where reservation_id=? and type='CHECKOUT_CHARGE' and status='SUCCEEDED'", reservation)).isEqualTo(1);
            assertThat(count("select count(*) from cleaning_tasks where reservation_id=?", reservation)).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void failedInvoiceSaveKeepsPaymentAndRetryDoesNotChargeAgain() throws Exception {
        UUID reservation = reservation(room(), 180000);
        String key = UUID.randomUUID().toString();
        doAnswer(invocation -> {
            jdbc.execute("select 1 / 0");
            return invocation.callRealMethod();
        }).doCallRealMethod().when(invoices).save(any());
        assertThrows(Exception.class, () -> mvc.perform(checkout(reservation, key, 513000)));
        assertThat(count("select count(*) from payment_transactions where reservation_id=? and type='CHECKOUT_CHARGE' and status='SUCCEEDED'", reservation)).isEqualTo(1);
        assertThat(count("select count(*) from invoices where reservation_id=?", reservation)).isZero();
        mvc.perform(post("/reservations/{id}/services", reservation).header("Authorization", receptionist)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"MB01\",\"quantity\":1}"))
                .andExpect(status().isConflict());
        mvc.perform(checkout(reservation, key, 513000)).andExpect(status().isOk());
        verify(gateway, times(1)).charge(anyString(), any());
    }

    @Test
    void failedZeroBalanceCheckoutBlocksNewChargesUntilRetry() throws Exception {
        UUID reservation = reservation(room(), 693000);
        String key = UUID.randomUUID().toString();
        doThrow(new IllegalStateException("simulated invoice failure")).doCallRealMethod().when(invoices).save(any());
        assertThrows(Exception.class, () -> mvc.perform(checkout(reservation, key, 0)));
        mvc.perform(post("/reservations/{id}/services", reservation).header("Authorization", receptionist)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"itemCode\":\"MB01\",\"quantity\":1}"))
                .andExpect(status().isConflict());
        mvc.perform(checkout(reservation, key, 0)).andExpect(status().isOk());
        verify(gateway, never()).charge(anyString(), any());
        verify(gateway, never()).refund(anyString(), any());
    }

    private MockHttpServletRequestBuilder checkout(UUID reservation, String key, int amount) throws Exception {
        return post("/reservations/{id}/check-out", reservation)
                .header("Authorization", receptionist).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("paymentAmount", amount)));
    }

    private String login(String username) throws Exception {
        String response = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", "Hotel@2026"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(response).get("token").asText();
    }

    private UUID room() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into rooms(room_id, room_number, room_type_id, status) values (?, ?, ?, 'OCCUPIED')",
                id, id.toString().substring(0, 8), standard);
        return id;
    }

    private UUID reservation(UUID room, int deposit) {
        return jdbc.queryForObject("""
                insert into reservations (booking_type, room_type_id, assigned_room_id, created_by_user_id,
                    status, guest_name, guest_phone, adult_count, check_in_date, check_out_date, actual_check_in_time,
                    deposit_required, deposit_paid, snap_nightly_rate, snap_deposit_rate_percent,
                    snap_service_fee_rate_percent, snap_vat_rate_percent)
                values ('NIGHTLY', ?, ?, ?, 'CHECKED_IN', 'Khách BE-10', '0901234567', 1,
                    date '2026-12-19', date '2026-12-20', timestamptz '2026-12-19 14:00:00+07',
                    180000, ?, 600000, 30, 5, 10)
                returning reservation_id
                """, UUID.class, standard, room, receptionistId, deposit);
    }

    private long count(String sql, UUID reservation) {
        return jdbc.queryForObject(sql, Long.class, reservation);
    }
}
