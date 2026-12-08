package com.restaurantos.service;

import com.restaurantos.dto.admin.AdminInventoryControlDtos;
import com.restaurantos.entity.AdminAuditLogEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.InventoryTransactionEntity;
import com.restaurantos.entity.PoReturnNoteEntity;
import com.restaurantos.entity.PurchaseOrderEntity;
import com.restaurantos.entity.RawInventoryAuditEntity;
import com.restaurantos.entity.SupplierEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.InventoryTransactionRepository;
import com.restaurantos.repository.PoReturnNoteRepository;
import com.restaurantos.repository.PurchaseOrderRepository;
import com.restaurantos.repository.RawInventoryAuditRepository;
import com.restaurantos.repository.SupplierRepository;
import com.restaurantos.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ Kiểm kê kho định kỳ (ngưỡng chênh lệch 2% - UC_MGR_08) & Biên bản trả hàng NCC (UC_MGR_07 extend).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminInventoryControlService {

    private static final BigDecimal ABNORMAL_VARIANCE_THRESHOLD_PCT = new BigDecimal("2.00");

    private final RawInventoryAuditRepository rawAuditRepository;
    private final PoReturnNoteRepository poReturnNoteRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryTransactionRepository inventoryTransactionRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final SupplierRepository supplierRepository;
    private final UserRepository userRepository;
    private final AdminAuditLogRepository auditLogRepository;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    @Transactional(readOnly = true)
    public List<AdminInventoryControlDtos.RawAuditResponse> listRawAudits() {
        List<RawInventoryAuditEntity> list = rawAuditRepository.findTop50ByOrderByCreatedAtDesc();
        if (list.isEmpty()) return List.of();
        return mapRawAudits(list);
    }

    /**
     * UC_MGR_08: Kiểm kê kho nguyên liệu thực tế vs lý thuyết BOM.
     * Nếu |chênh lệch %| > 2% bắt buộc nhập biên bản điều tra nguyên nhân.
     */
    @Transactional
    public AdminInventoryControlDtos.RawAuditResponse createRawAudit(
            AdminInventoryControlDtos.CreateRawAuditRequest request,
            String headerIdempotencyKey,
            UUID auditorId
    ) {
        if (auditorId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Chưa xác định người kiểm kê.");
        }
        String key = resolveKey(headerIdempotencyKey, request.idempotencyKey());
        if (key != null) {
            Optional<RawInventoryAuditEntity> replay = rawAuditRepository.findByIdempotencyKey(key);
            if (replay.isPresent()) {
                return mapRawAudits(List.of(replay.get())).get(0);
            }
        }

        InventoryItemEntity item = inventoryItemRepository.findByIdForUpdate(request.inventoryItemId())
                .or(() -> inventoryItemRepository.findById(request.inventoryItemId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nguyên liệu trong kho."));

        BigDecimal theoretical = item.getCurrentStock() != null ? item.getCurrentStock() : BigDecimal.ZERO;
        BigDecimal actual = request.actualQuantity();
        BigDecimal variance = actual.subtract(theoretical).setScale(3, RoundingMode.HALF_UP);
        BigDecimal variancePct;
        if (theoretical.compareTo(BigDecimal.ZERO) > 0) {
            variancePct = variance.abs()
                    .multiply(BigDecimal.valueOf(100))
                    .divide(theoretical, 2, RoundingMode.HALF_UP);
        } else {
            variancePct = variance.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : new BigDecimal("100.00");
        }

        boolean abnormal = variancePct.compareTo(ABNORMAL_VARIANCE_THRESHOLD_PCT) > 0;
        String report = request.discrepancyReport() != null ? request.discrepancyReport().trim() : "";
        if (abnormal && report.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Tỷ lệ chênh lệch kiểm kê (" + variancePct + "%) vượt ngưỡng 2% — bắt buộc lập biên bản điều tra nguyên nhân.");
        }

        long costPerUnit = item.getCostPerUnit() != null ? item.getCostPerUnit() : 0L;
        long costImpact = variance.multiply(BigDecimal.valueOf(costPerUnit)).setScale(0, RoundingMode.HALF_UP).longValue();

        Instant now = Instant.now();
        String auditCode = "AUD-" + String.valueOf(now.toEpochMilli()).substring(5);

        RawInventoryAuditEntity saved = rawAuditRepository.save(RawInventoryAuditEntity.builder()
                .id(UUID.randomUUID())
                .auditCode(auditCode)
                .inventoryItemId(item.getId())
                .theoreticalQuantity(theoretical)
                .actualQuantity(actual)
                .varianceQuantity(variance)
                .variancePercent(variancePct)
                .costImpactVnd(costImpact)
                .discrepancyReport(report.isEmpty() ? null : report)
                .status(abnormal ? "FLAGGED" : "COMPLETED")
                .auditedBy(auditorId)
                .approvedBy(auditorId)
                .idempotencyKey(key)
                .createdAt(now)
                .build());

        // Cập nhật số dư tồn kho thực tế + ghi sổ cái giao dịch
        item.setCurrentStock(actual);
        item.setUpdatedAt(now);
        inventoryItemRepository.save(item);

        if (variance.compareTo(BigDecimal.ZERO) != 0) {
            inventoryTransactionRepository.save(InventoryTransactionEntity.builder()
                    .id(UUID.randomUUID())
                    .inventoryItemId(item.getId())
                    .transactionType("STOCK_AUDIT_ADJUSTMENT")
                    .quantityChange(variance)
                    .balanceAfter(actual)
                    .costPrice(costPerUnit)
                    .referenceId(saved.getId())
                    .notes("Kiểm kê " + auditCode + (report.isEmpty() ? "" : ": " + report))
                    .idempotencyKey(key != null ? "TXN-" + key : null)
                    .performedBy(auditorId)
                    .createdAt(now)
                    .build());
        }

        SimpMessagingTemplate template = messagingTemplateProvider.getIfAvailable();
        if (template != null) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("eventType", "INVENTORY_AUDITED");
            payload.put("inventoryItemId", item.getId());
            payload.put("currentStock", actual);
            payload.put("timestamp", now);
            template.convertAndSend("/topic/inventory/stock", payload);
        }

        return mapRawAudits(List.of(saved)).get(0);
    }

    @Transactional(readOnly = true)
    public List<AdminInventoryControlDtos.PoReturnNoteResponse> listPoReturnNotes(UUID purchaseOrderId) {
        List<PoReturnNoteEntity> list = purchaseOrderId != null
                ? poReturnNoteRepository.findByPurchaseOrderIdOrderByCreatedAtDesc(purchaseOrderId)
                : poReturnNoteRepository.findTop50ByOrderByCreatedAtDesc();
        if (list.isEmpty()) return List.of();
        return mapReturnNotes(list);
    }

    /**
     * UC_MGR_07 (extend): Lập biên bản trả hàng lỗi/thiếu cân & cấn trừ công nợ Nhà cung cấp.
     */
    @Transactional
    public AdminInventoryControlDtos.PoReturnNoteResponse createPoReturnNote(
            AdminInventoryControlDtos.CreatePoReturnNoteRequest request,
            String headerIdempotencyKey,
            UUID actorId
    ) {
        if (actorId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Chưa xác định người lập biên bản.");
        }
        String key = resolveKey(headerIdempotencyKey, request.idempotencyKey());
        if (key != null) {
            Optional<PoReturnNoteEntity> replay = poReturnNoteRepository.findByIdempotencyKey(key);
            if (replay.isPresent()) {
                return mapReturnNotes(List.of(replay.get())).get(0);
            }
        }

        PurchaseOrderEntity po = purchaseOrderRepository.findById(request.purchaseOrderId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn mua hàng PO."));
        InventoryItemEntity item = inventoryItemRepository.findById(request.inventoryItemId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nguyên liệu."));

        long debtOffsetVnd = request.returnedQuantity()
                .multiply(BigDecimal.valueOf(request.unitCostVnd()))
                .setScale(0, RoundingMode.HALF_UP)
                .longValue();

        Instant now = Instant.now();
        String code = "RTN-" + String.valueOf(now.toEpochMilli()).substring(5);

        PoReturnNoteEntity saved = poReturnNoteRepository.save(PoReturnNoteEntity.builder()
                .id(UUID.randomUUID())
                .returnCode(code)
                .purchaseOrderId(po.getId())
                .supplierId(po.getSupplierId())
                .inventoryItemId(item.getId())
                .returnedQuantity(request.returnedQuantity())
                .unitCostVnd(request.unitCostVnd())
                .debtOffsetVnd(debtOffsetVnd)
                .reason(request.reason().trim())
                .evidenceImageUrl(request.evidenceImageUrl() != null && !request.evidenceImageUrl().isBlank()
                        ? request.evidenceImageUrl().trim() : null)
                .createdBy(actorId)
                .idempotencyKey(key)
                .createdAt(now)
                .build());

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("PO_GOODS_RETURNED")
                .targetType("PURCHASE_ORDER")
                .targetId(po.getId())
                .actorId(actorId)
                .reason("Trả hàng NCC " + code + " - cấn trừ công nợ " + debtOffsetVnd + " VND: " + request.reason().trim())
                .createdAt(now)
                .build());

        return mapReturnNotes(List.of(saved)).get(0);
    }

    private List<AdminInventoryControlDtos.RawAuditResponse> mapRawAudits(List<RawInventoryAuditEntity> list) {
        Set<UUID> itemIds = list.stream().map(RawInventoryAuditEntity::getInventoryItemId).collect(Collectors.toSet());
        Set<UUID> userIds = list.stream().map(RawInventoryAuditEntity::getAuditedBy).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<UUID, InventoryItemEntity> itemMap = inventoryItemRepository.findAllById(itemIds).stream()
                .collect(Collectors.toMap(InventoryItemEntity::getId, i -> i, (a, b) -> a));
        Map<UUID, String> userMap = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(UserEntity::getId, UserEntity::getFullName, (a, b) -> a));

        return list.stream().map(a -> {
            InventoryItemEntity item = itemMap.get(a.getInventoryItemId());
            return new AdminInventoryControlDtos.RawAuditResponse(
                    a.getId(),
                    a.getAuditCode(),
                    a.getInventoryItemId(),
                    item != null ? item.getName() : "Nguyên liệu",
                    item != null ? item.getUnit() : "",
                    a.getTheoreticalQuantity(),
                    a.getActualQuantity(),
                    a.getVarianceQuantity(),
                    a.getVariancePercent(),
                    a.getCostImpactVnd(),
                    a.getDiscrepancyReport(),
                    a.getStatus(),
                    userMap.getOrDefault(a.getAuditedBy(), "Quản lý"),
                    a.getCreatedAt()
            );
        }).toList();
    }

    private List<AdminInventoryControlDtos.PoReturnNoteResponse> mapReturnNotes(List<PoReturnNoteEntity> list) {
        Set<UUID> poIds = list.stream().map(PoReturnNoteEntity::getPurchaseOrderId).collect(Collectors.toSet());
        Set<UUID> supplierIds = list.stream().map(PoReturnNoteEntity::getSupplierId).collect(Collectors.toSet());
        Set<UUID> itemIds = list.stream().map(PoReturnNoteEntity::getInventoryItemId).collect(Collectors.toSet());
        Set<UUID> userIds = list.stream().map(PoReturnNoteEntity::getCreatedBy).collect(Collectors.toSet());

        Map<UUID, PurchaseOrderEntity> poMap = purchaseOrderRepository.findAllById(poIds).stream()
                .collect(Collectors.toMap(PurchaseOrderEntity::getId, p -> p, (a, b) -> a));
        Map<UUID, SupplierEntity> supplierMap = supplierRepository.findAllById(supplierIds).stream()
                .collect(Collectors.toMap(SupplierEntity::getId, s -> s, (a, b) -> a));
        Map<UUID, InventoryItemEntity> itemMap = inventoryItemRepository.findAllById(itemIds).stream()
                .collect(Collectors.toMap(InventoryItemEntity::getId, i -> i, (a, b) -> a));
        Map<UUID, String> userMap = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(UserEntity::getId, UserEntity::getFullName, (a, b) -> a));

        return list.stream().map(r -> {
            PurchaseOrderEntity po = poMap.get(r.getPurchaseOrderId());
            SupplierEntity sup = supplierMap.get(r.getSupplierId());
            InventoryItemEntity item = itemMap.get(r.getInventoryItemId());
            return new AdminInventoryControlDtos.PoReturnNoteResponse(
                    r.getId(),
                    r.getReturnCode(),
                    r.getPurchaseOrderId(),
                    po != null ? po.getPoCode() : "PO",
                    r.getSupplierId(),
                    sup != null ? sup.getName() : "Nhà cung cấp",
                    r.getInventoryItemId(),
                    item != null ? item.getName() : "Nguyên liệu",
                    item != null ? item.getUnit() : "",
                    r.getReturnedQuantity(),
                    r.getUnitCostVnd(),
                    r.getDebtOffsetVnd(),
                    r.getReason(),
                    r.getEvidenceImageUrl(),
                    userMap.getOrDefault(r.getCreatedBy(), "Quản lý"),
                    r.getCreatedAt()
            );
        }).toList();
    }

    private String resolveKey(String h, String b) {
        if (h != null && !h.isBlank()) return h.trim();
        if (b != null && !b.isBlank()) return b.trim();
        return null;
    }
}
