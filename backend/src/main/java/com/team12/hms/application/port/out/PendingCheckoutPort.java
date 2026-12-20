package com.team12.hms.application.port.out;

import java.util.UUID;

public interface PendingCheckoutPort {
    boolean existsForReservation(UUID reservationId);
}
