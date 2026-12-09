package com.hms.domain.common;

import java.time.ZoneId;

/**
 * BR-06: Múi giờ nghiệp vụ chính thức Asia/Ho_Chi_Minh (UTC+7).
 */
public final class BusinessZone {
    public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private BusinessZone() {}
}
