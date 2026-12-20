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
            String portionId,        // nullable – kích cỡ phần ăn (nếu có)
            List<String> selectedOptionIds, // nullable – danh sách ID option/topping đã chọn để BE tính phụ thu VND
            String sourceTableId     // nullable – UUID bàn thực tế đã thêm món vào giỏ chung (dùng khi tách bàn)
    ) {
        public OrderItemRequest(String dishId, int quantity, String notes, String allergyNote) {
            this(dishId, quantity, notes, allergyNote, null, null, null);
        }

        public OrderItemRequest(String dishId, int quantity, String notes, String allergyNote, String portionId) {
            this(dishId, quantity, notes, allergyNote, portionId, null, null);
        }

        public OrderItemRequest(
                String dishId,
                int quantity,
                String notes,
                String allergyNote,
                String portionId,
                List<String> selectedOptionIds
        ) {
            this(dishId, quantity, notes, allergyNote, portionId, selectedOptionIds, null);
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
            Boolean isExpedited,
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
                String imageUrl,
                Integer nudgeCount,
                Instant lastNudgedAt,
                Boolean isExpedited
        ) {
            this(id, dishId, dishNameSnapshot, portionId, portionNameSnapshot, quantity, unitPrice, status, notes, allergyNote, createdAt, slaDeadline, updatedAt, imageUrl, nudgeCount, lastNudgedAt, isExpedited, null);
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
                Instant updatedAt,
                String imageUrl
        ) {
            this(id, dishId, dishNameSnapshot, portionId, portionNameSnapshot, quantity, unitPrice, status, notes, allergyNote, createdAt, slaDeadline, updatedAt, imageUrl, 0, null, false, null);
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
            this(id, dishId, dishNameSnapshot, portionId, portionNameSnapshot, quantity, unitPrice, status, notes, allergyNote, createdAt, slaDeadline, updatedAt, null, 0, null, false, null);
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

    public record TableLayoutCoordinates(
            Integer x,
            Integer y,
            Integer width,
            Integer height,
            String shape,
            Integer rotation
    ) {
        public static TableLayoutCoordinates defaultCoordinates() {
            return new TableLayoutCoordinates(0, 0, 80, 80, "RECTANGLE", 0);
        }
    }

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
            List<MergedMemberTableInfo> mergedMemberTables,
            String qrCodeToken,
            TableLayoutCoordinates layoutCoordinates
    ) {
        public TableResponse(UUID id, String tableNumber, Integer capacity, String status, UUID currentOrderId) {
            this(id, tableNumber, capacity, status, currentOrderId, null, null, null, null, null, null, null, null);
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
            this(id, tableNumber, capacity, status, currentOrderId, zoneId, zoneName, occupiedAt, null, null, null, null, null);
        }

        public TableResponse(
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
            this(id, tableNumber, capacity, status, currentOrderId, zoneId, zoneName, occupiedAt,
                    mergedIntoTableId, mergedIntoTableNumber, mergedMemberTables, null, null);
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
