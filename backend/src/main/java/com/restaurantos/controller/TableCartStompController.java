package com.restaurantos.controller;

import com.restaurantos.dto.CartDtos;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.service.TableCartService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Controller
@RequiredArgsConstructor
@Slf4j
public class TableCartStompController {

    private final TableCartService tableCartService;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    /**
     * @MessageMapping("/table/{tableId}/cart/action")
     * Xử lý frame STOMP SEND từ client tới /app/table/{tableId}/cart/action:
     * - Tiếp nhận các thao tác: ADD_ITEM, UPDATE_QTY, UPDATE_NOTE, UPDATE_CUSTOMER_NOTES,
     *   UPDATE_ALLERGY_NOTE, REMOVE_ITEM, LOCK_SUBMIT, UNLOCK_SUBMIT, CLEAR.
     * - Tự động broadcast giỏ hàng cập nhật tới /topic/table/{tableId}/cart (<50ms).
     * - Khi xảy ra lỗi 4xx/409/423 (ví dụ giỏ đang khóa submit, món hết hàng, số lượng sai),
     *   gửi frame phản hồi lỗi về /topic/table/{tableId}/cart/errors để client xử lý (SF-8).
     */
    @MessageMapping("/table/{tableId}/cart/action")
    public void handleCartAction(
            @DestinationVariable String tableId,
            @Payload CartDtos.CartActionRequest request) {
        try {
            UUID tableUuid = UUID.fromString(tableId);
            tableCartService.applyAction(tableUuid, request);
        } catch (Exception ex) {
            log.warn("Lỗi xử lý action giỏ hàng bàn {}: {}", tableId, ex.getMessage());
            publishActionError(tableId, request, ex);
        }
    }

    private void publishActionError(String tableId, CartDtos.CartActionRequest request, Exception ex) {
        SimpMessagingTemplate template = messagingTemplateProvider != null
                ? messagingTemplateProvider.getIfAvailable()
                : null;
        if (template == null || tableId == null || tableId.isBlank()) {
            return;
        }

        int status = 400;
        String errorCode = "CART_ACTION_ERROR";
        String message = "Không thể thực hiện thao tác giỏ hàng";

        if (ex instanceof ResponseStatusException rse) {
            status = rse.getStatusCode().value();
            errorCode = rse.getStatusCode().toString();
            if (rse.getReason() != null && !rse.getReason().isBlank()) {
                message = rse.getReason();
            }
        } else if (ex instanceof BusinessException be) {
            status = be.getStatus().value();
            errorCode = be.getErrorCode();
            message = be.getMessage();
        } else if (ex instanceof IllegalArgumentException) {
            status = 400;
            errorCode = "INVALID_ARGUMENT";
            message = "Tham số thao tác giỏ hàng không hợp lệ";
        } else {
            status = 500;
            errorCode = "INTERNAL_ERROR";
        }

        try {
            Map<String, Object> errorPayload = new LinkedHashMap<>();
            errorPayload.put("action", request != null ? request.action() : null);
            errorPayload.put("deviceId", request != null ? request.deviceId() : null);
            errorPayload.put("actorName", request != null ? request.actorName() : null);
            errorPayload.put("idempotencyKey", request != null ? request.idempotencyKey() : null);
            errorPayload.put("status", status);
            errorPayload.put("code", errorCode);
            errorPayload.put("message", message);
            errorPayload.put("timestamp", Instant.now().toString());
            template.convertAndSend("/topic/table/" + tableId.trim() + "/cart/errors", errorPayload);
        } catch (Exception sendEx) {
            log.warn("Không thể gửi frame lỗi giỏ hàng bàn {}: {}", tableId, sendEx.getMessage());
        }
    }
}
