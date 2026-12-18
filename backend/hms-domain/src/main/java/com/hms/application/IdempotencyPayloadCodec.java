package com.hms.application;

import com.hms.domain.model.BookingType;
import com.hms.domain.model.GuestInfo;
import com.hms.domain.model.InvoiceDraft;
import com.hms.domain.model.PricingSnapshot;
import com.hms.domain.model.Reservation;
import com.hms.domain.model.ReservationStatus;
import com.hms.domain.model.VoucherType;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Mã hóa/giải mã JSON phẳng hợp lệ RFC 8259 cho dữ liệu bước (2) (OPEN-45) và bản chụp kết quả replay (D4, P8-V05).
 * Không dùng thư viện ngoài; mọi chuỗi tự do được mã hóa Base64 UTF-8 để tương thích JSONB CSDL v2 và không tạo nhánh chết.
 */
final class IdempotencyPayloadCodec {

    private IdempotencyPayloadCodec() {
    }

    record CreateStep2Data(
        BigDecimal depositRequired,
        PricingSnapshot snapshot,
        LocalDate checkInDate,
        LocalDate effectiveCheckOutDate,
        LocalTime hourlyStartTime,
        Integer hourlyDurationHours,
        int adultCount,
        int child6To11Count,
        int childUnder6Count
    ) {
    }

    record CancelStep2Data(
        BigDecimal refundAmount,
        long reservationVersion
    ) {
    }

    record RescheduleStep2Data(
        PricingSnapshot newSnapshot,
        BigDecimal newDepositRequired,
        BigDecimal delta,
        long reservationVersion
    ) {
    }

    record CheckOutStep2Data(
        InvoiceDraft draft,
        long reservationVersion
    ) {
    }

    static String encodeReservation(Reservation res) {
        StringBuilder sb = new StringBuilder("{");
        putString(sb, "id", res.getId().toString());
        putString(sb, "bookingType", res.getBookingType().name());
        putString(sb, "roomTypeId", res.getRoomTypeId().toString());
        putNullable(sb, "assignedRoomId", res.getAssignedRoomId());
        putString(sb, "createdByUserId", res.getCreatedByUserId().toString());
        putString(sb, "status", res.getStatus().name());
        putBase64(sb, "guestName", res.getGuest().guestName());
        putBase64(sb, "guestPhone", res.getGuest().guestPhone());
        putBase64Nullable(sb, "guestEmail", res.getGuest().guestEmail());
        putString(sb, "vipGuest", Boolean.toString(res.isVipGuest()));
        putString(sb, "adultCount", Integer.toString(res.getAdultCount()));
        putString(sb, "child6To11Count", Integer.toString(res.getChild6To11Count()));
        putString(sb, "childUnder6Count", Integer.toString(res.getChildUnder6Count()));
        putString(sb, "checkInDate", res.getCheckInDate().toString());
        putString(sb, "checkOutDate", res.getCheckOutDate().toString());
        putNullable(sb, "hourlyStartTime", res.getHourlyStartTime());
        putNullable(sb, "hourlyDurationHours", res.getHourlyDurationHours());
        putString(sb, "depositRequired", res.getDepositRequired().toPlainString());
        putString(sb, "depositPaid", res.getDepositPaid().toPlainString());
        putString(sb, "depositForfeited", Boolean.toString(res.isDepositForfeited()));
        appendPricingSnapshot(sb, res.getSnapshot());
        putString(sb, "createdAt", res.getCreatedAt().toString());
        putNullable(sb, "cancelledAt", res.getCancelledAt());
        putNullable(sb, "noShowAt", res.getNoShowAt());
        putNullable(sb, "actualCheckInTime", res.getActualCheckInTime());
        putNullable(sb, "actualCheckOutTime", res.getActualCheckOutTime());
        putString(sb, "version", Long.toString(res.getVersion()));
        sb.append('}');
        return sb.toString();
    }

