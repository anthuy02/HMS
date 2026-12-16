package com.team12.hms.application.port.out;

import java.util.Optional;

/**
 * Dữ liệu bổ sung được chốt cùng phản hồi Idempotency-Key lần đầu (BR-90), để replay trả đúng nội dung lần đầu
 * kể cả khi dữ liệu tham chiếu (ví dụ tên hạng phòng) đã đổi sau đó.
 */
public interface IdempotentResponseMetaPort {
    /** Tên hạng phòng tại thời điểm tạo đơn; rỗng nếu chưa được chốt cho khóa này. */
    Optional<String> frozenRoomTypeName(String idempotencyKey);
}
