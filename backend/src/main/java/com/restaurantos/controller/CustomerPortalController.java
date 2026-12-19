package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.BillingDtos;
import com.restaurantos.dto.CartDtos;
import com.restaurantos.dto.CustomerSupportDtos;
import com.restaurantos.dto.OrderDtos;
import com.restaurantos.dto.ReviewDtos;
import com.restaurantos.dto.TableSessionDtos;
import com.restaurantos.security.CustomerTableAuthService;
import com.restaurantos.service.BillingService;
import com.restaurantos.service.CustomerSupportService;
import com.restaurantos.service.OrderService;
import com.restaurantos.service.ReviewService;
import com.restaurantos.service.TableCartService;
import com.restaurantos.service.TableSessionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customer")
@RequiredArgsConstructor
@Slf4j
public class CustomerPortalController {

    private final OrderService orderService;
    private final TableSessionService tableSessionService;
    private final TableCartService tableCartService;
    private final CustomerTableAuthService customerTableAuthService;
    private final CustomerSupportService customerSupportService;
    private final BillingService billingService;
    private final ReviewService reviewService;

    /**
     * POST /api/v1/customer/orders/items/{itemId}/nudge
     * Khách giục bếp cho món ăn đang chờ (WAITING) khi đã quá thời hạn chế biến dự kiến (SLA) của món, cooldown 5 phút.
     */
    @PostMapping("/orders/items/{itemId}/nudge")
    public ResponseEntity<ApiResponse<OrderDtos.CustomerNudgeResponse>> nudgeOrderItem(
            @PathVariable String itemId,
            @RequestHeader(value = "X-Table-Token", required = false) String tableToken) {
        if (tableToken == null || tableToken.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Yêu cầu mã QR bàn hợp lệ (X-Table-Token) để giục bếp");
        }

        UUID uuid = parseUuid(itemId, "itemId");
        OrderDtos.CustomerNudgeResponse response = orderService.nudgeOrderItem(uuid, tableToken);
        return ResponseEntity.ok(ApiResponse.success(response, response.message()));
    }

    /**
     * GET /api/v1/customer/tables/{tableId}/session-status
     * Kiểm tra trạng thái phiên bàn:
     * - Trả về hasActiveSession, isHost, sessionPin (nếu là Host).
     */
    @GetMapping("/tables/{tableId}/session-status")
    public ResponseEntity<ApiResponse<TableSessionDtos.TableSessionStatusResponse>> getTableSessionStatus(
            @PathVariable String tableId,
            @RequestParam(required = false) String deviceId,
            @RequestHeader(value = "X-Table-Token", required = false) String tableToken) {
        UUID uuid = parseUuid(tableId, "tableId");
        TableSessionDtos.TableSessionStatusResponse status =
                tableSessionService.getSessionStatus(uuid, deviceId, tableToken);
        return ResponseEntity.ok(ApiResponse.success(status));
    }

    /**
     * POST /api/v1/customer/tables/{tableId}/join-session
     * Khách thứ 2 quét QR nhập mã PIN 4 số của Host để tham gia giỏ hàng nhóm.
     */
    @PostMapping("/tables/{tableId}/join-session")
    public ResponseEntity<ApiResponse<TableSessionDtos.JoinTableSessionResponse>> joinTableSession(
            @PathVariable String tableId,
            @Valid @RequestBody TableSessionDtos.JoinTableSessionRequest request,
            @RequestHeader(value = "X-Table-Token", required = false) String tableToken) {
        UUID uuid = parseUuid(tableId, "tableId");
        TableSessionDtos.JoinTableSessionResponse response =
                tableSessionService.joinSession(uuid, request, tableToken);
        return ResponseEntity.ok(ApiResponse.success(response, response.message()));
    }

