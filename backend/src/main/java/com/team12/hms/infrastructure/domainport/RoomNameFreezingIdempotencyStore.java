package com.team12.hms.infrastructure.domainport;

import com.hms.domain.port.IdempotencyCheckResult;
import com.hms.domain.port.IdempotencyStore;
import com.hms.domain.port.RoomTypeRepository;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chốt tên hạng phòng vào phản hồi idempotency (BR-90) NGAY TRONG {@code saveCompletedResponse}: cùng câu lệnh, cùng
 * giao dịch với việc đánh dấu hoàn tất, và khi giao dịch này vẫn đang giữ khóa {@code room_types} nên không ai đổi tên
 * được giữa lúc tra cứu và lúc commit. Vì vậy không tồn tại trạng thái "đã hoàn tất nhưng chưa chốt tên", kể cả khi giao
 * dịch ngoài lỗi sau đó. Các phương thức còn lại ủy quyền nguyên vẹn cho adapter của PR #21.
 */
public class RoomNameFreezingIdempotencyStore implements IdempotencyStore {
    public static final String NAME_KEY = "roomTypeNameB64";
    private static final Pattern ROOM_TYPE_ID = Pattern.compile("\"roomTypeId\"\\s*:\\s*\"([0-9a-fA-F-]{36})\"");

    private final IdempotencyStore delegate;
    private final RoomTypeRepository roomTypes;

    public RoomNameFreezingIdempotencyStore(IdempotencyStore delegate, RoomTypeRepository roomTypes) {
        this.delegate = delegate;
        this.roomTypes = roomTypes;
    }

    @Override
    public void saveCompletedResponse(String key, int httpStatus, String responseJson) {
        delegate.saveCompletedResponse(key, httpStatus, withRoomTypeName(responseJson));
    }

    private String withRoomTypeName(String json) {
        if (json == null || json.contains("\"" + NAME_KEY + "\"")) return json;
        Matcher m = ROOM_TYPE_ID.matcher(json);
        int end = json.lastIndexOf('}');
        if (!m.find() || end < 0) return json;
        Optional<String> name = roomTypes.findById(java.util.UUID.fromString(m.group(1)))
                .map(com.hms.domain.model.RoomType::getName);
        if (name.isEmpty()) return json;
        String b64 = Base64.getEncoder().encodeToString(name.get().getBytes(StandardCharsets.UTF_8));
        return json.substring(0, end) + ",\"" + NAME_KEY + "\":\"" + b64 + "\"" + json.substring(end);
    }

    @Override public IdempotencyCheckResult checkAndLock(String key, String requestHash, Instant lockedTimestamp, Instant now) {
        return delegate.checkAndLock(key, requestHash, lockedTimestamp, now);
    }
    @Override public void saveInProgressData(String key, String dataJson) { delegate.saveInProgressData(key, dataJson); }
    @Override public void markIncomplete(String key) { delegate.markIncomplete(key); }
    @Override public boolean isPending(String key) { return delegate.isPending(key); }
    @Override public boolean hasLiveRecord(String key, Instant now) { return delegate.hasLiveRecord(key, now); }
}
