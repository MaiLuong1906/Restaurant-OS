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
            long version,
            String customerNotes,
            String tableAllergyNote,
            UUID lastSubmittedOrderId
    ) {
        public TableCartDto(
                UUID tableId,
                List<CartItemDto> items,
                Long totalAmount,
                boolean isSubmitLocked,
                String submitLockedBy,
                Instant submitLockExpiresAt,
                long version
        ) {
            this(tableId, items, totalAmount, isSubmitLocked, submitLockedBy, submitLockExpiresAt, version, "", "", null);
        }
    }

    public record CartActionRequest(
            String action, // ADD_ITEM, UPDATE_QTY, UPDATE_NOTE, UPDATE_CUSTOMER_NOTES, UPDATE_ALLERGY_NOTE, REMOVE_ITEM, LOCK_SUBMIT, UNLOCK_SUBMIT, CLEAR
            String itemKey,
            CartItemDto item,
            Integer delta,
            String deviceId,
            String actorName,
            String idempotencyKey,
            String notes,
            String customerNotes,
            String tableAllergyNote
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
            this(action, itemKey, item, delta, deviceId, actorName, idempotencyKey, null, null, null);
        }

        public CartActionRequest(
                String action,
                String itemKey,
                CartItemDto item,
                Integer delta,
                String deviceId,
                String actorName,
                String idempotencyKey,
                String notes
        ) {
            this(action, itemKey, item, delta, deviceId, actorName, idempotencyKey, notes, null, null);
        }
    }
}