    /**
     * GET /api/v1/customer/tables/{tableId}/cart
     * Lấy snapshot giỏ hàng nhóm (Reconnect REST Sync khi rớt mạng/reload - AC-06).
     */
    @GetMapping("/tables/{tableId}/cart")
    public ResponseEntity<ApiResponse<CartDtos.TableCartDto>> getTableCart(
            @PathVariable String tableId,
            @RequestHeader(value = "X-Table-Token", required = false) String tableToken) {
        UUID uuid = parseUuid(tableId, "tableId");
        customerTableAuthService.verifyCanViewOrder(uuid, tableToken, null);
        CartDtos.TableCartDto cart = tableCartService.getCart(uuid);
        return ResponseEntity.ok(ApiResponse.success(cart));
    }

    /**
     * POST /api/v1/customer/tables/{tableId}/cart/action
     * Fallback REST API thực hiện thao tác giỏ hàng khi client không dùng STOMP trực tiếp.
     */
    @PostMapping("/tables/{tableId}/cart/action")
    public ResponseEntity<ApiResponse<CartDtos.TableCartDto>> applyCartAction(
            @PathVariable String tableId,
            @Valid @RequestBody CartDtos.CartActionRequest request,
            @RequestHeader(value = "X-Table-Token", required = false) String tableToken) {
        UUID uuid = parseUuid(tableId, "tableId");
        customerTableAuthService.verifyCanCreateOrder(tableId, tableToken, null);
        CartDtos.TableCartDto updated = tableCartService.applyAction(uuid, request);
        return ResponseEntity.ok(ApiResponse.success(updated));
    }

    /**
     * POST /api/v1/customer/tables/{tableId}/call-staff
     * Khách hàng gọi nhân viên hỗ trợ tại bàn (xác thực X-Table-Token, cooldown 60s/bàn, idempotent).
     */
    @PostMapping("/tables/{tableId}/call-staff")
    public ResponseEntity<ApiResponse<CustomerSupportDtos.CallStaffResponse>> callStaff(
            @PathVariable String tableId,
            @Valid @RequestBody(required = false) CustomerSupportDtos.CallStaffRequest request,
            @RequestHeader(value = "X-Table-Token", required = false) String tableToken,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey) {
        UUID uuid = parseUuid(tableId, "tableId");
        CustomerSupportDtos.CallStaffResponse response =
                customerSupportService.callStaff(uuid, tableToken, idempotencyKey, request);
        return ResponseEntity.ok(ApiResponse.success(response, response.message()));
    }

    /**
     * POST /api/v1/customer/orders/{orderId}/request-payment
     * Khách hàng yêu cầu thanh toán tại bàn (chuyển SERVING -> BILLING, sinh VietQR NAPAS động, báo POS & Waiter).
     */
    @PostMapping("/orders/{orderId}/request-payment")
    public ResponseEntity<ApiResponse<BillingDtos.RequestPaymentResponse>> requestPayment(
            @PathVariable String orderId,
            @Valid @RequestBody(required = false) BillingDtos.RequestPaymentRequest request,
            @RequestHeader(value = "X-Table-Token", required = false) String tableToken,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey) {
        UUID uuid = parseUuid(orderId, "orderId");
        BillingDtos.RequestPaymentResponse response =
                billingService.requestPayment(uuid, tableToken, idempotencyKey, request);
        return ResponseEntity.ok(ApiResponse.success(response, response.message()));
    }

    /**
     * POST /api/v1/customer/reviews
     * Khách hàng gửi đánh giá sao & nhận xét sau khi thanh toán (cửa sổ 2h, chống trùng 409, Red Alert tiêu cực).
     */
    @PostMapping("/reviews")
    public ResponseEntity<ApiResponse<ReviewDtos.ReviewResponse>> createReview(
            @Valid @RequestBody ReviewDtos.CreateReviewRequest request,
            @RequestHeader(value = "X-Table-Token", required = false) String tableToken,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey) {
        ReviewDtos.ReviewResponse response = reviewService.createReview(tableToken, idempotencyKey, request);
        return ResponseEntity.ok(ApiResponse.success(response, response.message()));
    }

    private UUID parseUuid(String value, String field) {
        try {
            return UUID.fromString(value);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " không phải UUID hợp lệ: " + value);
        }
    }
}
