package com.restaurantos.dto;

import jakarta.validation.constraints.NotBlank;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DTOs cho Order domain.
 * Dùng Java records để gọn, immutable, tương thích Jackson.
 */
public final class OrderDtos {

    private OrderDtos() {}

    // ─── Request ─────────────────────────────────────────────────────────────

    /**
     * Payload POST /api/v1/orders từ Frontend (Waiter POS hoặc Customer Shared Cart gửi bếp).
     */
    public record CreateOrderRequest(
            String tableId,          // UUID của bàn (string từ FE)
            List<OrderItemRequest> items,
            String customerNotes,    // nullable
            String idempotencyKey,   // nullable – FE có thể gửi để idempotent
            Boolean fromSharedCart   // nullable – true khi đơn gửi từ giỏ hàng nhóm của khách (SF-5)
    ) {
        public CreateOrderRequest(
                String tableId,
                List<OrderItemRequest> items,
                String customerNotes,
                String idempotencyKey
        ) {
            this(tableId, items, customerNotes, idempotencyKey, null);
        }
    }

    public record OrderItemRequest(
            String dishId,           // UUID của món
            int quantity,            // >= 1
            String notes,            // nullable – ghi chú riêng cho món
            String allergyNote,      // nullable
            String portionId         // nullable – kích cỡ phần ăn (nếu có)
    ) {
        public OrderItemRequest(String dishId, int quantity, String notes, String allergyNote) {
            this(dishId, quantity, notes, allergyNote, null);
        }
    }

    // ─── Response ────────────────────────────────────────────────────────────

    public record OrderResponse(
            UUID id,
            UUID tableId,
            String orderCode,
            String status,
            Long totalAmount,
            String customerNotes,
            Instant openedAt,
            Instant createdAt,
            List<OrderItemResponse> items
    ) {}

    public record OrderItemResponse(
            UUID id,
            UUID dishId,
            String dishNameSnapshot,
            UUID portionId,
            String portionNameSnapshot,
            int quantity,
            Long unitPrice,
            String status,
            String notes,
            String allergyNote,
            Instant createdAt,
            Instant slaDeadline,
            Instant updatedAt,
            String imageUrl,
            Integer nudgeCount,
            Instant lastNudgedAt,
            Boolean isExpedited
    ) {
        public OrderItemResponse(
                UUID id,
                UUID dishId,
                String dishNameSnapshot,
                UUID portionId,
                String portionNameSnapshot,
                int quantity,
                Long unitPrice,
                String status,
                String notes,
                String allergyNote,
                Instant createdAt,
                Instant slaDeadline,
                Instant updatedAt,
                String imageUrl
        ) {
            this(id, dishId, dishNameSnapshot, portionId, portionNameSnapshot, quantity, unitPrice, status, notes, allergyNote, createdAt, slaDeadline, updatedAt, imageUrl, 0, null, false);
        }

        public OrderItemResponse(
                UUID id,
                UUID dishId,
                String dishNameSnapshot,
                UUID portionId,
                String portionNameSnapshot,
                int quantity,
                Long unitPrice,
                String status,
                String notes,
                String allergyNote,
                Instant createdAt,
                Instant slaDeadline,
                Instant updatedAt
        ) {
            this(id, dishId, dishNameSnapshot, portionId, portionNameSnapshot, quantity, unitPrice, status, notes, allergyNote, createdAt, slaDeadline, updatedAt, null, 0, null, false);
        }
    }

    public record CustomerNudgeResponse(
            UUID orderItemId,
            int nudgeCount,
            Instant lastNudgedAt,
            long cooldownSecondsLeft,
            String message
    ) {}

    // ─── Table Request / Response ─────────────────────────────────────────────

    public record UpdateTableStatusRequest(
            @NotBlank(message = "Trạng thái bàn không được để trống")
            String status
    ) {}

    public record TableResponse(
            UUID id,
            String tableNumber,
            Integer capacity,
            String status,
            UUID currentOrderId,
            UUID zoneId,
            String zoneName,
            Instant occupiedAt
    ) {
        public TableResponse(UUID id, String tableNumber, Integer capacity, String status, UUID currentOrderId) {
            this(id, tableNumber, capacity, status, currentOrderId, null, null, null);
        }
    }

    // ─── Dish Portion Response ────────────────────────────────────────────────

    public record DishPortionResponse(
            UUID id,
            UUID dishId,
            String portionName,
            Long price,
            Boolean isDefault
    ) {}
}
