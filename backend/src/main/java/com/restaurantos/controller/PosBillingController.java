package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.common.enums.UserRole;
import com.restaurantos.dto.BillingDtos;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.service.BillingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/pos")
@RequiredArgsConstructor
@Tag(name = "POS Billing & Settlement", description = "Nghiệp vụ Thu ngân POS: Chốt hóa đơn & xác nhận thanh toán (UC05)")
public class PosBillingController {

    private final BillingService billingService;

    @GetMapping("/orders/{orderId}/vietqr")
    @PreAuthorize("hasAuthority('POS:SETTLEMENT:EXECUTE') or hasAuthority('POS:BILL:VIEW')")
    @Operation(summary = "Lấy mã VietQR động cho thu ngân POS hiển thị tại quầy")
    public ResponseEntity<ApiResponse<BillingDtos.PosVietQrPreviewResponse>> getPosVietQrPreview(
            @PathVariable String orderId,
            @RequestParam(value = "discountAmount", required = false, defaultValue = "0") Long discountAmount
    ) {
        UUID uuid = parseUuid(orderId, "orderId");
        BillingDtos.PosVietQrPreviewResponse response = billingService.getPosVietQrPreview(uuid, discountAmount);
        return ResponseEntity.ok(ApiResponse.success(response, "Đã tạo mã VietQR thanh toán."));
    }

    @PostMapping("/orders/{orderId}/settle")
    @PreAuthorize("hasAuthority('POS:SETTLEMENT:EXECUTE')")
    @Operation(summary = "Thu ngân POS xác nhận hoàn tất thanh toán đơn hàng (UC05)")
    public ResponseEntity<ApiResponse<BillingDtos.SettleOrderResponse>> settleOrder(
            @PathVariable String orderId,
            @Valid @RequestBody(required = false) BillingDtos.SettleOrderRequest request,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "X-Manager-Approval-Token", required = false) String managerApprovalTokenHeader,
            Authentication authentication
    ) {
        UUID uuid = parseUuid(orderId, "orderId");
        UserEntity currentUser = (authentication != null && authentication.getPrincipal() instanceof UserEntity user)
                ? user
                : null;
        UUID cashierId = currentUser != null ? currentUser.getId() : null;
        UserRole cashierRole = (currentUser != null && currentUser.getRole() != null)
                ? UserRole.fromCode(currentUser.getRole().getCode()).orElse(UserRole.CASHIER)
                : UserRole.CASHIER;

        BillingDtos.SettleOrderRequest effectiveRequest = request;
        if (request != null
                && (request.managerApprovalToken() == null || request.managerApprovalToken().isBlank())
                && managerApprovalTokenHeader != null && !managerApprovalTokenHeader.isBlank()) {
            effectiveRequest = new BillingDtos.SettleOrderRequest(
                    request.paymentMethod(),
                    request.discountAmount(),
                    request.discountReason(),
                    request.tenderedAmount(),
                    request.transactionCode(),
                    request.idempotencyKey(),
                    managerApprovalTokenHeader.trim()
            );
        }

        BillingDtos.SettleOrderResponse response =
                billingService.settleOrder(uuid, cashierId, cashierRole, idempotencyKey, effectiveRequest);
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
