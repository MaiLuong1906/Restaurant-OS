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
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/pos/shifts")
@RequiredArgsConstructor
@Tag(name = "POS & Admin Cash Shift", description = "Nghiệp vụ Quản lý ca thu ngân, Chi tiền khẩn cấp & Đối soát chốt ca (UC_CASH_05, UC_MGR_01, UC_MGR_06)")
public class PosShiftController {

    private final PosShiftService posShiftService;

    @GetMapping("/current")
    @PreAuthorize("hasAnyAuthority('POS:CASH_SHIFT:EXECUTE', 'POS:CASH_SHIFT:APPROVE', 'POS:PETTY_CASH:APPROVE', 'POS:BILL:VIEW')")
    @Operation(summary = "Lấy thông tin ca thu ngân hiện hành (áp dụng Blind Count cho thu ngân khi ca đang OPEN)")
    public ResponseEntity<ApiResponse<PosShiftDtos.CashShiftResponse>> getCurrentShift() {
        return ResponseEntity.ok(ApiResponse.success(
                posShiftService.getCurrentShift(extractAuthenticatedUserId()),
                "Lấy thông tin ca thu ngân thành công"));
    }

    @GetMapping("/history")
    @PreAuthorize("hasAnyAuthority('POS:CASH_SHIFT:APPROVE', 'POS:PETTY_CASH:APPROVE', 'POS:CASH_SHIFT:EXECUTE')")
    @Operation(summary = "Lấy lịch sử các ca thu ngân gần nhất (tối đa 30 ca)")
    public ResponseEntity<ApiResponse<List<PosShiftDtos.CashShiftResponse>>> getShiftHistory() {
        return ResponseEntity.ok(ApiResponse.success(
                posShiftService.getShiftHistory(extractAuthenticatedUserId()),
                "Lấy lịch sử ca thu ngân thành công"));
    }

    @GetMapping("/pre-close-check")
    @PreAuthorize("hasAnyAuthority('POS:CASH_SHIFT:EXECUTE', 'POS:CASH_SHIFT:APPROVE')")
    @Operation(summary = "Kiểm tra điều kiện trước khi chốt ca (bàn đang mở, phiếu chi chưa hoàn ứng/duyệt)")
    public ResponseEntity<ApiResponse<PosShiftDtos.PreCloseCheckResponse>> preCloseCheck() {
        return ResponseEntity.ok(ApiResponse.success(
                posShiftService.preCloseCheck(extractAuthenticatedUserId()),
                "Kiểm tra điều kiện chốt ca thành công"));
    }

    @PostMapping("/open")
    @PreAuthorize("hasAnyAuthority('POS:CASH_SHIFT:EXECUTE', 'POS:CASH_SHIFT:APPROVE')")
    @Operation(summary = "Mở ca thu ngân mới & niêm phong quỹ đầu ca (kèm bảng kê mệnh giá)")
    public ResponseEntity<ApiResponse<PosShiftDtos.CashShiftResponse>> openNewShift(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerIdempotencyKey,
            @Valid @RequestBody(required = false) PosShiftDtos.OpenShiftRequest request
    ) {
        PosShiftDtos.CashShiftResponse shift = posShiftService.openNewShift(
                request, headerIdempotencyKey, extractAuthenticatedUserId());
        return ResponseEntity.ok(ApiResponse.success(shift, "Mở ca thu ngân mới thành công"));
    }

    @PostMapping("/payouts")
    @PreAuthorize("hasAnyAuthority('POS:CASH_SHIFT:EXECUTE', 'POS:PETTY_CASH:APPROVE')")
    @Operation(summary = "Tạo & duyệt phiếu chi khẩn cấp bằng tiền két (Petty Cash)")
    public ResponseEntity<ApiResponse<PosShiftDtos.CashShiftResponse>> recordInternalPayout(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerIdempotencyKey,
            @Valid @RequestBody PosShiftDtos.RecordPayoutRequest request
    ) {
        PosShiftDtos.CashShiftResponse shift = posShiftService.recordInternalPayout(
                request, headerIdempotencyKey, extractAuthenticatedUserId());
        return ResponseEntity.ok(ApiResponse.success(shift, "Ghi nhận phiếu chi nội bộ thành công"));
    }

    @PatchMapping("/payouts/{payoutId}/reconcile")
    @PreAuthorize("hasAnyAuthority('POS:PETTY_CASH:APPROVE', 'POS:CASH_SHIFT:APPROVE', 'POS:CASH_SHIFT:EXECUTE')")
    @Operation(summary = "Hoàn ứng tiền dư & đính kèm hóa đơn cho phiếu chi khẩn cấp (UC_MGR_06)")
    public ResponseEntity<ApiResponse<PosShiftDtos.CashShiftResponse>> reconcilePayout(
            @PathVariable UUID payoutId,
            @Valid @RequestBody PosShiftDtos.ReconcilePayoutRequest request
    ) {
        PosShiftDtos.CashShiftResponse shift = posShiftService.reconcilePayout(
                payoutId, request, extractAuthenticatedUserId());
        return ResponseEntity.ok(ApiResponse.success(shift, "Hoàn ứng & cập nhật hóa đơn phiếu chi thành công"));
    }

    @PatchMapping("/payouts/{payoutId}/approve")
    @PreAuthorize("hasAuthority('POS:PETTY_CASH:APPROVE')")
    @Operation(summary = "Quản lý phê duyệt phiếu chi khẩn cấp do thu ngân lập (UC_MGR_06)")
    public ResponseEntity<ApiResponse<PosShiftDtos.CashShiftResponse>> approvePayout(
            @PathVariable UUID payoutId
    ) {
        PosShiftDtos.CashShiftResponse shift = posShiftService.approvePayout(
                payoutId, extractAuthenticatedUserId());
        return ResponseEntity.ok(ApiResponse.success(shift, "Phê duyệt phiếu chi khẩn cấp thành công"));
    }

    @PostMapping("/drawer-events")
    @PreAuthorize("hasAnyAuthority('POS:CASH_SHIFT:EXECUTE', 'POS:CASH_SHIFT:APPROVE')")
    @Operation(summary = "Ghi nhận nhật ký mở két tiền thủ công không gắn hóa đơn (No-Sale Drawer Open)")
    public ResponseEntity<ApiResponse<PosShiftDtos.CashShiftResponse>> recordDrawerEvent(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerIdempotencyKey,
            @Valid @RequestBody PosShiftDtos.RecordDrawerEventRequest request
    ) {
        PosShiftDtos.CashShiftResponse shift = posShiftService.recordDrawerEvent(
                request, headerIdempotencyKey, extractAuthenticatedUserId());
        return ResponseEntity.ok(ApiResponse.success(shift, "Đã ghi nhận nhật ký mở két tiền"));
    }

    @PostMapping("/settle")
    @PreAuthorize("hasAnyAuthority('POS:CASH_SHIFT:EXECUTE', 'POS:CASH_SHIFT:APPROVE')")
    @Operation(summary = "Đối soát tiền mặt thực tế (Blind Count) & Chốt kết ca thu ngân")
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
    @Operation(summary = "Quản lý / Chủ quán kiểm toán và ký duyệt đóng ca có chênh lệch")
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
