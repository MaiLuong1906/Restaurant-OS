package com.restaurantos.controller;

import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.dto.OrderDtos;
import com.restaurantos.service.TableService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/pos")
@RequiredArgsConstructor
@Tag(name = "POS Cashier Operations", description = "Nghiệp vụ Thu ngân POS: Gộp/Tách bàn (UC_CASH_03)")
public class PosTableMergeController {

    private final TableService tableService;

    @PostMapping("/invoices/merge")
    @PreAuthorize("hasAuthority('POS:BILL_SPLIT_MERGE:EXECUTE') or hasAuthority('TABLE:STATE:UPDATE')")
    @Operation(summary = "Gộp 2 hoặc nhiều bàn phục vụ chung vào 1 bàn chính (UC_CASH_03)")
    public ResponseEntity<ApiResponse<List<OrderDtos.TableResponse>>> mergeTables(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerIdempotencyKey,
            @RequestBody OrderDtos.MergeTablesRequest request
    ) {
        OrderDtos.MergeTablesRequest effectiveRequest = request;
        if (request != null && (request.idempotencyKey() == null || request.idempotencyKey().isBlank())
                && headerIdempotencyKey != null && !headerIdempotencyKey.isBlank()) {
            effectiveRequest = new OrderDtos.MergeTablesRequest(
                    request.sourceTableIds(),
                    request.targetTableId(),
                    headerIdempotencyKey
            );
        }
        List<OrderDtos.TableResponse> tables = tableService.mergeTables(effectiveRequest);
        return ResponseEntity.ok(ApiResponse.success(tables, "Gộp bàn thành công"));
    }

    @PostMapping("/tables/split")
    @PreAuthorize("hasAuthority('POS:BILL_SPLIT_MERGE:EXECUTE') or hasAuthority('TABLE:STATE:UPDATE')")
    @Operation(summary = "Tách bàn thành viên ra khỏi nhóm bàn đã gộp (UC_CASH_03)")
    public ResponseEntity<ApiResponse<List<OrderDtos.TableResponse>>> splitMergedTables(
            @RequestHeader(value = "X-Idempotency-Key", required = false) String headerIdempotencyKey,
            @RequestBody OrderDtos.SplitMergedTablesRequest request
    ) {
        OrderDtos.SplitMergedTablesRequest effectiveRequest = request;
        if (request != null && (request.idempotencyKey() == null || request.idempotencyKey().isBlank())
                && headerIdempotencyKey != null && !headerIdempotencyKey.isBlank()) {
            effectiveRequest = new OrderDtos.SplitMergedTablesRequest(
                    request.masterTableId(),
                    request.memberTableIds(),
                    headerIdempotencyKey
            );
        }
        List<OrderDtos.TableResponse> tables = tableService.splitMergedTables(effectiveRequest);
        return ResponseEntity.ok(ApiResponse.success(tables, "Tách bàn khỏi nhóm gộp thành công"));
    }
}
