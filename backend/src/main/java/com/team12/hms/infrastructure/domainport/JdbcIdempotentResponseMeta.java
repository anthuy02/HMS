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
 * Chốt tên hạng phòng vào {@code idempotency_records.response_body_json} (khóa {@code roomTypeNameB64}) bằng nối
 * jsonb, không đổi schema và không đụng adapter idempotency của PR #21. Chạy trong giao dịch hiện tại của caller
 * (xem {@code ReservationAppService.createReservation}, nơi advisory lock của khóa vẫn đang được giữ).
 * Domain đọc phản hồi replay bằng parser phẳng nên bỏ qua khóa lạ này.
 */
@Component
public class JdbcIdempotentResponseMeta implements IdempotentResponseMetaPort {
    private static final String KEY = "roomTypeNameB64";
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

    @Override
    public void freezeRoomTypeName(String key, String roomTypeName) {
        if (roomTypeName == null) return;
        String b64 = Base64.getEncoder().encodeToString(roomTypeName.getBytes(StandardCharsets.UTF_8));
        jdbc.update("UPDATE idempotency_records SET response_body_json = response_body_json "
                        + "|| jsonb_build_object('" + KEY + "', CAST(? AS text)) "
                        + "WHERE idempotency_key = ? AND response_status IS NOT NULL "
                        + "AND NOT jsonb_exists(response_body_json, '" + KEY + "')",
                b64, key);
    }
}
