package com.team12.hms.application.port.out;

import java.util.Optional;

/**
 * Dữ liệu bổ sung được chốt cùng phản hồi Idempotency-Key lần đầu (BR-90), để replay trả đúng nội dung lần đầu
 * kể cả khi dữ liệu tham chiếu (ví dụ tên hạng phòng) đã đổi sau đó.
 */
public interface IdempotentResponseMetaPort {
    /** Tên hạng phòng đã chốt cho khóa này; rỗng nếu chưa chốt hoặc bản ghi chưa hoàn tất. */
    Optional<String> frozenRoomTypeName(String idempotencyKey);

    /**
     * Chốt tên hạng phòng vào phản hồi đã hoàn tất của khóa này. Chỉ ghi nếu bản ghi đã có {@code response_status} và
     * chưa có tên chốt, nên gọi lặp lại (replay) không đổi giá trị lần đầu.
     */
    void freezeRoomTypeName(String idempotencyKey, String roomTypeName);
}
