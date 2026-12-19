package com.restaurantos.service;

import com.restaurantos.dto.PurchaseOrderDtos.CreatePurchaseOrderItemRequest;
import com.restaurantos.dto.PurchaseOrderDtos.CreatePurchaseOrderRequest;
import com.restaurantos.dto.PurchaseOrderDtos.PurchaseOrderItemResponse;
import com.restaurantos.dto.PurchaseOrderDtos.PurchaseOrderResponse;
import com.restaurantos.dto.PurchaseOrderDtos.ReceivePurchaseOrderItemRequest;
import com.restaurantos.dto.PurchaseOrderDtos.ReceivePurchaseOrderRequest;
import com.restaurantos.dto.SupplierSummaryResponse;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.PoReceiptEntity;
import com.restaurantos.entity.PurchaseOrderEntity;
import com.restaurantos.entity.PurchaseOrderItemEntity;
import com.restaurantos.entity.SupplierEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.exception.ResourceNotFoundException;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.PoReceiptRepository;
import com.restaurantos.repository.PurchaseOrderItemRepository;
import com.restaurantos.repository.PurchaseOrderRepository;
import com.restaurantos.repository.SupplierRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PurchaseOrderService {

    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter PO_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final int MAX_PO_CODE_RETRIES = 3;

    private final PurchaseOrderRepository purchaseOrderRepository;
    private final PurchaseOrderItemRepository purchaseOrderItemRepository;
    private final PurchaseOrderWriter purchaseOrderWriter;
    private final PoReceiptRepository poReceiptRepository;
    private final SupplierRepository supplierRepository;
    private final InventoryItemRepository inventoryItemRepository;
    private final InventoryService inventoryService;

    @Transactional(readOnly = true)
    public List<SupplierSummaryResponse> getActiveSuppliers() {
        return supplierRepository.findByIsActiveTrueOrderByNameAsc().stream()
                .map(s -> SupplierSummaryResponse.builder()
                        .id(s.getId())
                        .name(s.getName())
                        .build())
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PurchaseOrderResponse> getPurchaseOrders(String status, UUID supplierId, String q) {
        String normalizedStatus = status != null && !status.isBlank()
                ? status.trim().toUpperCase(Locale.ROOT)
                : null;
        String normalizedQuery = q != null && !q.isBlank()
                ? q.trim().toLowerCase(Locale.ROOT)
                : null;

        List<PurchaseOrderEntity> orders = purchaseOrderRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(po -> normalizedStatus == null || normalizedStatus.equalsIgnoreCase(po.getStatus()))
                .filter(po -> supplierId == null || supplierId.equals(po.getSupplierId()))
                .filter(po -> normalizedQuery == null
                        || (po.getPoCode() != null && po.getPoCode().toLowerCase(Locale.ROOT).contains(normalizedQuery)))
                .toList();

        if (orders.isEmpty()) {
            return List.of();
        }

        Set<UUID> supplierIds = orders.stream()
                .map(PurchaseOrderEntity::getSupplierId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, String> supplierNames = supplierIds.isEmpty()
                ? Map.of()
                : supplierRepository.findAllById(supplierIds).stream()
                        .collect(Collectors.toMap(SupplierEntity::getId, SupplierEntity::getName));

        List<UUID> poIds = orders.stream().map(PurchaseOrderEntity::getId).toList();
        List<PurchaseOrderItemEntity> allItems = purchaseOrderItemRepository.findByPoIdIn(poIds);
        Map<UUID, List<PurchaseOrderItemEntity>> itemsByPoId = allItems.stream()
                .collect(Collectors.groupingBy(PurchaseOrderItemEntity::getPoId));

        Set<UUID> invItemIds = allItems.stream()
                .map(PurchaseOrderItemEntity::getInventoryItemId)
                .collect(Collectors.toSet());
        Map<UUID, InventoryItemEntity> invItemMap = invItemIds.isEmpty()
                ? Map.of()
                : inventoryItemRepository.findAllById(invItemIds).stream()
                        .collect(Collectors.toMap(InventoryItemEntity::getId, i -> i));

        return orders.stream()
                .map(po -> toResponse(
                        po,
                        supplierNames.get(po.getSupplierId()),
                        itemsByPoId.getOrDefault(po.getId(), List.of()),
                        invItemMap))
                .toList();
    }

    @Transactional(readOnly = true)
    public PurchaseOrderResponse getPurchaseOrderById(UUID id) {
        PurchaseOrderEntity po = purchaseOrderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn mua hàng với ID: " + id));
        String supplierName = supplierRepository.findById(po.getSupplierId())
                .map(SupplierEntity::getName)
                .orElse(null);
        List<PurchaseOrderItemEntity> items = purchaseOrderItemRepository.findByPoId(id);
        Map<UUID, InventoryItemEntity> invItemMap = loadInventoryItemMap(items);
        return toResponse(po, supplierName, items, invItemMap);
    }

    @Transactional
    public PurchaseOrderResponse createPurchaseOrder(CreatePurchaseOrderRequest req) {
        if (req == null || req.getSupplierId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "supplierId không được để trống");
        }
        if (req.getItems() == null || req.getItems().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách nguyên liệu không được để trống");
        }

        UUID orderedBy = getCurrentUserId();

        SupplierEntity supplier = supplierRepository.findById(req.getSupplierId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy nhà cung cấp với ID: " + req.getSupplierId()));

        Set<UUID> uniqueItemIds = new HashSet<>();
        for (CreatePurchaseOrderItemRequest reqItem : req.getItems()) {
            if (reqItem.getItemId() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "itemId không được để trống");
            }
            if (!uniqueItemIds.add(reqItem.getItemId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Nguyên liệu không được lặp lại trong đơn mua hàng");
            }
        }
        List<UUID> itemIds = new ArrayList<>(uniqueItemIds);

        Map<UUID, InventoryItemEntity> invItemMap = inventoryItemRepository.findAllById(itemIds).stream()
                .collect(Collectors.toMap(InventoryItemEntity::getId, i -> i));

        BigDecimal totalCostDecimal = BigDecimal.ZERO;
        List<PurchaseOrderItemEntity> itemEntities = new ArrayList<>();
        UUID poId = UUID.randomUUID();

        for (CreatePurchaseOrderItemRequest reqItem : req.getItems()) {
            if (reqItem.getItemId() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "itemId không được để trống");
            }
            if (reqItem.getQuantityOrdered() == null || reqItem.getQuantityOrdered().compareTo(BigDecimal.ZERO) <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số lượng đặt phải lớn hơn 0");
            }
            if (reqItem.getUnitCost() == null || reqItem.getUnitCost() < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Đơn giá không được âm");
            }
            if (!invItemMap.containsKey(reqItem.getItemId())) {
                throw new ResourceNotFoundException("Không tìm thấy nguyên liệu với ID: " + reqItem.getItemId());
            }

            BigDecimal qty = reqItem.getQuantityOrdered().setScale(3, RoundingMode.HALF_UP);
            if (qty.compareTo(BigDecimal.ZERO) <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số lượng đặt phải lớn hơn 0");
            }

            totalCostDecimal = totalCostDecimal.add(qty.multiply(BigDecimal.valueOf(reqItem.getUnitCost())));

            itemEntities.add(PurchaseOrderItemEntity.builder()
                    .id(UUID.randomUUID())
                    .poId(poId)
                    .inventoryItemId(reqItem.getItemId())
                    .quantityOrdered(qty)
                    .quantityReceived(BigDecimal.ZERO.setScale(3, RoundingMode.HALF_UP))
                    .unitCost(reqItem.getUnitCost())
                    .qualityStatus("PENDING")
                    .rejectionReason(null)
                    .build());
        }

        long totalCost = totalCostDecimal.setScale(0, RoundingMode.HALF_UP).longValueExact();
        ZonedDateTime nowVn = ZonedDateTime.now(VIETNAM_ZONE);
        Instant now = nowVn.toInstant();
        String prefix = "PO-" + nowVn.format(PO_DATE_FMT) + "-";
        long seq = purchaseOrderRepository.countByPoCodeStartingWith(prefix) + 1;

        PurchaseOrderEntity savedPo = null;
        for (int attempt = 0; attempt < MAX_PO_CODE_RETRIES; attempt++) {
            String candidateCode = String.format("%s%02d", prefix, seq + attempt);
            if (purchaseOrderRepository.existsByPoCode(candidateCode)) {
                continue;
            }
            PurchaseOrderEntity po = PurchaseOrderEntity.builder()
                    .id(poId)
                    .poCode(candidateCode)
                    .supplierId(supplier.getId())
                    .totalCost(totalCost)
                    .status("DRAFT")
                    .orderedBy(orderedBy)
                    .receivedBy(null)
                    .receivedAt(null)
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
            try {
                savedPo = purchaseOrderWriter.insertPurchaseOrder(po, itemEntities);
                break;
            } catch (DataIntegrityViolationException ex) {
                if (attempt == MAX_PO_CODE_RETRIES - 1) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Không thể sinh mã PO duy nhất, vui lòng thử lại");
                }
            }
        }

        if (savedPo == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể sinh mã PO duy nhất, vui lòng thử lại");
        }

        return toResponse(savedPo, supplier.getName(), itemEntities, invItemMap);
    }

    @Transactional
    public PurchaseOrderResponse orderPurchaseOrder(UUID id) {
        PurchaseOrderEntity po = purchaseOrderRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn mua hàng với ID: " + id));

        if (!"DRAFT".equals(po.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Chỉ đơn hàng ở trạng thái DRAFT mới có thể đặt hàng");
        }

        Instant now = ZonedDateTime.now(VIETNAM_ZONE).toInstant();
        po.setStatus("ORDERED");
        po.setUpdatedAt(now);
        purchaseOrderRepository.save(po);

        return buildResponseForPo(po);
    }

    @Transactional
    public PurchaseOrderResponse receivePurchaseOrder(UUID id, ReceivePurchaseOrderRequest req, String idempotencyKey) {
        if (req == null || req.getItems() == null || req.getItems().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách nhận hàng không được để trống");
        }

        UUID performedBy = getCurrentUserId();
        String trimmedKey = idempotencyKey != null && !idempotencyKey.isBlank()
                ? idempotencyKey.trim()
                : null;

        if (trimmedKey != null) {
            Optional<PoReceiptEntity> existingReceipt = poReceiptRepository.findByIdempotencyKey(trimmedKey);
            if (existingReceipt.isPresent()) {
                if (!existingReceipt.get().getPoId().equals(id)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "idempotencyKey đã được sử dụng cho đơn mua hàng khác");
                }
                return getPurchaseOrderById(id);
            }
        }

        PurchaseOrderEntity po = purchaseOrderRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn mua hàng với ID: " + id));

        if (trimmedKey != null) {
            Optional<PoReceiptEntity> lockedReceipt = poReceiptRepository.findByIdempotencyKey(trimmedKey);
            if (lockedReceipt.isPresent()) {
                if (!lockedReceipt.get().getPoId().equals(id)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "idempotencyKey đã được sử dụng cho đơn mua hàng khác");
                }
                return buildResponseForPo(po);
            }
        }

        if (!"ORDERED".equals(po.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Chỉ đơn hàng ở trạng thái ORDERED mới có thể nhận hàng");
        }

        List<PurchaseOrderItemEntity> poItems = purchaseOrderItemRepository.findByPoIdForUpdate(id);
        Map<UUID, PurchaseOrderItemEntity> poItemByInvId = poItems.stream()
                .collect(Collectors.toMap(PurchaseOrderItemEntity::getInventoryItemId, i -> i));

        String supplierName = supplierRepository.findById(po.getSupplierId())
                .map(SupplierEntity::getName)
                .orElse(null);
        Instant now = ZonedDateTime.now(VIETNAM_ZONE).toInstant();

        // Validate all items before mutating stock
        Set<UUID> seenReceiveItemIds = new HashSet<>();
        for (ReceivePurchaseOrderItemRequest reqItem : req.getItems()) {
            if (reqItem.getItemId() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "itemId không được để trống");
            }
            if (!seenReceiveItemIds.add(reqItem.getItemId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Nguyên liệu không được lặp lại trong đơn mua hàng");
            }
            PurchaseOrderItemEntity poItem = poItemByInvId.get(reqItem.getItemId());
            if (poItem == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Nguyên liệu không thuộc đơn mua hàng này: " + reqItem.getItemId());
            }
            String qualityStatus = reqItem.getQualityStatus() != null
                    ? reqItem.getQualityStatus().trim().toUpperCase(Locale.ROOT)
                    : "";
            if (!"ACCEPTED".equals(qualityStatus) && !"REJECTED".equals(qualityStatus)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "qualityStatus phải là ACCEPTED hoặc REJECTED");
            }
            if ("REJECTED".equals(qualityStatus)
                    && (reqItem.getRejectionReason() == null || reqItem.getRejectionReason().isBlank())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Từ chối hàng bắt buộc phải có lý do (rejectionReason)");
            }
            if (reqItem.getQuantityReceived() == null || reqItem.getQuantityReceived().compareTo(BigDecimal.ZERO) < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số lượng nhận không được âm");
            }
            BigDecimal qty = reqItem.getQuantityReceived().setScale(3, RoundingMode.HALF_UP);
            BigDecimal currentReceived = poItem.getQuantityReceived() != null
                    ? poItem.getQuantityReceived()
                    : BigDecimal.ZERO;
            BigDecimal remaining = poItem.getQuantityOrdered().subtract(currentReceived);
            if (qty.compareTo(remaining) > 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Số lượng nhận vượt quá số lượng còn lại đã đặt");
            }
        }

        StringBuilder summaryBuilder = new StringBuilder();
        for (ReceivePurchaseOrderItemRequest reqItem : req.getItems()) {
            PurchaseOrderItemEntity poItem = poItemByInvId.get(reqItem.getItemId());
            String qualityStatus = reqItem.getQualityStatus().trim().toUpperCase(Locale.ROOT);
            BigDecimal qty = reqItem.getQuantityReceived().setScale(3, RoundingMode.HALF_UP);

            if ("ACCEPTED".equals(qualityStatus)) {
                if (qty.compareTo(BigDecimal.ZERO) > 0) {
                    InventoryItemEntity invItem = inventoryItemRepository.findByIdForUpdate(poItem.getInventoryItemId())
                            .orElseThrow(() -> new ResourceNotFoundException(
                                    "Không tìm thấy nguyên liệu với ID: " + poItem.getInventoryItemId()));
                    String notes = supplierName != null
                            ? "NCC: " + supplierName + " (" + po.getPoCode() + ")"
                            : po.getPoCode();
                    inventoryService.applyPurchaseIn(
                            invItem, qty, poItem.getUnitCost(), po.getId(), notes, null, performedBy, now);
                    BigDecimal updatedReceived = (poItem.getQuantityReceived() != null
                            ? poItem.getQuantityReceived()
                            : BigDecimal.ZERO).add(qty).setScale(3, RoundingMode.HALF_UP);
                    poItem.setQuantityReceived(updatedReceived);
                }
                poItem.setQualityStatus("ACCEPTED");
            } else {
                poItem.setQualityStatus("REJECTED");
                poItem.setRejectionReason(reqItem.getRejectionReason().trim());
            }

            if (!summaryBuilder.isEmpty()) {
                summaryBuilder.append("; ");
            }
            summaryBuilder.append(poItem.getInventoryItemId())
                    .append(":")
                    .append(qualityStatus)
                    .append(":")
                    .append(qty);
        }

        purchaseOrderItemRepository.saveAll(poItems);

        boolean allCompleted = poItems.stream().allMatch(item -> {
            BigDecimal received = item.getQuantityReceived() != null ? item.getQuantityReceived() : BigDecimal.ZERO;
            return received.compareTo(item.getQuantityOrdered()) >= 0
                    || "REJECTED".equals(item.getQualityStatus());
        });

        if (allCompleted) {
            po.setStatus("RECEIVED");
        }
        po.setReceivedBy(performedBy);
        po.setReceivedAt(now);
        po.setUpdatedAt(now);
        purchaseOrderRepository.save(po);

        if (trimmedKey != null) {
            poReceiptRepository.save(PoReceiptEntity.builder()
                    .id(UUID.randomUUID())
                    .poId(po.getId())
                    .idempotencyKey(trimmedKey)
                    .receivedBy(performedBy)
                    .payloadSummary(summaryBuilder.toString())
                    .createdAt(now)
                    .build());
        }

        Map<UUID, InventoryItemEntity> invItemMap = loadInventoryItemMap(poItems);
        return toResponse(po, supplierName, poItems, invItemMap);
    }

    @Transactional
    public PurchaseOrderResponse cancelPurchaseOrder(UUID id) {
        PurchaseOrderEntity po = purchaseOrderRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn mua hàng với ID: " + id));

        if (!"DRAFT".equals(po.getStatus()) && !"ORDERED".equals(po.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể hủy đơn hàng đã hoàn tất hoặc đã hủy");
        }

        List<PurchaseOrderItemEntity> items = purchaseOrderItemRepository.findByPoIdForUpdate(id);
        boolean hasPartialReceipt = items.stream()
                .anyMatch(item -> item.getQuantityReceived() != null
                        && item.getQuantityReceived().compareTo(BigDecimal.ZERO) > 0);
        if (hasPartialReceipt) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể hủy đơn hàng đã nhận một phần");
        }

        Instant now = ZonedDateTime.now(VIETNAM_ZONE).toInstant();
        po.setStatus("CANCELLED");
        po.setUpdatedAt(now);
        purchaseOrderRepository.save(po);

        return buildResponseForPo(po);
    }

    private PurchaseOrderResponse buildResponseForPo(PurchaseOrderEntity po) {
        String supplierName = supplierRepository.findById(po.getSupplierId())
                .map(SupplierEntity::getName)
                .orElse(null);
        List<PurchaseOrderItemEntity> items = purchaseOrderItemRepository.findByPoId(po.getId());
        Map<UUID, InventoryItemEntity> invItemMap = loadInventoryItemMap(items);
        return toResponse(po, supplierName, items, invItemMap);
    }

    private Map<UUID, InventoryItemEntity> loadInventoryItemMap(List<PurchaseOrderItemEntity> items) {
        Set<UUID> invItemIds = items.stream()
                .map(PurchaseOrderItemEntity::getInventoryItemId)
                .collect(Collectors.toSet());
        return invItemIds.isEmpty()
                ? Map.of()
                : inventoryItemRepository.findAllById(invItemIds).stream()
                        .collect(Collectors.toMap(InventoryItemEntity::getId, i -> i));
    }

    private PurchaseOrderResponse toResponse(
            PurchaseOrderEntity po,
            String supplierName,
            List<PurchaseOrderItemEntity> items,
            Map<UUID, InventoryItemEntity> invItemMap) {
        List<PurchaseOrderItemResponse> itemDtos = items.stream()
                .map(item -> {
                    InventoryItemEntity inv = invItemMap.get(item.getInventoryItemId());
                    return PurchaseOrderItemResponse.builder()
                            .id(item.getId())
                            .itemId(item.getInventoryItemId())
                            .itemName(inv != null ? inv.getName() : null)
                            .unit(inv != null ? inv.getUnit() : null)
                            .quantityOrdered(item.getQuantityOrdered())
                            .quantityReceived(item.getQuantityReceived())
                            .unitCost(item.getUnitCost())
                            .qualityStatus(item.getQualityStatus())
                            .rejectionReason(item.getRejectionReason())
                            .build();
                })
                .toList();

        return PurchaseOrderResponse.builder()
                .id(po.getId())
                .poCode(po.getPoCode())
                .supplierId(po.getSupplierId())
                .supplierName(supplierName)
                .totalCost(po.getTotalCost())
                .status(po.getStatus())
                .orderedBy(po.getOrderedBy())
                .receivedBy(po.getReceivedBy())
                .receivedAt(po.getReceivedAt())
                .items(itemDtos)
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .build();
    }

    private UUID getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UserEntity currentUser
                && currentUser.getId() != null) {
            return currentUser.getId();
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không xác định được người dùng hiện tại");
    }
}
