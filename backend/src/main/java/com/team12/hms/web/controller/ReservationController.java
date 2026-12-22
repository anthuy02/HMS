package com.team12.hms.web.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hms.application.RescheduleCmd;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.BookingType;
import com.hms.domain.model.GuestInfo;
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

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/reservations")
public class ReservationController {
    /** OpenAPI khai báo Idempotency-Key format uuid (36 ký tự, nằm trong giới hạn 61 của transaction_id "TX-"+key). */
    private static final Set<String> RESCHEDULE_ALLOWED_FIELDS = Set.of("checkInDate", "checkOutDate", "voucherCode");
    private static final Set<String> GUEST_UPDATE_ALLOWED_FIELDS = Set.of("guestName", "guestPhone", "guestEmail");
    private static final Set<String> PRE_ASSIGN_ALLOWED_FIELDS = Set.of("roomId");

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

        IdempotencyKeyHeader.requireUuid(idempotencyKey);
        CreateReservationCommand command = parseCreateRequest(body);
        ReservationDetail created = reservationUseCase.createReservation(command, currentActorId(), idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED).body(toCreatedDto(created));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<ReservationDtos.CancelReservationResponse> cancelReservation(
            @PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        IdempotencyKeyHeader.requireUuid(idempotencyKey);
        ReservationUseCase.CancelResult result = reservationUseCase.cancelReservation(id, currentActorId(), idempotencyKey);
        return ResponseEntity.ok(new ReservationDtos.CancelReservationResponse(
                result.reservationId(),
                result.status(),
                result.refundAmount(),
                result.depositPaid(),
                result.depositForfeited(),
                result.cancelledAt()));
    }

