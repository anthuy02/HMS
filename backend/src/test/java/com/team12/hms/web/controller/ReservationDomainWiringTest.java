package com.team12.hms.web.controller;

import com.team12.hms.application.port.out.ReservationPort;
import com.team12.hms.application.port.out.RoomPort;
import com.team12.hms.application.service.ReservationAppService;
import com.team12.hms.domain.reservation.Reservation;
import com.team12.hms.domain.room.RoomType;
import com.team12.hms.web.advice.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ReservationDomainWiringTest {
    private final UUID roomTypeId = UUID.randomUUID();
    private final ReservationPort reservations = mock(ReservationPort.class);
    private final RoomPort rooms = mock(RoomPort.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(
                    new ReservationController(new ReservationAppService(
                            reservations, rooms, () -> Instant.parse("2026-12-11T00:00:00Z"))))
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    void rejectsEmailWithSurroundingWhitespaceBeforePersistence() throws Exception {
        mvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(request(" guest@example.com ")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_GUEST_INFO"));
        verifyNoInteractions(rooms, reservations);
    }

    @Test
    void passesNormalizedGuestInfoToPersistence() throws Exception {
        when(rooms.findRoomTypeById(roomTypeId)).thenReturn(Optional.of(
                new RoomType(roomTypeId, "Standard", 2, new BigDecimal("500000"))));
        when(reservations.save(any(Reservation.class))).thenAnswer(call -> call.getArgument(0));

        mvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(request("   ")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.guestName").value("Guest"))
                .andExpect(jsonPath("$.guestEmail").doesNotExist());
        verify(reservations).save(argThat(reservation ->
                "Guest".equals(reservation.getGuestName()) && reservation.getGuestEmail() == null));
    }

    private String request(String email) {
        return """
                {"roomTypeId":"%s","bookingType":"NIGHTLY","guestName":" Guest ",
                 "guestPhone":"0901234567","guestEmail":"%s",
                 "checkInDate":"2026-12-12","checkOutDate":"2026-12-13"}
                """.formatted(roomTypeId, email);
    }
}
