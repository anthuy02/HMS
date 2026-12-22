package com.team12.hms.web.controller;

import com.hms.domain.exception.PaymentGatewayException;
import com.hms.domain.exception.RoomNotAvailableException;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.GuestInfo;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.Reservation;
import com.team12.hms.application.port.in.CreateReservationCommand;
import com.team12.hms.application.port.in.ReservationDetail;
import com.team12.hms.application.port.in.ReservationUseCase;
import com.team12.hms.application.port.out.UserPort;
import com.team12.hms.domain.auth.Role;
import com.team12.hms.domain.auth.User;
import com.team12.hms.domain.common.ClockProvider;
import com.team12.hms.infrastructure.security.SecurityConfig;
import com.team12.hms.infrastructure.security.TokenAuthFilter;
import com.team12.hms.web.advice.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /reservations: thứ tự xử lý 401 -> 403 -> 400 (Idempotency-Key) -> 422 (dữ liệu) và ánh xạ lỗi nghiệp vụ
 * (BR-75, BR-77, BR-79, BR-90). Dùng chuỗi Spring Security thật, use case được giả lập.
 */
@WebMvcTest(ReservationController.class)
@Import({SecurityConfig.class, TokenAuthFilter.class, GlobalExceptionHandler.class})
class ReservationControllerWebTest {
    private static final UUID ROOM_TYPE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String K1 = "0b0e3b1a-5b5e-4f0e-9a0e-1c2d3e4f5a6b";
    private static final String K2 = "7c9e6679-7425-40de-944b-e07fc1f90ae7";
    private static final String BODY = """
            {"roomTypeId":"11111111-1111-1111-1111-111111111111","bookingType":"NIGHTLY",
             "guestName":"Nguyen Van A","guestPhone":"0901234567","guestEmail":"a@example.com",
             "adultCount":2,"childBirthDates":["2020-01-01"],"vipGuest":true,"voucherCode":"SALE10",
             "checkInDate":"2026-12-20","checkOutDate":"2026-12-22"}
            """;

    @Autowired MockMvc mvc;
    @MockBean ReservationUseCase useCase;
    @MockBean UserPort userPort;
    @MockBean ClockProvider clock;