    @PutMapping("/{id}/reschedule")
    public ResponseEntity<ReservationDtos.ReservationDto> rescheduleReservation(
            @PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) String body) {
        IdempotencyKeyHeader.requireUuid(idempotencyKey);
        RescheduleCmd cmd = parseRescheduleRequest(body);
        ReservationUseCase.ReservationView view = reservationUseCase.rescheduleReservation(
                id, cmd, currentActorId(), idempotencyKey);
        return ResponseEntity.ok(toDto(view));
    }

    @PutMapping("/{id}/guest")
    public ResponseEntity<ReservationDtos.ReservationDto> updateGuest(
            @PathVariable UUID id,
            @RequestBody(required = false) String body) {
        GuestInfo guestInfo = parseUpdateGuestRequest(body);
        ReservationUseCase.ReservationView view = reservationUseCase.updateGuest(id, guestInfo);
        return ResponseEntity.ok(toDto(view));
    }

    @PostMapping("/{id}/pre-assign")
    public ResponseEntity<ReservationDtos.ReservationDto> preAssignRoom(
            @PathVariable UUID id,
            @RequestBody(required = false) String body) {
        UUID roomId = parsePreAssignRequest(body);
        ReservationUseCase.ReservationView view = reservationUseCase.preAssignRoom(id, roomId);
        return ResponseEntity.ok(toDto(view));
    }

    @DeleteMapping("/{id}/pre-assign")
    public ResponseEntity<ReservationDtos.ReservationDto> unassignRoom(@PathVariable UUID id) {
        ReservationUseCase.ReservationView view = reservationUseCase.unassignRoom(id);
        return ResponseEntity.ok(toDto(view));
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

    private JsonNode parseObjectBody(String body, ErrorCode nonObjectError) {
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
            throw new ValidationException(nonObjectError, "Nội dung yêu cầu phải là một đối tượng JSON");
        }
        return root;
    }

    private static void rejectUnknownFields(JsonNode root, Set<String> allowed, ErrorCode code, String context) {
        Iterator<String> names = root.fieldNames();
        while (names.hasNext()) {
            String fieldName = names.next();
            if (!allowed.contains(fieldName)) {
                throw new ValidationException(code, context + " không chấp nhận trường: " + fieldName);
            }
        }
    }

    private RescheduleCmd parseRescheduleRequest(String body) {
        JsonNode root = parseObjectBody(body, ErrorCode.INVALID_STAY_DATES);
        rejectUnknownFields(root, RESCHEDULE_ALLOWED_FIELDS, ErrorCode.INVALID_STAY_DATES, "Yêu cầu đổi lịch");
        LocalDate checkIn = date(root, "checkInDate");
        LocalDate checkOut = date(root, "checkOutDate");
        if (checkIn == null || checkOut == null) {
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Thiếu ngày nhận phòng hoặc ngày trả phòng mới");
        }
        String voucherCode = null;
        if (root.has("voucherCode")) {
            JsonNode v = root.get("voucherCode");
            if (v.isNull()) {
                // PL-01 G05: "voucherCode": null tường minh -> 422
                throw new ValidationException(ErrorCode.INVALID_VOUCHER,
                        "voucherCode không được là null; bỏ trường để giữ mã cũ hoặc gửi chuỗi rỗng để gỡ");
            }
            if (!v.isTextual()) {
                throw new ValidationException(ErrorCode.INVALID_VOUCHER, "Trường voucherCode phải là chuỗi ký tự");
            }
            voucherCode = v.asText();
        }
        return new RescheduleCmd(checkIn, checkOut, voucherCode);
    }

    private GuestInfo parseUpdateGuestRequest(String body) {
        JsonNode root = parseObjectBody(body, ErrorCode.INVALID_GUEST_INFO);
        rejectUnknownFields(root, GUEST_UPDATE_ALLOWED_FIELDS, ErrorCode.INVALID_GUEST_INFO, "Yêu cầu cập nhật khách");
        return new GuestInfo(
                text(root, "guestName"),
                text(root, "guestPhone"),
                text(root, "guestEmail"));
    }

    private UUID parsePreAssignRequest(String body) {
        JsonNode root = parseObjectBody(body, ErrorCode.INVALID_ROOM_DATA);
        rejectUnknownFields(root, PRE_ASSIGN_ALLOWED_FIELDS, ErrorCode.INVALID_ROOM_DATA, "Yêu cầu gán phòng");
        JsonNode n = field(root, "roomId");
        if (n == null || !n.isTextual()) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_DATA, "Thiếu hoặc sai định dạng mã phòng (roomId)");
        }
        try {
            return UUID.fromString(n.asText());
        } catch (IllegalArgumentException e) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_DATA, "Mã phòng (roomId) không hợp lệ");
        }
    }

    private ReservationDtos.ReservationDto toDto(ReservationUseCase.ReservationView view) {
        com.hms.domain.model.Reservation r = view.reservation();
        PricingSnapshot s = r.getSnapshot();
        return new ReservationDtos.ReservationDto(
                r.getId(),
                com.team12.hms.application.service.ReservationCodes.of(r.getId()),
                r.getBookingType().name(),
                r.getGuest().guestName(),
                r.getGuest().guestPhone(),
                r.getGuest().guestEmail(),
                r.getRoomTypeId(),
                view.roomTypeName(),
                r.getAssignedRoomId(),
                view.roomNumber(),
                r.getCheckInDate() != null ? r.getCheckInDate().toString() : null,
                r.getCheckOutDate() != null ? r.getCheckOutDate().toString() : null,
                r.getHourlyStartTime() != null ? r.getHourlyStartTime().toString() : null,
                r.getHourlyDurationHours(),
                r.getStatus().name(),
                view.roomCharge(),
                r.getDepositRequired(),
                r.getDepositPaid(),
                r.getAssignedRoomId(),
                s.nightlyRate(),
                s.appliedVoucherCode(),
                s.voucherType() == null ? null : s.voucherType().name(),
                s.voucherValue(),
                s.voucherMaxDiscount(),
                s.depositRatePercent(),
                s.serviceFeeRatePercent(),
                s.vatRatePercent()
        );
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
                r.getCheckInTime() != null ? r.getCheckInTime().toString() : null,
                r.getHourlyDurationHours(),
                r.getStatus(),
                r.getTotalPrice(),
                r.getDepositRequired(),
                r.getDepositPaid(),
                r.getRoomId(),
                r.getSnapNightlyRate(),
                r.getSnapVoucherCode(),
                r.getSnapVoucherType(),
                r.getSnapVoucherValue(),
                r.getSnapVoucherMaxDiscount(),
                r.getSnapDepositRatePercent(),
                r.getSnapServiceFeeRatePercent(),
                r.getSnapVatRatePercent()
        );
    }
}
