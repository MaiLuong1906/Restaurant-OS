package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.pos.PosSettlementDtos;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.service.PosSettlementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(name = "POS Settlement & Hardware", description = "Nghiệp vụ Quyết toán, Thanh toán tại quầy, In ESC/POS & Mở két tiền (UC_CASH_04)")
public class PosSettlementController {

    private final PosSettlementService posSettlementService;

    @PostMapping("/tables/{tableId}/settle")
    @PreAuthorize("hasAuthority('POS:SETTLEMENT:EXECUTE')")
    @Operation(summary = "Quyết toán & Thanh toán hóa đơn bàn tại quầy (UC_CASH_04)")
    public ResponseEntity<ApiResponse<PosSettlementDtos.SettlementResponse>> settleTable(
            @PathVariable String tableId,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerIdempotencyKey,
            @RequestBody PosSettlementDtos.SettleTableRequest request
    ) {
        UUID tableUuid;
        try {
            tableUuid = UUID.fromString(tableId);
        } catch (Exception e) {
            return ResponseEntity.badRequest()
                    .body(ApiResponse.error("BAD_REQUEST", "Table ID không hợp lệ: " + tableId, null));
        }

        UUID authenticatedCashierId = extractAuthenticatedUserId();
        PosSettlementDtos.SettlementResponse response = posSettlementService.settleTable(
                tableUuid, request, headerIdempotencyKey, authenticatedCashierId);
        return ResponseEntity.ok(ApiResponse.success(response, "Quyết toán & thanh toán bàn thành công"));
    }

    @PostMapping("/hardware/cash-drawer/open")
    @PreAuthorize("hasAuthority('POS:SETTLEMENT:EXECUTE') or hasAuthority('POS:CASH_SHIFT:EXECUTE')")
    @Operation(summary = "Ghi nhận lệnh phát xung mở két tiền RJ11/ESC-POS (UC_CASH_04 <<extend>>)")
    public ResponseEntity<ApiResponse<PosSettlementDtos.HardwareAckResponse>> openCashDrawer(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerKey,
            @RequestBody(required = false) PosSettlementDtos.HardwareAckRequest request
    ) {
        String key = headerKey != null && !headerKey.isBlank()
                ? headerKey
                : (request != null ? request.idempotencyKey() : null);
        log.info("[POS HARDWARE] OPEN_CASH_DRAWER cashierId={} reason={} key={}",
                extractAuthenticatedUserId(), request != null ? request.reason() : null, key);
        return ResponseEntity.ok(ApiResponse.success(
                new PosSettlementDtos.HardwareAckResponse("OPEN_CASH_DRAWER", true, key, Instant.now()),
                "Đã ghi nhận lệnh mở két tiền"
        ));
    }

    @PostMapping("/hardware/cash-drawer/close")
    @PreAuthorize("hasAuthority('POS:SETTLEMENT:EXECUTE') or hasAuthority('POS:CASH_SHIFT:EXECUTE')")
    @Operation(summary = "Ghi nhận xác nhận đóng két tiền tại quầy")
    public ResponseEntity<ApiResponse<PosSettlementDtos.HardwareAckResponse>> closeCashDrawer(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerKey,
            @RequestBody(required = false) PosSettlementDtos.HardwareAckRequest request
    ) {
        String key = headerKey != null && !headerKey.isBlank()
                ? headerKey
                : (request != null ? request.idempotencyKey() : null);
        log.info("[POS HARDWARE] CLOSE_CASH_DRAWER cashierId={} reason={} key={}",
                extractAuthenticatedUserId(), request != null ? request.reason() : null, key);
        return ResponseEntity.ok(ApiResponse.success(
                new PosSettlementDtos.HardwareAckResponse("CLOSE_CASH_DRAWER", true, key, Instant.now()),
                "Đã ghi nhận xác nhận đóng két tiền"
        ));
    }

    @PostMapping("/hardware/escpos/print")
    @PreAuthorize("hasAuthority('POS:SETTLEMENT:EXECUTE')")
    @Operation(summary = "Ghi nhận lệnh in hóa đơn nhiệt ESC/POS 80mm (UC_CASH_04 <<extend>>)")
    public ResponseEntity<ApiResponse<PosSettlementDtos.HardwareAckResponse>> printReceiptEscPos(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerKey,
            @RequestBody(required = false) PosSettlementDtos.HardwareAckRequest request
    ) {
        String key = headerKey != null && !headerKey.isBlank()
                ? headerKey
                : (request != null ? request.idempotencyKey() : null);
        log.info("[POS HARDWARE] PRINT_ESCPOS cashierId={} receiptNo={} table={} key={}",
                extractAuthenticatedUserId(),
                request != null ? request.receiptNo() : null,
                request != null ? request.tableLabel() : null,
                key);
        return ResponseEntity.ok(ApiResponse.success(
                new PosSettlementDtos.HardwareAckResponse("PRINT_ESCPOS", true, key, Instant.now()),
                "Đã ghi nhận lệnh in phiếu ESC/POS 80mm"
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
