package com.restaurantos.dto.reservation;

import jakarta.validation.constraints.NotBlank;

public record GuestCancelReservationRequest(
        @NotBlank(message = "Mã đặt bàn không được để trống")
        String bookingCode,

        @NotBlank(message = "Số điện thoại không được để trống")
        String phone,

        String reason
) {
}