    static Reservation decodeReservation(String json) {
        Map<String, String> m = parseFlatJson(json);
        GuestInfo guest = new GuestInfo(
            decodeBase64(m.get("guestName")),
            decodeBase64(m.get("guestPhone")),
            decodeBase64Nullable(m.get("guestEmail"))
        );
        PricingSnapshot snapshot = readPricingSnapshot(m);
        return Reservation.reconstitute(
            UUID.fromString(m.get("id")),
            BookingType.valueOf(m.get("bookingType")),
            UUID.fromString(m.get("roomTypeId")),
            parseNullableUuid(m.get("assignedRoomId")),
            UUID.fromString(m.get("createdByUserId")),
            ReservationStatus.valueOf(m.get("status")),
            guest,
            Boolean.parseBoolean(m.get("vipGuest")),
            Integer.parseInt(m.get("adultCount")),
            Integer.parseInt(m.get("child6To11Count")),
            Integer.parseInt(m.get("childUnder6Count")),
            LocalDate.parse(m.get("checkInDate")),
            LocalDate.parse(m.get("checkOutDate")),
            parseNullableLocalTime(m.get("hourlyStartTime")),
            parseNullableInteger(m.get("hourlyDurationHours")),
            new BigDecimal(m.get("depositRequired")),
            new BigDecimal(m.get("depositPaid")),
            Boolean.parseBoolean(m.get("depositForfeited")),
            snapshot,
            Instant.parse(m.get("createdAt")),
            parseNullableInstant(m.get("cancelledAt")),
            parseNullableInstant(m.get("noShowAt")),
            parseNullableInstant(m.get("actualCheckInTime")),
            parseNullableInstant(m.get("actualCheckOutTime")),
            Long.parseLong(m.get("version"))
        );
    }

    static String encodeCreateStep2(CreateStep2Data data) {
        StringBuilder sb = new StringBuilder("{");
        putString(sb, "depositRequired", data.depositRequired().toPlainString());
        appendPricingSnapshot(sb, data.snapshot());
        putString(sb, "checkInDate", data.checkInDate().toString());
        putString(sb, "effectiveCheckOutDate", data.effectiveCheckOutDate().toString());
        putNullable(sb, "hourlyStartTime", data.hourlyStartTime());
        putNullable(sb, "hourlyDurationHours", data.hourlyDurationHours());
        putString(sb, "adultCount", Integer.toString(data.adultCount()));
        putString(sb, "child6To11Count", Integer.toString(data.child6To11Count()));
        putString(sb, "childUnder6Count", Integer.toString(data.childUnder6Count()));
        sb.append('}');
        return sb.toString();
    }

    static CreateStep2Data decodeCreateStep2(String json) {
        Map<String, String> m = parseFlatJson(json);
        return new CreateStep2Data(
            new BigDecimal(m.get("depositRequired")),
            readPricingSnapshot(m),
            LocalDate.parse(m.get("checkInDate")),
            LocalDate.parse(m.get("effectiveCheckOutDate")),
            parseNullableLocalTime(m.get("hourlyStartTime")),
            parseNullableInteger(m.get("hourlyDurationHours")),
            Integer.parseInt(m.get("adultCount")),
            Integer.parseInt(m.get("child6To11Count")),
            Integer.parseInt(m.get("childUnder6Count"))
        );
    }

    static String encodeCancelStep2(CancelStep2Data data) {
        StringBuilder sb = new StringBuilder("{");
        putString(sb, "refundAmount", data.refundAmount().toPlainString());
        putString(sb, "reservationVersion", Long.toString(data.reservationVersion()));
        sb.append('}');
        return sb.toString();
    }

    static CancelStep2Data decodeCancelStep2(String json) {
        Map<String, String> m = parseFlatJson(json);
        return new CancelStep2Data(
            new BigDecimal(m.get("refundAmount")),
            Long.parseLong(m.get("reservationVersion"))
        );
    }

    static String encodeRescheduleStep2(RescheduleStep2Data data) {
        StringBuilder sb = new StringBuilder("{");
        appendPricingSnapshot(sb, data.newSnapshot());
        putString(sb, "newDepositRequired", data.newDepositRequired().toPlainString());
        putString(sb, "delta", data.delta().toPlainString());
        putString(sb, "reservationVersion", Long.toString(data.reservationVersion()));
        sb.append('}');
        return sb.toString();
    }

    static RescheduleStep2Data decodeRescheduleStep2(String json) {
        Map<String, String> m = parseFlatJson(json);
        return new RescheduleStep2Data(
            readPricingSnapshot(m),
            new BigDecimal(m.get("newDepositRequired")),
            new BigDecimal(m.get("delta")),
            Long.parseLong(m.get("reservationVersion"))
        );
    }

