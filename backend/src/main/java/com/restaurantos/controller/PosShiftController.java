package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.pos.PosShiftDtos;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.service.PosShiftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/pos/shifts")
@RequiredArgsConstructor
@Tag(name = "POS Cash Shift & Settlement", description = "Nghiệp vụ Quản lý ca thu ngân, Chi tiền nội bộ & Đối soát chốt ca (UC_CASH_05)")
public class PosShiftController {

    private final PosShiftService posShiftService;

    @GetMapping("/current")
    @PreAuthorize("hasAuthority('POS:CASH_SHIFT:EXECUTE') or hasAuthority('POS:BILL_VIEW') or hasAuthority('TABLE:FLOOR_PLAN:VIEW')")
    @Operation(summary = "Lấy thông tin ca thu ngân hiện hành (tự động mở ca mới nếu chưa có ca hôm nay)")
    public ResponseEntity<ApiResponse<PosShiftDtos.CashShiftResponse>> getCurrentShift() {
        PosShiftDtos.CashShiftResponse shift = posShiftService.getOrCreateCurrentShift(extractAuthenticatedUserId());
        return ResponseEntity.ok(ApiResponse.success(shift, "Lấy thông tin ca thu ngân thành công"));
    }

    @PostMapping("/open")
    @PreAuthorize("hasAuthority('POS:CASH_SHIFT:EXECUTE')")
    @Operation(summary = "Mở ca thu ngân mới")
    public ResponseEntity<ApiResponse<PosShiftDtos.CashShiftResponse>> openNewShift(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerIdempotencyKey,
            @RequestBody(required = false) PosShiftDtos.OpenShiftRequest request
    ) {
        PosShiftDtos.CashShiftResponse shift = posShiftService.openNewShift(
                request, headerIdempotencyKey, extractAuthenticatedUserId());
        return ResponseEntity.ok(ApiResponse.success(shift, "Mở ca thu ngân mới thành công"));
    }

    @PostMapping("/payouts")
    @PreAuthorize("hasAuthority('POS:CASH_SHIFT:EXECUTE')")
    @Operation(summary = "Ghi nhận phiếu chi tiền mặt nội bộ từ két ca (UC_CASH_05)")
    public ResponseEntity<ApiResponse<PosShiftDtos.CashShiftResponse>> recordInternalPayout(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerIdempotencyKey,
            @RequestBody PosShiftDtos.RecordPayoutRequest request
    ) {
        PosShiftDtos.CashShiftResponse shift = posShiftService.recordInternalPayout(
                request, headerIdempotencyKey, extractAuthenticatedUserId());
        return ResponseEntity.ok(ApiResponse.success(shift, "Ghi nhận phiếu chi nội bộ thành công"));
    }

    @PostMapping("/settle")
    @PreAuthorize("hasAuthority('POS:CASH_SHIFT:EXECUTE')")
    @Operation(summary = "Đối soát tiền mặt thực tế & Chốt kết ca thu ngân (UC_CASH_05)")
    public ResponseEntity<ApiResponse<PosShiftDtos.CashShiftResponse>> settleShift(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerIdempotencyKey,
            @RequestBody PosShiftDtos.SettleShiftRequest request
    ) {
        PosShiftDtos.CashShiftResponse shift = posShiftService.settleShift(
                request, headerIdempotencyKey, extractAuthenticatedUserId());
        return ResponseEntity.ok(ApiResponse.success(shift, "Đối soát & chốt ca thu ngân thành công"));
    }

    private UUID extractAuthenticatedUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserEntity user) {
            return user.getId();
        }
        return null;
    }
}
