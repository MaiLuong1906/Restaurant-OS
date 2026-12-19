package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.admin.AdminBillDtos;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.service.AdminBillService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/bills")
@RequiredArgsConstructor
@Tag(name = "Admin Bills & Void Approvals", description = "Quản lý hóa đơn, phê duyệt hủy món & hoàn tiền hóa đơn (UC_MGR_04, UC_MGR_05)")
public class AdminBillController {

    private final AdminBillService adminBillService;

    @GetMapping
    @PreAuthorize("hasAnyAuthority('POS:BILL:VIEW', 'POS:BILL_REFUND_VOID:APPROVE')")
    @Operation(summary = "Danh sách hóa đơn phân trang và thống kê tổng hợp theo bộ lọc")
    public ResponseEntity<ApiResponse<AdminBillDtos.AdminBillsSummaryResponse>> listBills(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String method,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminBillService.listBills(status, method, search, from, to, page, size),
                "Lấy danh sách hóa đơn thành công"));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('POS:BILL:VIEW', 'POS:BILL_REFUND_VOID:APPROVE')")
    @Operation(summary = "Chi tiết một hóa đơn kèm danh sách món")
    public ResponseEntity<ApiResponse<AdminBillDtos.AdminBillResponse>> getBillDetail(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(
                adminBillService.getBillDetail(id),
                "Lấy chi tiết hóa đơn thành công"));
    }

    @PostMapping("/{id}/void")
    @PreAuthorize("hasAuthority('POS:BILL_REFUND_VOID:APPROVE')")
    @Operation(summary = "Hủy hóa đơn chưa thanh toán hoặc hoàn tiền hóa đơn đã đóng (yêu cầu Manager PIN)")
    public ResponseEntity<ApiResponse<AdminBillDtos.AdminBillResponse>> voidOrRefundBill(
            @PathVariable UUID id,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody AdminBillDtos.VoidOrRefundBillRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        AdminBillDtos.AdminBillResponse updated = adminBillService.voidOrRefundBill(
                id, request, idempotencyKey, currentUser != null ? currentUser.getId() : null);
        return ResponseEntity.ok(ApiResponse.success(updated, "Đã duyệt hủy/hoàn tiền hóa đơn thành công"));
    }

    @PostMapping("/items/{orderItemId}/void")
    @PreAuthorize("hasAuthority('ORDER:VOID_ITEM:APPROVE')")
    @Operation(summary = "Phê duyệt hủy món sau khi gửi bếp (yêu cầu Manager PIN)")
    public ResponseEntity<ApiResponse<AdminBillDtos.VoidItemResponse>> approveItemVoid(
            @PathVariable UUID orderItemId,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody AdminBillDtos.ApproveItemVoidRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        AdminBillDtos.VoidItemResponse result = adminBillService.approveItemVoid(
                orderItemId, request, idempotencyKey, currentUser != null ? currentUser.getId() : null);
        return ResponseEntity.ok(ApiResponse.success(result, "Đã phê duyệt hủy món thành công"));
    }
}