    static String encodeCheckOutStep2(CheckOutStep2Data data) {
        InvoiceDraft draft = data.draft();
        StringBuilder sb = new StringBuilder("{");
        putString(sb, "reservationId", draft.reservationId().toString());
        putString(sb, "roomCharge", draft.roomCharge().toPlainString());
        putString(sb, "holidaySurcharge", draft.holidaySurcharge().toPlainString());
        putString(sb, "earlyCheckInSurcharge", draft.earlyCheckInSurcharge().toPlainString());
        putString(sb, "lateCheckOutSurcharge", draft.lateCheckOutSurcharge().toPlainString());
        putString(sb, "extraAdultSurcharge", draft.extraAdultSurcharge().toPlainString());
        putString(sb, "extraChildSurcharge", draft.extraChildSurcharge().toPlainString());
        putString(sb, "discount", draft.discount().toPlainString());
        putString(sb, "serviceFeeBase", draft.serviceFeeBase().toPlainString());
        putString(sb, "serviceFee", draft.serviceFee().toPlainString());
        putString(sb, "extraServicesTotal", draft.extraServicesTotal().toPlainString());
        putString(sb, "taxableAmount", draft.taxableAmount().toPlainString());
        putString(sb, "vatAmount", draft.vatAmount().toPlainString());
        putString(sb, "totalAmount", draft.totalAmount().toPlainString());
        putString(sb, "depositPaid", draft.depositPaid().toPlainString());
        putString(sb, "amountDue", draft.amountDue().toPlainString());
        putString(sb, "reservationVersion", Long.toString(data.reservationVersion()));
        sb.append('}');
        return sb.toString();
    }

    static CheckOutStep2Data decodeCheckOutStep2(String json) {
        Map<String, String> m = parseFlatJson(json);
        InvoiceDraft draft = new InvoiceDraft(
            UUID.fromString(m.get("reservationId")),
            new BigDecimal(m.get("roomCharge")),
            new BigDecimal(m.get("holidaySurcharge")),
            new BigDecimal(m.get("earlyCheckInSurcharge")),
            new BigDecimal(m.get("lateCheckOutSurcharge")),
            new BigDecimal(m.get("extraAdultSurcharge")),
            new BigDecimal(m.get("extraChildSurcharge")),
            new BigDecimal(m.get("discount")),
            new BigDecimal(m.get("serviceFeeBase")),
            new BigDecimal(m.get("serviceFee")),
            new BigDecimal(m.get("extraServicesTotal")),
            new BigDecimal(m.get("taxableAmount")),
            new BigDecimal(m.get("vatAmount")),
            new BigDecimal(m.get("totalAmount")),
            new BigDecimal(m.get("depositPaid")),
            new BigDecimal(m.get("amountDue"))
        );
        return new CheckOutStep2Data(draft, Long.parseLong(m.get("reservationVersion")));
    }

    private static void appendPricingSnapshot(StringBuilder sb, PricingSnapshot snap) {
        putString(sb, "snap.nightlyRate", snap.nightlyRate().toPlainString());
        putString(sb, "snap.holidays", formatMonthDaySet(snap.holidayDatesInStay()));
        putBase64Nullable(sb, "snap.voucherCode", snap.appliedVoucherCode());
        putNullable(sb, "snap.voucherType", snap.voucherType());
        putNullableBigDecimal(sb, "snap.voucherValue", snap.voucherValue());
        putNullableBigDecimal(sb, "snap.voucherMaxDiscount", snap.voucherMaxDiscount());
        putNullable(sb, "snap.voucherMinNights", snap.voucherMinNights());
        putNullable(sb, "snap.voucherValidFrom", snap.voucherValidFrom());
        putNullable(sb, "snap.voucherValidTo", snap.voucherValidTo());
        putString(sb, "snap.depositRate", snap.depositRatePercent().toPlainString());
        putString(sb, "snap.serviceFeeRate", snap.serviceFeeRatePercent().toPlainString());
        putString(sb, "snap.vatRate", snap.vatRatePercent().toPlainString());
    }

    private static PricingSnapshot readPricingSnapshot(Map<String, String> m) {
        return new PricingSnapshot(
            new BigDecimal(m.get("snap.nightlyRate")),
            parseMonthDaySet(m.get("snap.holidays")),
            decodeBase64Nullable(m.get("snap.voucherCode")),
            parseNullableVoucherType(m.get("snap.voucherType")),
            parseNullableBigDecimal(m.get("snap.voucherValue")),
            parseNullableBigDecimal(m.get("snap.voucherMaxDiscount")),
            parseNullableInteger(m.get("snap.voucherMinNights")),
            parseNullableLocalDate(m.get("snap.voucherValidFrom")),
            parseNullableLocalDate(m.get("snap.voucherValidTo")),
            new BigDecimal(m.get("snap.depositRate")),
            new BigDecimal(m.get("snap.serviceFeeRate")),
            new BigDecimal(m.get("snap.vatRate"))
        );
    }

