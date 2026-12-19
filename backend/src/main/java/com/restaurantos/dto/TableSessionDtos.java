package com.restaurantos.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public class TableSessionDtos {

    public record TableSessionStatusResponse(
            UUID tableId,
            String tableNumber,
            String tableStatus,
            boolean hasActiveSession,
            boolean isHost,
            String sessionPin,
            boolean requiresPin,
            long lockoutSecondsLeft
    ) {
        public TableSessionStatusResponse(
                UUID tableId,
                String tableNumber,
                String tableStatus,
                boolean hasActiveSession,
                boolean isHost,
                String sessionPin,
                boolean requiresPin
        ) {
            this(tableId, tableNumber, tableStatus, hasActiveSession, isHost, sessionPin, requiresPin, 0L);
        }
    }

    public record JoinTableSessionRequest(
            @NotBlank(message = "Mã PIN không được để trống")
            @Size(min = 4, max = 4, message = "Mã PIN bắt buộc phải gồm 4 chữ số")
            @Pattern(regexp = "^[0-9]{4}$", message = "Mã PIN phải là 4 chữ số")
            String pin,

            String deviceId,

            String customerName
    ) {}

    public record JoinTableSessionResponse(
            boolean success,
            UUID tableId,
            String tableNumber,
            String sessionToken,
            String assignedName,
            String message
    ) {
        public JoinTableSessionResponse(
                boolean success,
                UUID tableId,
                String tableNumber,
                String sessionToken,
                String message
        ) {
            this(success, tableId, tableNumber, sessionToken, null, message);
        }
    }
}
