package com.team12.hms.web.controller;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.InvalidConfigException;

import java.util.regex.Pattern;

final class IdempotencyKeyHeader {
    private static final Pattern UUID_KEY =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private IdempotencyKeyHeader() {}

    static void requireUuid(String key) {
        if (key == null || key.isBlank()) {
            throw new InvalidConfigException(ErrorCode.MISSING_IDEMPOTENCY_KEY, "Thiếu Idempotency-Key bắt buộc");
        }
        if (!UUID_KEY.matcher(key).matches()) {
            throw new InvalidConfigException(ErrorCode.MISSING_IDEMPOTENCY_KEY,
                    "Idempotency-Key phải là UUID (OpenAPI: format uuid)");
        }
    }
}
