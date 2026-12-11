package com.team12.hms.domain.reservation;

import com.hms.domain.exception.ValidationException;

/** Legacy value type backed by the shared BR-09 rules. */
public record GuestInfo(String fullName, String phone, String email) {
    public GuestInfo {
        try {
            var guest = new com.hms.domain.model.GuestInfo(fullName, phone, email);
            fullName = guest.guestName();
            phone = guest.guestPhone();
            email = guest.guestEmail();
        } catch (ValidationException ex) {
            throw new IllegalArgumentException(ex.getMessage(), ex);
        }
    }
}
