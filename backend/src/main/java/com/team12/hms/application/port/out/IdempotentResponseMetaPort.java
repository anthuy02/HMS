package com.team12.hms.application.port.out;

import java.util.Optional;

/**
 * Đọc dữ liệu bổ sung đã được chốt cùng phản hồi Idempotency-Key lần đầu (BR-90), để replay trả đúng nội dung lần đầu
 * kể cả khi dữ liệu tham chiếu (ví dụ tên hạng phòng) đã đổi sau đó. Việc chốt được thực hiện nguyên tử cùng lúc đánh dấu
 * hoàn tất (xem {@code RoomNameFreezingIdempotencyStore}).
 */
public interface IdempotentResponseMetaPort {
    /** Tên hạng phòng đã chốt cho khóa này; rỗng nếu bản ghi chưa hoàn tất hoặc không có tên. */
    Optional<String> frozenRoomTypeName(String idempotencyKey);
}
