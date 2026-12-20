package com.restaurantos.dto.reservation;

import com.restaurantos.enums.DepositMethod;
import com.restaurantos.enums.ReservationStatus;
import com.restaurantos.enums.TableStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * DTO phản hồi chuẩn cho đơn đặt bàn (UC_CASH_01 & UC_CASH_02).
 */
public record ReservationResponse(
        UUID id,
        UUID tableId,
        String tableNumber,
        Integer tableCapacity,
        TableStatus tableStatus,
        String qrCodeToken,
        UUID zoneId,
        String zoneName,
        String customerName,
        String customerPhone,
        Integer guestCount,
        Instant reservationTime,
        Long depositAmount,
        DepositMethod depositMethod,
        ReservationStatus status,
        String notes,
        String source,
        UUID createdBy,
        Instant checkedInAt,
        Instant cancelledAt,
        String cancelReason,
        Instant createdAt,
        Instant updatedAt,
        String customerEmail,
        String shortCode
) {
    /** Backward-compatible constructor without email confirmation fields. */
    public ReservationResponse(
            UUID id, UUID tableId, String tableNumber, Integer tableCapacity,
            TableStatus tableStatus, String qrCodeToken, UUID zoneId, String zoneName,
            String customerName, String customerPhone, Integer guestCount,
            Instant reservationTime, Long depositAmount, DepositMethod depositMethod,
            ReservationStatus status, String notes, String source, UUID createdBy,
            Instant checkedInAt, Instant cancelledAt, String cancelReason,
            Instant createdAt, Instant updatedAt) {
        this(id, tableId, tableNumber, tableCapacity, tableStatus, qrCodeToken,
                zoneId, zoneName, customerName, customerPhone, guestCount,
                reservationTime, depositAmount, depositMethod, status, notes, source,
                createdBy, checkedInAt, cancelledAt, cancelReason, createdAt, updatedAt,
                null, null);
    }
}
