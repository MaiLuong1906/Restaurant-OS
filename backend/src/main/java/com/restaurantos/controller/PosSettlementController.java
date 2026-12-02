package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.pos.PosSettlementDtos;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.service.PosSettlementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/pos")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "POS Settlement & Hardware", description = "Nghiệp vụ Quyết toán, Thanh toán tại quầy & Nhật ký mô phỏng thiết bị quầy (UC_CASH_04)")
public class PosSettlementController {

    private final PosSettlementService posSettlementService;

    @PostMapping("/tables/{tableId}/settle")
    @PreAuthorize("hasAuthority('POS:SETTLEMENT:EXECUTE')")
    @Operation(summary = "Quyết toán & Thanh toán hóa đơn bàn tại quầy (UC_CASH_04)")
    public ResponseEntity<ApiResponse<PosSettlementDtos.SettlementResponse>> settleTable(
            @PathVariable String tableId,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerIdempotencyKey,
            @RequestHeader(value = "X-Manager-Approval-Token", required = false) String headerApprovalToken,
            @Valid @RequestBody PosSettlementDtos.SettleTableRequest request
    ) {
        UUID tableUuid;
        try {
            tableUuid = UUID.fromString(tableId);
        } catch (Exception e) {
            return ResponseEntity.badRequest()
                    .body(ApiResponse.error("BAD_REQUEST", "Table ID không hợp lệ: " + tableId, null));
        }

        PosSettlementDtos.SettleTableRequest effectiveRequest = request;
        if (request != null
                && (request.managerApprovalToken() == null || request.managerApprovalToken().isBlank())
                && headerApprovalToken != null && !headerApprovalToken.isBlank()) {
            effectiveRequest = new PosSettlementDtos.SettleTableRequest(
                    request.method(),
                    request.cashReceived(),
                    request.discountAmount(),
                    request.discountReason(),
                    request.approvedDiscountBy(),
                    headerApprovalToken,
                    request.printEscPos(),
                    request.openCashDrawer(),
                    request.idempotencyKey()
            );
        }

        UUID authenticatedCashierId = extractAuthenticatedUserId();
        PosSettlementDtos.SettlementResponse response = posSettlementService.settleTable(
                tableUuid, effectiveRequest, headerIdempotencyKey, authenticatedCashierId);
        return ResponseEntity.ok(ApiResponse.success(response, "Quyết toán & thanh toán bàn thành công"));
    }

    @PostMapping("/hardware/cash-drawer/open")
    @PreAuthorize("hasAuthority('POS:SETTLEMENT:EXECUTE') or hasAuthority('POS:CASH_SHIFT:EXECUTE')")
    @Operation(summary = "Ghi nhận nhật ký mô phỏng mở két tiền tại quầy (chưa nối bridge phần cứng RJ11)")
    public ResponseEntity<ApiResponse<PosSettlementDtos.HardwareAckResponse>> openCashDrawer(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerKey,
            @RequestBody(required = false) PosSettlementDtos.HardwareAckRequest request
    ) {
        String key = headerKey != null && !headerKey.isBlank()
                ? headerKey
                : (request != null ? request.idempotencyKey() : null);
        log.info("[POS HARDWARE SIMULATED] OPEN_CASH_DRAWER cashierId={} reason={} key={}",
                extractAuthenticatedUserId(), request != null ? request.reason() : null, key);
        return ResponseEntity.ok(ApiResponse.success(
                new PosSettlementDtos.HardwareAckResponse("OPEN_CASH_DRAWER", true, true, key, Instant.now()),
                "Đã ghi nhận nhật ký mô phỏng mở két tiền (chưa kết nối phần cứng RJ11 trực tiếp)"
        ));
    }

    @PostMapping("/hardware/cash-drawer/close")
    @PreAuthorize("hasAuthority('POS:SETTLEMENT:EXECUTE') or hasAuthority('POS:CASH_SHIFT:EXECUTE')")
    @Operation(summary = "Ghi nhận nhật ký xác nhận đóng két tiền tại quầy (mô phỏng)")
    public ResponseEntity<ApiResponse<PosSettlementDtos.HardwareAckResponse>> closeCashDrawer(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerKey,
            @RequestBody(required = false) PosSettlementDtos.HardwareAckRequest request
    ) {
        String key = headerKey != null && !headerKey.isBlank()
                ? headerKey
                : (request != null ? request.idempotencyKey() : null);
        log.info("[POS HARDWARE SIMULATED] CLOSE_CASH_DRAWER cashierId={} reason={} key={}",
                extractAuthenticatedUserId(), request != null ? request.reason() : null, key);
        return ResponseEntity.ok(ApiResponse.success(
                new PosSettlementDtos.HardwareAckResponse("CLOSE_CASH_DRAWER", true, true, key, Instant.now()),
                "Đã ghi nhận nhật ký xác nhận đóng két tiền (mô phỏng)"
        ));
    }

    @PostMapping("/hardware/escpos/print")
    @PreAuthorize("hasAuthority('POS:SETTLEMENT:EXECUTE')")
    @Operation(summary = "Ghi nhận nhật ký mô phỏng in hóa đơn ESC/POS 80mm (chưa nối máy in LAN/USB)")
    public ResponseEntity<ApiResponse<PosSettlementDtos.HardwareAckResponse>> printReceiptEscPos(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerKey,
            @RequestBody(required = false) PosSettlementDtos.HardwareAckRequest request
    ) {
        String key = headerKey != null && !headerKey.isBlank()
                ? headerKey
                : (request != null ? request.idempotencyKey() : null);
        log.info("[POS HARDWARE SIMULATED] PRINT_ESCPOS cashierId={} receiptNo={} table={} key={}",
                extractAuthenticatedUserId(),
                request != null ? request.receiptNo() : null,
                request != null ? request.tableLabel() : null,
                key);
        return ResponseEntity.ok(ApiResponse.success(
                new PosSettlementDtos.HardwareAckResponse("PRINT_ESCPOS", true, true, key, Instant.now()),
                "Đã ghi nhận nhật ký mô phỏng in phiếu ESC/POS 80mm (chưa kết nối máy in vật lý)"
        ));
    }

    private UUID extractAuthenticatedUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserEntity user) {
            return user.getId();
        }
        return null;
    }
}
