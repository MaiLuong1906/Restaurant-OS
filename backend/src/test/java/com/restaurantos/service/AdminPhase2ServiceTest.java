package com.restaurantos.service;

import com.restaurantos.dto.admin.AdminInventoryControlDtos;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.InventoryTransactionRepository;
import com.restaurantos.repository.PoReturnNoteRepository;
import com.restaurantos.repository.PurchaseOrderRepository;
import com.restaurantos.repository.RawInventoryAuditRepository;
import com.restaurantos.repository.SupplierRepository;
import com.restaurantos.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminPhase2ServiceTest {

    @Mock private RawInventoryAuditRepository rawAuditRepository;
    @Mock private PoReturnNoteRepository poReturnNoteRepository;
    @Mock private InventoryItemRepository inventoryItemRepository;
    @Mock private InventoryTransactionRepository inventoryTransactionRepository;
    @Mock private PurchaseOrderRepository purchaseOrderRepository;
    @Mock private SupplierRepository supplierRepository;
    @Mock private UserRepository userRepository;
    @Mock private AdminAuditLogRepository auditLogRepository;
    @Mock private ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    @Test
    void createRawAudit_blocksVarianceOver2PercentWithoutDiscrepancyReport() {
        UUID itemId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        InventoryItemEntity item = InventoryItemEntity.builder()
                .id(itemId)
                .name("Thịt bò Wagyu")
                .unit("kg")
                .currentStock(new BigDecimal("10.000"))
                .minimumThreshold(new BigDecimal("2.000"))
                .costPerUnit(1_500_000L)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        when(rawAuditRepository.findByIdempotencyKey("aud-1")).thenReturn(Optional.empty());
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));

        AdminInventoryControlService service = new AdminInventoryControlService(
                rawAuditRepository, poReturnNoteRepository, inventoryItemRepository,
                inventoryTransactionRepository, purchaseOrderRepository, supplierRepository,
                userRepository, auditLogRepository, messagingTemplateProvider);

        // 9.5 vs 10.0 = 5% variance (>2%) without report -> must reject 400
        assertThatThrownBy(() -> service.createRawAudit(
                new AdminInventoryControlDtos.CreateRawAuditRequest(itemId, new BigDecimal("9.500"), " ", "aud-1"),
                "aud-1",
                userId
        )).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void createRawAudit_acceptsVarianceOver2PercentWithReportAndFlagsAudit() {
        UUID itemId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        InventoryItemEntity item = InventoryItemEntity.builder()
                .id(itemId)
                .name("Thịt bò Wagyu")
                .unit("kg")
                .currentStock(new BigDecimal("10.000"))
                .minimumThreshold(new BigDecimal("2.000"))
                .costPerUnit(1_500_000L)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        when(rawAuditRepository.findByIdempotencyKey("aud-2")).thenReturn(Optional.empty());
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));
        when(rawAuditRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(inventoryItemRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(inventoryItemRepository.findAllById(any())).thenReturn(List.of(item));
        when(userRepository.findAllById(any())).thenReturn(List.of());

        AdminInventoryControlService service = new AdminInventoryControlService(
                rawAuditRepository, poReturnNoteRepository, inventoryItemRepository,
                inventoryTransactionRepository, purchaseOrderRepository, supplierRepository,
                userRepository, auditLogRepository, messagingTemplateProvider);

        AdminInventoryControlDtos.RawAuditResponse res = service.createRawAudit(
                new AdminInventoryControlDtos.CreateRawAuditRequest(
                        itemId, new BigDecimal("9.500"), "Hao hụt sơ chế lọc mỡ", "aud-2"),
                "aud-2",
                userId
        );

        assertThat(res.status()).isEqualTo("FLAGGED");
        assertThat(res.variancePercent()).isEqualByComparingTo("5.00");
        assertThat(res.costImpactVnd()).isEqualTo(-750_000L);
    }
}
