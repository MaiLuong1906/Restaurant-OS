package com.restaurantos.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.UUID;

/**
 * Hợp đồng sự kiện STOMP thống nhất trên kênh /topic/table/{tableId}/orders
 * dùng chung cho tiến độ chế biến món (UC04) và thông báo hoàn tất thanh toán (UC05).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TableOrderRealtimeEvent(
        String type,
        UUID tableId,
        UUID orderId,
        String orderCode,
        UUID itemId,
        String status,
        String billCode,
        Long finalAmount,
        String paymentMethod,
        Instant timestamp
) {
    public static final String TYPE_ITEM_STATUS_UPDATED = "ORDER_ITEM_STATUS_UPDATED";
    public static final String TYPE_ORDER_PAID = "ORDER_PAID";

    public static String topicForTable(UUID tableId) {
        return "/topic/table/" + tableId + "/orders";
    }

    public static TableOrderRealtimeEvent itemStatusUpdated(
            UUID tableId,
            UUID orderId,
            String orderCode,
            UUID itemId,
            String status,
            Instant timestamp
    ) {
        return itemStatusUpdated(tableId, orderId, orderCode, itemId, status, null, timestamp);
    }

    public static TableOrderRealtimeEvent itemStatusUpdated(
            UUID tableId,
            UUID orderId,
            String orderCode,
            UUID itemId,
            String status,
            Long updatedOrderTotal,
            Instant timestamp
    ) {
        return new TableOrderRealtimeEvent(
                TYPE_ITEM_STATUS_UPDATED,
                tableId,
                orderId,
                orderCode,
                itemId,
                status,
                null,
                updatedOrderTotal,
                null,
                timestamp != null ? timestamp : Instant.now()
        );
    }

    public static TableOrderRealtimeEvent orderPaid(
            UUID tableId,
            UUID orderId,
            String orderCode,
            String billCode,
            Long finalAmount,
            String paymentMethod,
            Instant timestamp
    ) {
        return new TableOrderRealtimeEvent(
                TYPE_ORDER_PAID,
                tableId,
                orderId,
                orderCode,
                null,
                "PAID",
                billCode,
                finalAmount,
                paymentMethod,
                timestamp != null ? timestamp : Instant.now()
        );
    }
}
