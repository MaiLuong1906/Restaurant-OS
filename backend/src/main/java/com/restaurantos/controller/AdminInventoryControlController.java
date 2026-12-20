package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.IngredientCountDto;
import com.restaurantos.dto.PortionAdjustDto;
import com.restaurantos.dto.admin.AdminInventoryControlDtos;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.service.AdminInventoryControlService;
import com.restaurantos.service.KdsStockService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/inventory")
@RequiredArgsConstructor
@Tag(name = "Admin Inventory Audit & PO Return", description = "Kiểm kê kho định kỳ (>2% lập biên bản) & Trả hàng NCC (UC_MGR_07, UC_MGR_08)")
public class AdminInventoryControlController {

    private final AdminInventoryControlService inventoryControlService;
    private final KdsStockService kdsStockService;

    @GetMapping("/audits")
    @PreAuthorize("hasAnyAuthority('INVENTORY:STOCK:VIEW', 'INVENTORY:STOCK_AUDIT:APPROVE')")
    @Operation(summary = "Danh sách các lần kiểm kê kho nguyên liệu định kỳ")
    public ResponseEntity<ApiResponse<List<AdminInventoryControlDtos.RawAuditResponse>>> listAudits() {
        return ResponseEntity.ok(ApiResponse.success(
                inventoryControlService.listRawAudits(),
                "Lấy lịch sử kiểm kê kho thành công"));
    }

    @GetMapping("/ingredient-count-history")
    @PreAuthorize("hasAnyAuthority('INVENTORY:STOCK:VIEW', 'INVENTORY:STOCK_AUDIT:APPROVE')")
    @Operation(summary = "Lịch sử kiểm đếm cuối ca phía bếp: thời gian, nguyên liệu, hệ thống, thực tế, lệch, lý do")
    public ResponseEntity<ApiResponse<List<IngredientCountDto.HistorySession>>> listIngredientCountHistory() {
        return ResponseEntity.ok(ApiResponse.success(
                kdsStockService.listIngredientCountHistory(),
                "Lấy lịch sử kiểm đếm cuối ca thành công"));
    }

    @GetMapping("/portion-adjustment-history")
    @PreAuthorize("hasAnyAuthority('INVENTORY:STOCK:VIEW', 'INVENTORY:STOCK_AUDIT:APPROVE')")
    @Operation(summary = "Lịch sử bếp chỉnh số phần món: thời gian, món, số cũ, số mới, lý do")
    public ResponseEntity<ApiResponse<List<PortionAdjustDto.HistoryItem>>> listPortionAdjustmentHistory() {
        return ResponseEntity.ok(ApiResponse.success(
                kdsStockService.listPortionAdjustmentHistory(),
                "Lấy lịch sử chỉnh số phần món thành công"));
    }

    @PostMapping("/audits")
    @PreAuthorize("hasAnyAuthority('INVENTORY:STOCK_AUDIT:EXECUTE', 'INVENTORY:STOCK_AUDIT:APPROVE')")
    @Operation(summary = "Tạo phiên kiểm kê kho thực tế & tự động tính chênh lệch BOM (>2% bắt buộc biên bản)")
    public ResponseEntity<ApiResponse<AdminInventoryControlDtos.RawAuditResponse>> createAudit(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody AdminInventoryControlDtos.CreateRawAuditRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                inventoryControlService.createRawAudit(request, idempotencyKey, currentUser != null ? currentUser.getId() : null),
                "Đã ghi nhận kiểm kê kho thành công"));
    }

    @PatchMapping("/audits/{auditId}/approve")
    @PreAuthorize("hasAuthority('INVENTORY:STOCK_AUDIT:APPROVE')")
    @Operation(summary = "Phê duyệt biên bản kiểm kê lệch >2% (FLAGGED -> COMPLETED) và cập nhật số dư tồn kho")
    public ResponseEntity<ApiResponse<AdminInventoryControlDtos.RawAuditResponse>> approveAudit(
            @PathVariable UUID auditId,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                inventoryControlService.approveRawAudit(auditId, currentUser != null ? currentUser.getId() : null),
                "Đã phê duyệt biên bản kiểm kê & điều chỉnh tồn kho"));
    }

    @GetMapping("/po-returns")
    @PreAuthorize("hasAnyAuthority('INVENTORY:STOCK:VIEW', 'INVENTORY:PO_INBOUND:APPROVE')")
    @Operation(summary = "Danh sách biên bản trả hàng & cấn trừ công nợ Nhà cung cấp")
    public ResponseEntity<ApiResponse<List<AdminInventoryControlDtos.PoReturnNoteResponse>>> listPoReturns(
            @RequestParam(required = false) UUID purchaseOrderId
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                inventoryControlService.listPoReturnNotes(purchaseOrderId),
                "Lấy danh sách biên bản trả hàng thành công"));
    }

    @PostMapping("/po-returns")
    @PreAuthorize("hasAuthority('INVENTORY:PO_INBOUND:APPROVE')")
    @Operation(summary = "Lập biên bản trả hàng lỗi/thiếu cân & cấn trừ công nợ NCC (UC_MGR_07)")
    public ResponseEntity<ApiResponse<AdminInventoryControlDtos.PoReturnNoteResponse>> createPoReturn(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody AdminInventoryControlDtos.CreatePoReturnNoteRequest request,
            @AuthenticationPrincipal UserEntity currentUser
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                inventoryControlService.createPoReturnNote(request, idempotencyKey, currentUser != null ? currentUser.getId() : null),
                "Đã lập biên bản trả hàng & cấn trừ công nợ NCC"));
    }
}
