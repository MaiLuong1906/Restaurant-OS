package com.restaurantos.dto.reservation;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

/**
 * Payload for a guest rescheduling their own reservation through the
 * manage-link token from the confirmation email.
 */
public record RescheduleReservationRequest(
        @NotNull(message = "Thời gian đặt bàn mới không được để trống")
        @Future(message = "Thời gian đặt bàn mới phải ở tương lai")
        Instant newReservationTime
) {}
