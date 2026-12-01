package com.restaurantos.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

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
     * Payload POST /api/v1/orders từ Frontend (Waiter gửi bếp).
     */
    public record CreateOrderRequest(
            String tableId,          // UUID của bàn (string từ FE)
            List<OrderItemRequest> items,
            String customerNotes,    // nullable
            String idempotencyKey    // nullable – FE có thể gửi để idempotent
    ) {}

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
            UUID sourceTableId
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
            this(id, dishId, dishNameSnapshot, portionId, portionNameSnapshot, quantity, unitPrice, status, notes, allergyNote, createdAt, slaDeadline, updatedAt, imageUrl, null);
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
            this(id, dishId, dishNameSnapshot, portionId, portionNameSnapshot, quantity, unitPrice, status, notes, allergyNote, createdAt, slaDeadline, updatedAt, null, null);
        }
    }

    // ─── Table Request / Response ─────────────────────────────────────────────

    public record UpdateTableStatusRequest(
            @NotBlank(message = "Trạng thái bàn không được để trống")
            String status
    ) {}

    public record MergedMemberTableInfo(
            UUID tableId,
            String tableNumber,
            Integer capacity,
            String originalStatus
    ) {}

    public record MergeTablesRequest(
            @NotEmpty(message = "Danh sách bàn cần gộp (sourceTableIds) không được để trống")
            List<@NotNull(message = "ID bàn cần gộp không được để trống") UUID> sourceTableIds,
            @NotNull(message = "Bàn chính (targetTableId) không được để trống")
            UUID targetTableId,
            String idempotencyKey
    ) {}

    public record SplitMergedTablesRequest(
            @NotNull(message = "Bàn chính (masterTableId) không được để trống")
            UUID masterTableId,
            @NotEmpty(message = "Danh sách bàn cần tách (memberTableIds) không được để trống")
            List<@NotNull(message = "ID bàn cần tách không được để trống") UUID> memberTableIds,
            String idempotencyKey
    ) {}

    public record TableResponse(
            UUID id,
            String tableNumber,
            Integer capacity,
            String status,
            UUID currentOrderId,
            UUID zoneId,
            String zoneName,
            Instant occupiedAt,
            UUID mergedIntoTableId,
            String mergedIntoTableNumber,
            List<MergedMemberTableInfo> mergedMemberTables
    ) {
        public TableResponse(UUID id, String tableNumber, Integer capacity, String status, UUID currentOrderId) {
            this(id, tableNumber, capacity, status, currentOrderId, null, null, null, null, null, null);
        }

        public TableResponse(
                UUID id,
                String tableNumber,
                Integer capacity,
                String status,
                UUID currentOrderId,
                UUID zoneId,
                String zoneName,
                Instant occupiedAt
        ) {
            this(id, tableNumber, capacity, status, currentOrderId, zoneId, zoneName, occupiedAt, null, null, null);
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
