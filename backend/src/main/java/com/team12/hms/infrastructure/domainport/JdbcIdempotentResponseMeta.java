package com.team12.hms.infrastructure.domainport;

import com.team12.hms.application.port.out.IdempotentResponseMetaPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * Đọc tên hạng phòng đã chốt trong {@code idempotency_records.response_body_json} (khóa {@code roomTypeNameB64}),
 * do {@link RoomNameFreezingIdempotencyStore} ghi cùng lúc đánh dấu hoàn tất. Domain đọc phản hồi replay bằng parser
 * phẳng nên bỏ qua khóa này.
 */
@Component
public class JdbcIdempotentResponseMeta implements IdempotentResponseMetaPort {
    private static final String KEY = RoomNameFreezingIdempotencyStore.NAME_KEY;
    private final JdbcTemplate jdbc;

    public JdbcIdempotentResponseMeta(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Override
    public Optional<String> frozenRoomTypeName(String key) {
        List<String> rows = jdbc.query(
                "SELECT response_body_json ->> '" + KEY + "' FROM idempotency_records "
                        + "WHERE idempotency_key = ? AND response_status IS NOT NULL",
                (rs, i) -> rs.getString(1), key);
        if (rows.isEmpty() || rows.get(0) == null) return Optional.empty();
        return Optional.of(new String(Base64.getDecoder().decode(rows.get(0)), StandardCharsets.UTF_8));
    }
}
