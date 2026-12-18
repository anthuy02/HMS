package com.team12.hms.application.port.in;

import java.util.Map;
import java.util.UUID;

public interface StayUseCase {
    Map<String, Object> checkOut(UUID resId);
}
