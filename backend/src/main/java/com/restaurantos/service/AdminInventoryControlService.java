package com.restaurantos.service;

import com.restaurantos.dto.admin.AdminInventoryControlDtos;
import com.restaurantos.entity.AdminAuditLogEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.InventoryTransactionEntity;
import com.restaurantos.entity.PoReturnNoteEntity;
import com.restaurantos.entity.PurchaseOrderEntity;
import com.restaurantos.entity.PurchaseOrderItemEntity;
import com.restaurantos.entity.RawInventoryAuditEntity;
import com.restaurantos.entity.SupplierEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.InventoryTransactionRepository;
import com.restaurantos.repository.PoReturnNoteRepository;
import com.restaurantos.repository.PurchaseOrderItemRepository;
import com.restaurantos.repository.PurchaseOrderRepository;
import com.restaurantos.repository.RawInventoryAuditRepository;
import com.restaurantos.repository.SupplierRepository;
import com.restaurantos.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
    private final PurchaseOrderItemRepository purchaseOrderItemRepository;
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
     * - Nếu |chênh lệch %| <= 2%: COMPLETED và cập nhật tồn kho ngay.
     * - Nếu |chênh lệch %| > 2%: bắt buộc biên bản, gắn cờ FLAGGED (approvedBy = null) và CHƯA điều chỉnh
     *   current_stock cho tới khi quản lý khác ký duyệt qua approveRawAudit (Separation of Duties).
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
        String auditCode = "AUD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);

        RawInventoryAuditEntity saved;
        try {
            saved = rawAuditRepository.save(RawInventoryAuditEntity.builder()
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
                    .approvedBy(abnormal ? null : auditorId)
                    .idempotencyKey(key)
                    .createdAt(now)
                    .build());
        } catch (DataIntegrityViolationException ex) {
            if (key != null) {
                Optional<RawInventoryAuditEntity> replay = rawAuditRepository.findByIdempotencyKey(key);
                if (replay.isPresent()) {
                    return mapRawAudits(List.of(replay.get())).get(0);
                }
            }
            throw ex;
        }

        // Chỉ tự động điều chỉnh số dư sổ cái nếu trong ngưỡng chuẩn <= 2%;
        // các phiên FLAGGED > 2% chờ phê duyệt từ người khác (approveRawAudit) mới cập nhật tồn kho.
        if (!abnormal) {
            applyAuditStockAdjustment(item, saved, actual, variance, costPerUnit, auditorId,
                    key != null ? "TXN-" + key : null, report, now);
        }

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("INVENTORY_AUDITED")
                .targetType("RAW_INVENTORY_AUDIT")
                .targetId(saved.getId())
                .actorId(auditorId)
                .approverId(abnormal ? null : auditorId)
                .reason("Kiểm kê nguyên liệu " + saved.getAuditCode()
                        + " (lệch " + saved.getVariancePercent() + "%, trạng thái " + saved.getStatus() + ")"
                        + (report.isEmpty() ? "" : ": " + report))
                .createdAt(now)
                .build());

        return mapRawAudits(List.of(saved)).get(0);
    }

    /**
     * UC_MGR_08: Phê duyệt biên bản kiểm kê lệch >2% (FLAGGED -> COMPLETED) & cập nhật số dư kho.
     * Chặn tự phê duyệt (Separation of Duties: approverId != auditedBy).
     */
    @Transactional
    public AdminInventoryControlDtos.RawAuditResponse approveRawAudit(UUID auditId, UUID approverId) {
        if (approverId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Chưa xác định người phê duyệt kiểm kê.");
        }
        RawInventoryAuditEntity audit = rawAuditRepository.findById(auditId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy phiên kiểm kê: " + auditId));

        if (!"FLAGGED".equalsIgnoreCase(audit.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Chỉ có thể phê duyệt phiên kiểm kê đang ở trạng thái FLAGGED (hiện tại: " + audit.getStatus() + ").");
        }
        if (Objects.equals(approverId, audit.getAuditedBy())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Không thể tự phê duyệt phiên kiểm kê vượt ngưỡng 2% do chính bạn lập (Separation of Duties).");
        }

        InventoryItemEntity item = inventoryItemRepository.findByIdForUpdate(audit.getInventoryItemId())
                .or(() -> inventoryItemRepository.findById(audit.getInventoryItemId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nguyên liệu trong kho."));

        Instant now = Instant.now();
        BigDecimal currentBefore = item.getCurrentStock() != null ? item.getCurrentStock() : BigDecimal.ZERO;
        BigDecimal actual = audit.getActualQuantity();
        BigDecimal adjustDelta = actual.subtract(currentBefore).setScale(3, RoundingMode.HALF_UP);
        long costPerUnit = item.getCostPerUnit() != null ? item.getCostPerUnit() : 0L;

        audit.setStatus("COMPLETED");
        audit.setApprovedBy(approverId);
        RawInventoryAuditEntity saved = rawAuditRepository.save(audit);

        applyAuditStockAdjustment(item, saved, actual, adjustDelta, costPerUnit, approverId,
                "TXN-APPROVE-" + audit.getId(),
                audit.getDiscrepancyReport() != null ? audit.getDiscrepancyReport() : "",
                now);

        auditLogRepository.save(AdminAuditLogEntity.builder()
                .id(UUID.randomUUID())
                .actionType("INVENTORY_AUDIT_APPROVED")
                .targetType("RAW_INVENTORY_AUDIT")
                .targetId(saved.getId())
                .actorId(audit.getAuditedBy())
                .approverId(approverId)
                .reason("Phê duyệt điều chỉnh tồn kho " + saved.getAuditCode() + " (lệch " + saved.getVariancePercent() + "%)")
                .createdAt(now)
                .build());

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
     * Kiểm tra trạng thái PO, xác thực nguyên liệu thuộc PO & không vượt số lượng đã nhập/đặt,
     * trừ tồn kho thực tế (nếu PO đã RECEIVED), ghi sổ cái inventory_transactions và cập nhật suppliers.debt_offset_vnd.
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

        String poStatus = po.getStatus() != null ? po.getStatus().trim().toUpperCase(Locale.ROOT) : "";
        if (!"RECEIVED".equals(poStatus) && !"ORDERED".equals(poStatus) && !"PARTIAL".equals(poStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Chỉ có thể lập biên bản trả hàng cho đơn PO ở trạng thái ORDERED/PARTIAL/RECEIVED (hiện tại: " + po.getStatus() + ").");
        }

        List<PurchaseOrderItemEntity> poItems = purchaseOrderItemRepository.findByPoId(po.getId());
        PurchaseOrderItemEntity matchedPoItem = poItems.stream()
                .filter(pi -> Objects.equals(pi.getInventoryItemId(), request.inventoryItemId()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Nguyên liệu yêu cầu trả hàng không nằm trong danh sách mặt hàng của đơn PO này."));

        BigDecimal maxReturnable = "RECEIVED".equals(poStatus) || "PARTIAL".equals(poStatus)
                ? (matchedPoItem.getQuantityReceived() != null ? matchedPoItem.getQuantityReceived() : BigDecimal.ZERO)
                : (matchedPoItem.getQuantityOrdered() != null ? matchedPoItem.getQuantityOrdered() : BigDecimal.ZERO);

        BigDecimal alreadyReturned = poReturnNoteRepository.findByPurchaseOrderIdOrderByCreatedAtDesc(po.getId()).stream()
                .filter(r -> Objects.equals(r.getInventoryItemId(), request.inventoryItemId()))
                .map(r -> r.getReturnedQuantity() != null ? r.getReturnedQuantity() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal remainingReturnable = maxReturnable.subtract(alreadyReturned);
        if (request.returnedQuantity().compareTo(remainingReturnable) > 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Số lượng trả (" + request.returnedQuantity() + ") vượt quá số lượng tối đa có thể trả còn lại của đơn PO ("
                            + remainingReturnable.max(BigDecimal.ZERO) + ").");
        }

        InventoryItemEntity item = inventoryItemRepository.findByIdForUpdate(request.inventoryItemId())
                .or(() -> inventoryItemRepository.findById(request.inventoryItemId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nguyên liệu."));

        Instant now = Instant.now();
        String code = "RTN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);

        boolean needsStockDeduction = "RECEIVED".equals(poStatus) || "PARTIAL".equals(poStatus);
        BigDecimal currentStock = item.getCurrentStock() != null ? item.getCurrentStock() : BigDecimal.ZERO;
        if (needsStockDeduction && currentStock.compareTo(request.returnedQuantity()) < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Tồn kho hiện tại (" + currentStock + ") không đủ để xuất trả NCC (" + request.returnedQuantity() + ").");
        }

        long debtOffsetVnd = request.returnedQuantity()
                .multiply(BigDecimal.valueOf(request.unitCostVnd()))
                .setScale(0, RoundingMode.HALF_UP)
                .longValue();

        // Lưu biên bản (kèm unique idempotencyKey) TRƯỚC khi trừ kho/công nợ để chống double-deduct khi race
        PoReturnNoteEntity saved;
        try {
            saved = poReturnNoteRepository.save(PoReturnNoteEntity.builder()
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
        } catch (DataIntegrityViolationException ex) {
            if (key != null) {
                Optional<PoReturnNoteEntity> replay = poReturnNoteRepository.findByIdempotencyKey(key);
                if (replay.isPresent()) {
                    return mapReturnNotes(List.of(replay.get())).get(0);
                }
            }
            throw ex;
        }

        // Nếu hàng đã nhập kho (RECEIVED/PARTIAL) -> xuất kho trả NCC & ghi sổ cái inventory_transactions
        if (needsStockDeduction) {
            BigDecimal newStock = currentStock.subtract(request.returnedQuantity()).setScale(3, RoundingMode.HALF_UP);
            item.setCurrentStock(newStock);
            item.setUpdatedAt(now);
            inventoryItemRepository.save(item);

            inventoryTransactionRepository.save(InventoryTransactionEntity.builder()
                    .id(UUID.randomUUID())
                    .inventoryItemId(item.getId())
                    .transactionType("PO_RETURN")
                    .quantityChange(request.returnedQuantity().negate())
                    .balanceAfter(newStock)
                    .costPrice(request.unitCostVnd())
                    .referenceId(po.getId())
                    .notes("Trả hàng NCC " + code + " (PO " + po.getPoCode() + "): " + request.reason().trim())
                    .idempotencyKey(key != null ? "TXN-RTN-" + key : null)
                    .performedBy(actorId)
                    .createdAt(now)
                    .build());

            broadcastStockUpdateAfterCommit("PO_RETURNED", item.getId(), newStock, now);
        }

        // Ghi nhận lũy kế cấn trừ công nợ trực tiếp trên hồ sơ Nhà cung cấp
        if (po.getSupplierId() != null) {
            supplierRepository.findById(po.getSupplierId()).ifPresent(supplier -> {
                long prevOffset = supplier.getDebtOffsetVnd() != null ? supplier.getDebtOffsetVnd() : 0L;
                supplier.setDebtOffsetVnd(prevOffset + debtOffsetVnd);
                supplier.setUpdatedAt(now);
                supplierRepository.save(supplier);
            });
        }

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

    private void applyAuditStockAdjustment(
            InventoryItemEntity item,
            RawInventoryAuditEntity audit,
            BigDecimal actual,
            BigDecimal variance,
            long costPerUnit,
            UUID performerId,
            String txnIdempotencyKey,
            String report,
            Instant now
    ) {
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
                    .referenceId(audit.getId())
                    .notes("Kiểm kê " + audit.getAuditCode() + (report.isEmpty() ? "" : ": " + report))
                    .idempotencyKey(txnIdempotencyKey)
                    .performedBy(performerId)
                    .createdAt(now)
                    .build());
        }

        broadcastStockUpdateAfterCommit("INVENTORY_AUDITED", item.getId(), actual, now);
    }

    private void broadcastStockUpdateAfterCommit(String eventType, UUID itemId, BigDecimal currentStock, Instant now) {
        SimpMessagingTemplate template = messagingTemplateProvider.getIfAvailable();
        if (template == null) return;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", eventType);
        payload.put("inventoryItemId", itemId);
        payload.put("currentStock", currentStock);
        payload.put("timestamp", now);
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    template.convertAndSend("/topic/inventory/stock", payload);
                }
            });
        } else {
            template.convertAndSend("/topic/inventory/stock", payload);
        }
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
