package com.team12.hms.qa;

import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.fail;

/**
 * Đọc và thực thi {@code ../e2e-tests/qa/sql/qa02_db_invariants.sql} để kiểm tra bất biến DB cuối I1–I8.
 */
public final class DbInvariants {

    public record Violation(String invariantId, String entityId, String detail) {
        @Override
        public String toString() {
            return "[" + invariantId + "] entity=" + entityId + " | " + detail;
        }
    }

    private static volatile String cachedSql;

    private DbInvariants() {
    }

    public static Path resolveSqlPath() {
        Path fromBackend = Path.of("..", "e2e-tests", "qa", "sql", "qa02_db_invariants.sql").normalize();
        if (Files.exists(fromBackend)) {
            return fromBackend;
        }
        Path fromRoot = Path.of("e2e-tests", "qa", "sql", "qa02_db_invariants.sql").normalize();
        if (Files.exists(fromRoot)) {
            return fromRoot;
        }
        throw new IllegalStateException("Không tìm thấy file SQL bất biến: " + fromBackend.toAbsolutePath());
    }

    public static String loadSql() {
        if (cachedSql == null) {
            try {
                cachedSql = Files.readString(resolveSqlPath(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IllegalStateException("Lỗi đọc file SQL bất biến", e);
            }
        }
        return cachedSql;
    }

    public static List<Violation> findViolations(JdbcTemplate jdbc) {
        return jdbc.query(loadSql(), (rs, rowNum) -> new Violation(
                rs.getString("invariant_id"),
                rs.getString("entity_id"),
                rs.getString("detail")
        ));
    }

    public static void assertNone(JdbcTemplate jdbc) {
        assertNone(jdbc, "");
    }

    public static void assertNone(JdbcTemplate jdbc, String context) {
        List<Violation> violations = findViolations(jdbc);
        if (!violations.isEmpty()) {
            String header = context == null || context.isBlank()
                    ? "Phát hiện " + violations.size() + " vi phạm bất biến DB:"
                    : "Phát hiện " + violations.size() + " vi phạm bất biến DB (" + context + "):";
            String details = violations.stream()
                    .map(Violation::toString)
                    .collect(Collectors.joining("\n  - ", "\n  - ", ""));
            fail(header + details);
        }
    }
}