    private final UUID token = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(clock.now()).thenReturn(Instant.parse("2026-12-14T03:00:00Z"));
    }

    private User login(Role role) {
        User user = new User(UUID.randomUUID(), role.name().toLowerCase(), "hash", "Test " + role, role);
        when(userPort.findActiveByToken(eq(token), any(Instant.class))).thenReturn(Optional.of(user));
        return user;
    }

    private MockHttpServletRequestBuilder create(String body) {
        return post("/reservations").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder b) {
        return b.header("Authorization", "Bearer " + token);
    }

    private ReservationDetail createdDetail() {
        PricingSnapshot snapshot = new PricingSnapshot(new BigDecimal("600000"), Set.of(), "SALE10",
                com.hms.domain.model.VoucherType.PERCENT, new BigDecimal("10.00"), new BigDecimal("200000"),
                null, null, null, new BigDecimal("30.00"), new BigDecimal("5.00"), new BigDecimal("10.00"));
        Reservation r = Reservation.create(UUID.randomUUID(), BookingType.NIGHTLY, ROOM_TYPE, UUID.randomUUID(),
                new GuestInfo("Nguyen Van A", "0901234567", null), true, 2, 1, 0,
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22), null, null,
                new BigDecimal("360000"), snapshot, Instant.parse("2026-12-14T03:00:00Z"));
        r.recordDepositCharge(new BigDecimal("360000"));
        return new ReservationDetail(r, "STANDARD", new BigDecimal("1200000"));
    }

    // ------------------------------------------------------------------ 401 / 403 (BR-77, BR-75, BR-79)

    @Test
    void missingBearerTokenIs401EvenWhenKeyAndBodyAreAlsoWrong() throws Exception {
        mvc.perform(create("not json")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_UNAUTHORIZED"));
        verifyNoInteractions(useCase);
    }

    @Test
    void unknownExpiredOrRevokedTokenIs401() throws Exception {
        // findActiveByToken chỉ trả token còn hạn 30 phút và chưa thu hồi; mọi trường hợp khác là Optional.empty()
        when(userPort.findActiveByToken(any(UUID.class), any(Instant.class))).thenReturn(Optional.empty());
        mvc.perform(create(BODY).header("Authorization", "Bearer " + token).header("Idempotency-Key", K1))
                .andExpect(status().isUnauthorized());
        mvc.perform(create(BODY).header("Authorization", "Bearer garbage").header("Idempotency-Key", K1))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(useCase);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"ADMIN", "HOUSEKEEPER"})
    void adminAndHousekeeperAreForbiddenBeforeAnyOtherCheck(Role role) throws Exception {
        login(role);
        mvc.perform(asUser(create("not json"))) // thiếu key và body sai, vẫn phải là 403
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN_ACTION"));
        mvc.perform(asUser(create(BODY)).header("Idempotency-Key", K1)).andExpect(status().isForbidden());
        verifyNoInteractions(useCase);
    }

    // ------------------------------------------------------------------ 400 Idempotency-Key (BR-90)

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"RECEPTIONIST", "MANAGER"})
    void missingOrBlankKeyIs400BeforeBodyValidation(Role role) throws Exception {
        login(role);
        mvc.perform(asUser(create(BODY))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
        mvc.perform(asUser(create(BODY)).header("Idempotency-Key", "  ")).andExpect(status().isBadRequest());
        mvc.perform(asUser(create("{\"guestPhone\":\"abc\"}"))).andExpect(status().isBadRequest()) // sai dữ liệu nhưng thiếu key
                .andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
        verifyNoInteractions(useCase);
    }

    @Test
    void keyThatIsNotAUuidIs400() throws Exception {
        login(Role.RECEPTIONIST);
        for (String bad : new String[] {"key-123", "k1", "same", "k".repeat(62), "0b0e3b1a5b5e4f0e9a0e1c2d3e4f5a6b",
                "0b0e3b1a-5b5e-4f0e-9a0e-1c2d3e4f5a6z", "0b0e3b1a-5b5e-4f0e-9a0e-1c2d3e4f5a6b-extra"}) {
            mvc.perform(asUser(create(BODY)).header("Idempotency-Key", bad)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
        }
        verifyNoInteractions(useCase);
    }

    @Test
    void uppercaseUuidKeyIsAccepted() throws Exception {
        login(Role.RECEPTIONIST);
        when(useCase.createReservation(any(), any(), anyString())).thenReturn(createdDetail());
        mvc.perform(asUser(create(BODY)).header("Idempotency-Key", K1.toUpperCase())).andExpect(status().isCreated());
    }

    // ------------------------------------------------------------------ 400 / 422 nội dung

    @Test
    void malformedJsonIs400() throws Exception {
        login(Role.RECEPTIONIST);
        mvc.perform(asUser(create("{oops")).header("Idempotency-Key", K1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(useCase);
    }

    @Test
    void wellTypedButInvalidValuesAre422() throws Exception {
        login(Role.RECEPTIONIST);
        for (String bad : new String[] {
                "{\"bookingType\":\"WEEKLY\"}",
                "{\"roomTypeId\":\"nope\"}",
                "{\"checkInDate\":\"20/12/2026\"}",
                "{\"hourlyStartTime\":\"25:99\"}",
                "{\"adultCount\":\"two\"}",
                "{\"adultCount\":1.5}",
                "{\"childBirthDates\":\"2020-01-01\"}",
                "{\"vipGuest\":\"yes\"}",
                "[]"}) {
            mvc.perform(asUser(create(bad)).header("Idempotency-Key", K1))
                    .andExpect(status().isUnprocessableEntity());
        }
        verifyNoInteractions(useCase);
    }

    @Test
    void businessValidationErrorsFromTheUseCaseAre422() throws Exception {
        login(Role.RECEPTIONIST);
        when(useCase.createReservation(any(), any(), anyString()))
                .thenThrow(new ValidationException(ErrorCode.INVALID_GUEST_INFO, "Số điện thoại khách không hợp lệ"));
        mvc.perform(asUser(create(BODY)).header("Idempotency-Key", K1))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_GUEST_INFO"));
    }

    // ------------------------------------------------------------------ 409 / 502

    @Test
    void soldOutIs409() throws Exception {
        login(Role.RECEPTIONIST);
        when(useCase.createReservation(any(), any(), anyString())).thenThrow(new RoomNotAvailableException("Hết phòng"));
        mvc.perform(asUser(create(BODY)).header("Idempotency-Key", K1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_AVAILABLE"))
                .andExpect(jsonPath("$.noDepositAttempted").doesNotExist());
    }

    @Test
    void soldOutBeforeAnyDepositAttemptIsExplicit() throws Exception {
        login(Role.RECEPTIONIST);
        when(useCase.createReservation(any(), any(), anyString()))
                .thenThrow(new RoomNotAvailableException("Hết phòng", true));
        mvc.perform(asUser(create(BODY)).header("Idempotency-Key", K1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_AVAILABLE"))
                .andExpect(jsonPath("$.noDepositAttempted").value(true));
    }

    @Test
    void hourlyScheduleIsReturnedByListAndDetailEvenWhenItEndsAtMidnight() throws Exception {
        login(Role.MANAGER);
        var hourly = new com.team12.hms.domain.reservation.Reservation();
        hourly.setId(UUID.randomUUID());
        hourly.setBookingType("HOURLY");
        hourly.setCheckInTime(LocalTime.of(22, 0));
        hourly.setCheckOutTime(LocalTime.MIDNIGHT);
        when(useCase.getAllReservations()).thenReturn(List.of(hourly));
        when(useCase.getById(hourly.getId())).thenReturn(Optional.of(hourly));

        mvc.perform(asUser(get("/reservations")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].hourlyStartTime").value("22:00"))
                .andExpect(jsonPath("$[0].hourlyDurationHours").value(2));
        mvc.perform(asUser(get("/reservations/{id}", hourly.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hourlyStartTime").value("22:00"))
                .andExpect(jsonPath("$.hourlyDurationHours").value(2));
    }

    @Test
    void legacyRoomNotAvailableExceptionIs409WithRoomNotAvailableCode() throws Exception {
        login(Role.RECEPTIONIST);
        when(useCase.createReservation(any(), any(), anyString()))
                .thenThrow(new com.team12.hms.domain.common.DomainExceptions.RoomNotAvailableException("Hết phòng (lớp cũ)"));
        mvc.perform(asUser(create(BODY)).header("Idempotency-Key", K1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_AVAILABLE"))
                .andExpect(jsonPath("$.message").value("Hết phòng (lớp cũ)"));
    }

    @Test
    void gatewayFailureIs502() throws Exception {
        login(Role.MANAGER);
        when(useCase.createReservation(any(), any(), anyString())).thenThrow(new PaymentGatewayException("Gateway lỗi"));
        mvc.perform(asUser(create(BODY)).header("Idempotency-Key", K1))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("PAYMENT_GATEWAY_FAILED"));
    }

    // ------------------------------------------------------------------ 201

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"RECEPTIONIST", "MANAGER"})
    void receptionistAndManagerCreateReservationsAndTheCommandIsMappedFaithfully(Role role) throws Exception {
        User actor = login(role);
        ReservationDetail detail = createdDetail();
        when(useCase.createReservation(any(), any(), anyString())).thenReturn(detail);

        mvc.perform(asUser(create(BODY)).header("Idempotency-Key", K1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(detail.reservation().getId().toString()))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.roomTypeName").value("STANDARD"))
                .andExpect(jsonPath("$.totalPrice").value(1200000))
                .andExpect(jsonPath("$.depositRequired").value(360000))
                .andExpect(jsonPath("$.depositPaid").value(360000))
                .andExpect(jsonPath("$.checkInDate").value("2026-12-20"))
                .andExpect(jsonPath("$.snapVoucherCode").value("SALE10"))
                .andExpect(jsonPath("$.snapDepositRatePercent").value(30.0))
                .andExpect(jsonPath("$.reservationCode").value("RES-" + detail.reservation().getId().toString()
                        .substring(0, 8).toUpperCase()));

        ArgumentCaptor<CreateReservationCommand> cmd = ArgumentCaptor.forClass(CreateReservationCommand.class);
        verify(useCase).createReservation(cmd.capture(), eq(actor.getId()), eq(K1));
        CreateReservationCommand c = cmd.getValue();
        assertThat(c.roomTypeId()).isEqualTo(ROOM_TYPE);
        assertThat(c.bookingType()).isEqualTo(BookingType.NIGHTLY);
        assertThat(c.guestName()).isEqualTo("Nguyen Van A");
        assertThat(c.guestPhone()).isEqualTo("0901234567");
        assertThat(c.guestEmail()).isEqualTo("a@example.com");
        assertThat(c.vipGuest()).isTrue();
        assertThat(c.adultCount()).isEqualTo(2);
        assertThat(c.childBirthDates()).containsExactly(LocalDate.of(2020, 1, 1));
        assertThat(c.checkInDate()).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(c.checkOutDate()).isEqualTo(LocalDate.of(2026, 12, 22));
        assertThat(c.voucherCode()).isEqualTo("SALE10");
        assertThat(c.hourlyStartTime()).isNull();
    }

    @Test
    void hourlyFieldsAreParsed() throws Exception {
        User actor = login(Role.RECEPTIONIST);
        when(useCase.createReservation(any(), any(), anyString())).thenReturn(createdDetail());
        String hourly = """
                {"roomTypeId":"11111111-1111-1111-1111-111111111111","bookingType":"HOURLY",
                 "guestName":"A","guestPhone":"0901234567","checkInDate":"2026-12-20",
                 "hourlyStartTime":"08:30","hourlyDurationHours":3}""";
        mvc.perform(asUser(create(hourly)).header("Idempotency-Key", K2)).andExpect(status().isCreated());
        ArgumentCaptor<CreateReservationCommand> cmd = ArgumentCaptor.forClass(CreateReservationCommand.class);
        verify(useCase).createReservation(cmd.capture(), eq(actor.getId()), eq(K2));
        assertThat(cmd.getValue().bookingType()).isEqualTo(BookingType.HOURLY);
        assertThat(cmd.getValue().hourlyStartTime()).isEqualTo(LocalTime.of(8, 30));
        assertThat(cmd.getValue().hourlyDurationHours()).isEqualTo(3);
        assertThat(cmd.getValue().checkOutDate()).isNull();
    }

    @Test
    void identicalRequestWithTheSameKeyIsDelegatedAgainSoTheUseCaseCanReplay() throws Exception {
        login(Role.RECEPTIONIST);
        when(useCase.createReservation(any(), any(), anyString())).thenReturn(createdDetail());
        mvc.perform(asUser(create(BODY)).header("Idempotency-Key", K1)).andExpect(status().isCreated());
        mvc.perform(asUser(create(BODY)).header("Idempotency-Key", K1)).andExpect(status().isCreated());
        verify(useCase, org.mockito.Mockito.times(2)).createReservation(any(), any(), eq(K1));
        verify(useCase, never()).cancelReservation(any(), any(), any());
    }
}