    private static void appendKeyPrefix(StringBuilder sb, String key) {
        if (sb.length() > 1) {
            sb.append(',');
        }
        sb.append('"').append(key).append("\":");
    }

    private static void putString(StringBuilder sb, String key, String value) {
        appendKeyPrefix(sb, key);
        sb.append('"').append(value).append('"');
    }

    private static void putNullable(StringBuilder sb, String key, Object value) {
        appendKeyPrefix(sb, key);
        if (value == null) {
            sb.append("null");
        } else {
            sb.append('"').append(value).append('"');
        }
    }

    private static void putNullableBigDecimal(StringBuilder sb, String key, BigDecimal value) {
        appendKeyPrefix(sb, key);
        if (value == null) {
            sb.append("null");
        } else {
            sb.append('"').append(value.toPlainString()).append('"');
        }
    }

    private static void putBase64(StringBuilder sb, String key, String value) {
        putString(sb, key, Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static void putBase64Nullable(StringBuilder sb, String key, String value) {
        appendKeyPrefix(sb, key);
        if (value == null) {
            sb.append("null");
        } else {
            sb.append('"')
                .append(Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8)))
                .append('"');
        }
    }

    private static String decodeBase64(String encoded) {
        return new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
    }

    private static String decodeBase64Nullable(String encoded) {
        if (encoded == null) {
            return null;
        }
        return decodeBase64(encoded);
    }

    private static UUID parseNullableUuid(String raw) {
        if (raw == null) {
            return null;
        }
        return UUID.fromString(raw);
    }

    private static LocalDate parseNullableLocalDate(String raw) {
        if (raw == null) {
            return null;
        }
        return LocalDate.parse(raw);
    }

    private static LocalTime parseNullableLocalTime(String raw) {
        if (raw == null) {
            return null;
        }
        return LocalTime.parse(raw);
    }

    private static Integer parseNullableInteger(String raw) {
        if (raw == null) {
            return null;
        }
        return Integer.valueOf(raw);
    }

    private static BigDecimal parseNullableBigDecimal(String raw) {
        if (raw == null) {
            return null;
        }
        return new BigDecimal(raw);
    }

    private static Instant parseNullableInstant(String raw) {
        if (raw == null) {
            return null;
        }
        return Instant.parse(raw);
    }

    private static VoucherType parseNullableVoucherType(String raw) {
        if (raw == null) {
            return null;
        }
        return VoucherType.valueOf(raw);
    }

    private static String formatMonthDaySet(Set<MonthDay> set) {
        TreeSet<MonthDay> sorted = new TreeSet<>(set);
        StringBuilder sb = new StringBuilder();
        for (MonthDay md : sorted) {
            if (sb.length() > 0) {
                sb.append(';');
            }
            sb.append(md);
        }
        return sb.toString();
    }

    private static Set<MonthDay> parseMonthDaySet(String raw) {
        if (raw.isEmpty()) {
            return Set.of();
        }
        String[] parts = raw.split(";");
        Set<MonthDay> result = new HashSet<>(parts.length);
        for (String part : parts) {
            result.add(MonthDay.parse(part));
        }
        return result;
    }

    private static Map<String, String> parseFlatJson(String json) {
        Map<String, String> map = new HashMap<>();
        // PostgreSQL JSONB chuẩn hóa khoảng trắng (`"k": "v", "k2": null`) và đổi thứ tự khóa khi đọc lại bản ghi,
        // nên parser phải chịu được khoảng trắng quanh dấu phân cách.
        String body = json.trim();
        body = body.substring(1, body.length() - 1);
        String[] pairs = body.split(",");
        for (String pair : pairs) {
            int colon = pair.indexOf(':');
            String quotedKey = pair.substring(0, colon).trim();
            String key = quotedKey.substring(1, quotedKey.length() - 1);
            String rawVal = pair.substring(colon + 1).trim();
            if ("null".equals(rawVal)) {
                map.put(key, null);
            } else {
                map.put(key, rawVal.substring(1, rawVal.length() - 1));
            }
        }
        return map;
    }
}
