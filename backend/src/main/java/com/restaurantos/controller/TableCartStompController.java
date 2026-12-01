package com.restaurantos.controller;

import com.restaurantos.dto.CartDtos;
import com.restaurantos.service.TableCartService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

import java.util.UUID;

@Controller
@RequiredArgsConstructor
@Slf4j
public class TableCartStompController {

    private final TableCartService tableCartService;

    /**
     * @MessageMapping("/table/{tableId}/cart/action")
     * Xử lý frame STOMP SEND từ client tới /app/table/{tableId}/cart/action:
     * - Tiếp nhận các thao tác: ADD_ITEM, UPDATE_QTY, REMOVE_ITEM, LOCK_SUBMIT, UNLOCK_SUBMIT, CLEAR.
     * - Tự động broadcast giỏ hàng cập nhật tới /topic/table/{tableId}/cart (<50ms).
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
        }
    }
}
