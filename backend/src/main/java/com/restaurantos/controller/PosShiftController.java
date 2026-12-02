package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.pos.PosShiftDtos;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.service.PosShiftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
    @PreAuthorize("hasAuthority('POS:CASH_SHIFT:EXECUTE') or hasAuthority('POS:CASH_SHIFT:APPROVE') or hasAuthority('POS:BILL:VIEW')")
    @Operation(summary = "Lấy thông tin ca thu ngân hiện hành (chỉ đọc — không tự động tạo ca mới)")
    public ResponseEntity<ApiResponse<PosShiftDtos.CashShiftResponse>> getCurrentShift() {
        PosShiftDtos.CashShiftResponse shift = posShiftService.getCurrentShift();
        return ResponseEntity.ok(ApiResponse.success(shift, "Lấy thông tin ca thu ngân thành công"));
    }

    @PostMapping("/open")
    @PreAuthorize("hasAuthority('POS:CASH_SHIFT:EXECUTE')")
    @Operation(summary = "Mở ca thu ngân mới (chỉ cho phép khi chưa có ca OPEN)")
    public ResponseEntity<ApiResponse<PosShiftDtos.CashShiftResponse>> openNewShift(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerIdempotencyKey,
            @Valid @RequestBody(required = false) PosShiftDtos.OpenShiftRequest request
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
            @Valid @RequestBody PosShiftDtos.RecordPayoutRequest request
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
            @Valid @RequestBody PosShiftDtos.SettleShiftRequest request
    ) {
        PosShiftDtos.CashShiftResponse shift = posShiftService.settleShift(
                request, headerIdempotencyKey, extractAuthenticatedUserId());
        return ResponseEntity.ok(ApiResponse.success(shift, "Đối soát & chốt ca thu ngân thành công"));
    }

    @PostMapping("/{shiftId}/approve")
    @PreAuthorize("hasAuthority('POS:CASH_SHIFT:APPROVE')")
    @Operation(summary = "Quản lý / Chủ quán kiểm toán và ký duyệt đóng ca có chênh lệch (PENDING_APPROVAL -> CLOSED)")
    public ResponseEntity<ApiResponse<PosShiftDtos.CashShiftResponse>> approveShift(
            @PathVariable UUID shiftId,
            @RequestBody(required = false) PosShiftDtos.ApproveShiftRequest request
    ) {
        PosShiftDtos.CashShiftResponse shift = posShiftService.approveShift(
                shiftId,
                request != null ? request.approvalNote() : null,
                extractAuthenticatedUserId()
        );
        return ResponseEntity.ok(ApiResponse.success(shift, "Phê duyệt đóng ca thu ngân thành công"));
    }

    private UUID extractAuthenticatedUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserEntity user) {
            return user.getId();
        }
        return null;
    }
}
