package com.restaurantos.dto.reservation;

import com.restaurantos.enums.ReservationStatus;

import java.time.Instant;

/**
 * Masked reservation view returned to whoever holds the manage-link token
 * from the confirmation email. Name, phone and email are partially hidden
 * so a forwarded link does not expose the guest's full contact details.
 */
public record PublicReservationResponse(
        String shortCode,
        String maskedCustomerName,
        String maskedCustomerPhone,
        String maskedCustomerEmail,
        String tableNumber,
        String zoneName,
        Integer guestCount,
        Instant reservationTime,
        ReservationStatus status,
        Instant manageTokenExpiresAt
) {}
