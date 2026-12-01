package com.restaurantos.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class CartDtos {

    public record CartItemDto(
            String itemKey,
            UUID dishId,
            String dishName,
            UUID portionId,
            String portionName,
            Long unitPrice,
            int quantity,
            String notes,
            String modifiers,
            String addedByDeviceId,
            String addedByName,
            Instant addedAt
    ) {}

    public record TableCartDto(
            UUID tableId,
            List<CartItemDto> items,
            Long totalAmount,
            boolean isSubmitLocked,
            String submitLockedBy,
            Instant submitLockExpiresAt,
            long version
    ) {}

    public record CartActionRequest(
            String action, // ADD_ITEM, UPDATE_QTY, UPDATE_NOTE, REMOVE_ITEM, LOCK_SUBMIT, UNLOCK_SUBMIT, CLEAR
            String itemKey,
            CartItemDto item,
            Integer delta,
            String deviceId,
            String actorName,
            String idempotencyKey,
            String notes
    ) {
        public CartActionRequest(
                String action,
                String itemKey,
                CartItemDto item,
                Integer delta,
                String deviceId,
                String actorName,
                String idempotencyKey
        ) {
            this(action, itemKey, item, delta, deviceId, actorName, idempotencyKey, null);
        }
    }
}
