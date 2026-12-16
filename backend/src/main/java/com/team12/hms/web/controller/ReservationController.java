package com.team12.hms.web.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidConfigException;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.PricingSnapshot;
import com.team12.hms.application.port.in.CreateReservationCommand;
import com.team12.hms.application.port.in.ReservationDetail;
import com.team12.hms.application.port.in.ReservationUseCase;
import com.team12.hms.domain.auth.User;
import com.team12.hms.domain.reservation.Reservation;
import com.team12.hms.web.dto.ReservationDtos;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/reservations")
public class ReservationController {
    /** OpenAPI khai báo Idempotency-Key format uuid (36 ký tự, nằm trong giới hạn 61 của transaction_id "TX-"+key). */
    private static final java.util.regex.Pattern UUID_KEY =
            java.util.regex.Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private final ReservationUseCase reservationUseCase;
    private final ObjectMapper objectMapper;

    public ReservationController(ReservationUseCase reservationUseCase, ObjectMapper objectMapper) {
        this.reservationUseCase = reservationUseCase;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    public ResponseEntity<List<ReservationDtos.ReservationDto>> getReservations() {
        List<ReservationDtos.ReservationDto> dtoList = reservationUseCase.getAllReservations().stream()
                .map(this::toDto)
                .collect(Collectors.toList());
        return ResponseEntity.ok(dtoList);
    }

    @GetMapping("/{id}")
    public ResponseEntity<ReservationDtos.ReservationDto> getById(@PathVariable UUID id) {
        return reservationUseCase.getById(id)
                .map(r -> ResponseEntity.ok(toDto(r)))
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * UC-07. Thứ tự xử lý (BR-77, BR-90): Spring Security đã xác thực (401) và phân quyền (403) trước khi vào đây;
     * tại đây kiểm Idempotency-Key (400), rồi mới đọc và kiểm tra dữ liệu (422).
     */
    @PostMapping
    public ResponseEntity<ReservationDtos.CreatedReservationDto> createReservation(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) String body) {

        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new InvalidConfigException(ErrorCode.MISSING_IDEMPOTENCY_KEY, "Thiếu Idempotency-Key bắt buộc");
        }
        if (!UUID_KEY.matcher(idempotencyKey).matches()) {
            throw new InvalidConfigException(ErrorCode.MISSING_IDEMPOTENCY_KEY,
                    "Idempotency-Key phải là UUID (OpenAPI: format uuid)");
        }
        CreateReservationCommand command = parseCreateRequest(body);
        ReservationDetail created = reservationUseCase.createReservation(command, currentActorId(), idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED).body(toCreatedDto(created));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<ReservationDtos.CancelReservationResponse> cancelReservation(@PathVariable UUID id) {
        Map<String, Object> result = reservationUseCase.cancelReservation(id);
        ReservationDtos.CancelReservationResponse resp = new ReservationDtos.CancelReservationResponse(
                (UUID) result.get("reservationId"),
                (String) result.get("status"),
                ((Number) result.get("hoursRemaining")).doubleValue(),
                ((Number) result.get("refundPercent")).intValue(),
                (BigDecimal) result.get("refundAmount"),
                (BigDecimal) result.get("forfeitedAmount")
        );
        return ResponseEntity.ok(resp);
    }

    /**
     * Hợp đồng OpenAPI: roomTypeId, checkIn, checkOut (bắt buộc). Vẫn nhận checkInDate/checkOutDate như bí danh cũ.
     */
    @GetMapping("/check-availability")
    public ResponseEntity<ReservationDtos.AvailabilityResponse> checkAvailability(
            @RequestParam(required = false) UUID roomTypeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkIn,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkOut,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkInDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkOutDate) {

        Map<String, Object> result = reservationUseCase.checkAvailability(roomTypeId,
                checkIn != null ? checkIn : checkInDate, checkOut != null ? checkOut : checkOutDate);
        ReservationDtos.AvailabilityResponse resp = new ReservationDtos.AvailabilityResponse(
                (String) result.get("roomTypeId"),
                (String) result.get("checkIn"),
                (String) result.get("checkOut"),
                ((Number) result.get("totalRooms")).longValue(),
                ((Number) result.get("bookedRooms")).longValue(),
                ((Number) result.get("availableCount")).longValue(),
                (String) result.get("status")
        );
        return ResponseEntity.ok(resp);
    }

    // ---------------------------------------------------------------- tạo đơn: đọc & kiểm tra kiểu dữ liệu

    private UUID currentActorId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof User user) || user.getId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Phiên đăng nhập không hợp lệ hoặc đã hết hạn.");
        }
        return user.getId();
    }

    private CreateReservationCommand parseCreateRequest(String body) {
        if (body == null || body.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nội dung yêu cầu thiếu hoặc sai định dạng.");
        }
        final JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (JsonProcessingException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nội dung yêu cầu thiếu hoặc sai định dạng.");
        }
        if (root == null || !root.isObject()) {
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Nội dung yêu cầu phải là một đối tượng JSON");
        }
        return new CreateReservationCommand(
                uuid(root, "roomTypeId"),
                bookingType(root),
                text(root, "guestName"),
                text(root, "guestPhone"),
                text(root, "guestEmail"),
                bool(root, "vipGuest"),
                integer(root, "adultCount"),
                dates(root, "childBirthDates"),
                date(root, "checkInDate"),
                date(root, "checkOutDate"),
                time(root, "hourlyStartTime"),
                integer(root, "hourlyDurationHours"),
                text(root, "voucherCode"));
    }

    private static JsonNode field(JsonNode root, String name) {
        JsonNode n = root.get(name);
        return n == null || n.isNull() ? null : n;
    }

    private static ValidationException bad(String field, String expected) {
        return new ValidationException(ErrorCode.INVALID_STAY_DATES, "Trường " + field + " phải là " + expected);
    }

    private static String text(JsonNode root, String name) {
        JsonNode n = field(root, name);
        if (n == null) return null;
        if (!n.isTextual()) throw bad(name, "chuỗi ký tự");
        return n.asText();
    }

    private static Boolean bool(JsonNode root, String name) {
        JsonNode n = field(root, name);
        if (n == null) return null;
        if (!n.isBoolean()) throw bad(name, "true hoặc false");
        return n.asBoolean();
    }

    private static Integer integer(JsonNode root, String name) {
        JsonNode n = field(root, name);
        if (n == null) return null;
        if (!n.isIntegralNumber() || !n.canConvertToInt()) throw bad(name, "số nguyên");
        return n.asInt();
    }

    private static UUID uuid(JsonNode root, String name) {
        String s = text(root, name);
        if (s == null) return null;
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_TYPE_DATA, "Mã loại phòng không hợp lệ");
        }
    }

    private static BookingType bookingType(JsonNode root) {
        String s = text(root, "bookingType");
        if (s == null) return null;
        try {
            return BookingType.valueOf(s);
        } catch (IllegalArgumentException e) {
            throw bad("bookingType", "NIGHTLY hoặc HOURLY");
        }
    }

    private static LocalDate date(JsonNode root, String name) {
        String s = text(root, name);
        if (s == null) return null;
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw bad(name, "ngày dạng yyyy-MM-dd");
        }
    }

    private static LocalTime time(JsonNode root, String name) {
        String s = text(root, name);
        if (s == null) return null;
        try {
            return LocalTime.parse(s);
        } catch (DateTimeParseException e) {
            throw bad(name, "giờ dạng HH:mm");
        }
    }

    private static List<LocalDate> dates(JsonNode root, String name) {
        JsonNode n = field(root, name);
        if (n == null) return null;
        if (!n.isArray()) throw bad(name, "mảng ngày yyyy-MM-dd");
        List<LocalDate> result = new ArrayList<>();
        for (JsonNode item : n) {
            if (!item.isTextual()) throw bad(name, "mảng ngày yyyy-MM-dd");
            try {
                result.add(LocalDate.parse(item.asText()));
            } catch (DateTimeParseException e) {
                throw bad(name, "mảng ngày yyyy-MM-dd");
            }
        }
        return result;
    }

    // ---------------------------------------------------------------- ánh xạ phản hồi

    private ReservationDtos.CreatedReservationDto toCreatedDto(ReservationDetail d) {
        com.hms.domain.model.Reservation r = d.reservation();
        PricingSnapshot s = r.getSnapshot();
        List<String> holidayNights = s.holidayDatesInStay().stream()
                .map(md -> String.format("%02d-%02d", md.getMonthValue(), md.getDayOfMonth()))
                .sorted().toList();
        return new ReservationDtos.CreatedReservationDto(
                r.getId(),
                com.team12.hms.application.service.ReservationCodes.of(r.getId()),
                r.getBookingType().name(),
                r.getStatus().name(),
                r.getRoomTypeId(),
                d.roomTypeName(),
                r.getGuest().guestName(),
                r.getGuest().guestPhone(),
                r.getGuest().guestEmail(),
                r.isVipGuest(),
                r.getAdultCount(),
                r.getChild6To11Count(),
                r.getChildUnder6Count(),
                r.getCheckInDate().toString(),
                r.getCheckOutDate().toString(),
                r.getHourlyStartTime() == null ? null : r.getHourlyStartTime().toString(),
                r.getHourlyDurationHours(),
                d.roomCharge(),
                r.getDepositRequired(),
                r.getDepositPaid(),
                s.nightlyRate(),
                holidayNights,
                s.appliedVoucherCode(),
                s.voucherType() == null ? null : s.voucherType().name(),
                s.voucherValue(),
                s.voucherMaxDiscount(),
                s.depositRatePercent(),
                s.serviceFeeRatePercent(),
                s.vatRatePercent(),
                r.getCreatedAt());
    }

    private ReservationDtos.ReservationDto toDto(Reservation r) {
        return new ReservationDtos.ReservationDto(
                r.getId(),
                r.getReservationCode(),
                r.getBookingType(),
                r.getGuestName(),
                r.getGuestPhone(),
                r.getGuestEmail(),
                r.getRoomTypeId(),
                r.getRoomTypeName(),
                r.getRoomId(),
                r.getRoomNumber(),
                r.getCheckInDate() != null ? r.getCheckInDate().toString() : null,
                r.getCheckOutDate() != null ? r.getCheckOutDate().toString() : null,
                r.getStatus(),
                r.getTotalPrice(),
                r.getDepositRequired(),
                r.getDepositPaid()
        );
    }
}
