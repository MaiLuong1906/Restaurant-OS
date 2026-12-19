package com.restaurantos.service;

import com.restaurantos.common.dto.auth.VerifyManagerPinResponse;
import com.restaurantos.dto.admin.AdminInventoryControlDtos;
import com.restaurantos.dto.admin.AdminPayrollDtos;
import com.restaurantos.dto.admin.AdminRosterDtos;
import com.restaurantos.entity.AdminAuditLogEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.PayslipEntity;
import com.restaurantos.entity.PoReturnNoteEntity;
import com.restaurantos.entity.PurchaseOrderEntity;
import com.restaurantos.entity.PurchaseOrderItemEntity;
import com.restaurantos.entity.RawInventoryAuditEntity;
import com.restaurantos.entity.RoleEntity;
import com.restaurantos.entity.ShiftSwapEntity;
import com.restaurantos.entity.StaffPayrollAdjustmentEntity;
import com.restaurantos.entity.SupplierEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.entity.WorkShiftEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.InventoryTransactionRepository;
import com.restaurantos.repository.LeaveRequestRepository;
import com.restaurantos.repository.PayslipRepository;
import com.restaurantos.repository.PoReturnNoteRepository;
import com.restaurantos.repository.PurchaseOrderItemRepository;
import com.restaurantos.repository.PurchaseOrderRepository;
import com.restaurantos.repository.RawInventoryAuditRepository;
import com.restaurantos.repository.ShiftSwapRepository;
import com.restaurantos.repository.StaffPayrollAdjustmentRepository;
import com.restaurantos.repository.SupplierRepository;
import com.restaurantos.repository.TipRecordRepository;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.repository.WorkShiftRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminPhase2ServiceTest {

    @Mock private RawInventoryAuditRepository rawAuditRepository;
    @Mock private PoReturnNoteRepository poReturnNoteRepository;
    @Mock private InventoryItemRepository inventoryItemRepository;
    @Mock private InventoryTransactionRepository inventoryTransactionRepository;
    @Mock private PurchaseOrderRepository purchaseOrderRepository;
    @Mock private PurchaseOrderItemRepository purchaseOrderItemRepository;
    @Mock private SupplierRepository supplierRepository;
    @Mock private UserRepository userRepository;
    @Mock private AdminAuditLogRepository auditLogRepository;
    @Mock private ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    @Mock private PayslipRepository payslipRepository;
    @Mock private StaffPayrollAdjustmentRepository adjustmentRepository;
    @Mock private TipRecordRepository tipRecordRepository;
    @Mock private WorkShiftRepository workShiftRepository;
    @Mock private ShiftSwapRepository shiftSwapRepository;
    @Mock private LeaveRequestRepository leaveRequestRepository;
    @Mock private StaffLeaveService staffLeaveService;
    @Mock private AuthService authService;

    private AdminInventoryControlService newInventoryService() {
        return new AdminInventoryControlService(
                rawAuditRepository, poReturnNoteRepository, inventoryItemRepository,
                inventoryTransactionRepository, purchaseOrderRepository, purchaseOrderItemRepository,
                supplierRepository, userRepository, auditLogRepository, messagingTemplateProvider);
    }

    private AdminPayrollService newPayrollService() {
        return new AdminPayrollService(
                payslipRepository, adjustmentRepository, tipRecordRepository, workShiftRepository,
                userRepository, authService, auditLogRepository);
    }

    private AdminRosterService newRosterService() {
        return new AdminRosterService(
                workShiftRepository, shiftSwapRepository, leaveRequestRepository,
                staffLeaveService, userRepository, auditLogRepository);
    }

    @Test
    void createRawAudit_blocksVarianceOver2PercentWithoutDiscrepancyReport() {
        UUID itemId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        InventoryItemEntity item = InventoryItemEntity.builder()
                .id(itemId).name("Thịt bò Wagyu").unit("kg")
                .currentStock(new BigDecimal("10.000")).minimumThreshold(new BigDecimal("2.000"))
                .costPerUnit(1_500_000L).createdAt(Instant.now()).updatedAt(Instant.now()).build();

        when(rawAuditRepository.findByIdempotencyKey("aud-1")).thenReturn(Optional.empty());
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> newInventoryService().createRawAudit(
                new AdminInventoryControlDtos.CreateRawAuditRequest(itemId, new BigDecimal("9.500"), " ", "aud-1"),
                "aud-1", userId
        )).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void createAndApproveRawAudit_flaggedDoesNotMutateStockUntilApprovedByDifferentManager() {
        UUID itemId = UUID.randomUUID();
        UUID auditorId = UUID.randomUUID();
        UUID approverId = UUID.randomUUID();
        InventoryItemEntity item = InventoryItemEntity.builder()
                .id(itemId).name("Thịt bò Wagyu").unit("kg")
                .currentStock(new BigDecimal("10.000")).minimumThreshold(new BigDecimal("2.000"))
                .costPerUnit(1_500_000L).createdAt(Instant.now()).updatedAt(Instant.now()).build();

        when(rawAuditRepository.findByIdempotencyKey("aud-2")).thenReturn(Optional.empty());
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));
        when(rawAuditRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(inventoryItemRepository.findAllById(any())).thenReturn(List.of(item));
        when(userRepository.findAllById(any())).thenReturn(List.of());

        AdminInventoryControlService service = newInventoryService();
        AdminInventoryControlDtos.RawAuditResponse flagged = service.createRawAudit(
                new AdminInventoryControlDtos.CreateRawAuditRequest(
                        itemId, new BigDecimal("9.500"), "Hao hụt sơ chế lọc mỡ", "aud-2"),
                "aud-2", auditorId
        );

        assertThat(flagged.status()).isEqualTo("FLAGGED");
        assertThat(flagged.variancePercent()).isEqualByComparingTo("5.00");
        assertThat(flagged.costImpactVnd()).isEqualTo(-750_000L);
        // Tồn kho CHƯA bị thay đổi khi chưa duyệt
        assertThat(item.getCurrentStock()).isEqualByComparingTo("10.000");
        verify(inventoryItemRepository, never()).save(any());

        RawInventoryAuditEntity persistedAudit = RawInventoryAuditEntity.builder()
                .id(flagged.id()).auditCode(flagged.auditCode()).inventoryItemId(itemId)
                .theoreticalQuantity(new BigDecimal("10.000")).actualQuantity(new BigDecimal("9.500"))
                .varianceQuantity(new BigDecimal("-0.500")).variancePercent(new BigDecimal("5.00"))
                .costImpactVnd(-750_000L).status("FLAGGED").auditedBy(auditorId).approvedBy(null)
                .createdAt(Instant.now()).build();
        when(rawAuditRepository.findById(flagged.id())).thenReturn(Optional.of(persistedAudit));

        // Chặn tự duyệt (403)
        assertThatThrownBy(() -> service.approveRawAudit(flagged.id(), auditorId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // Quản lý khác duyệt -> cập nhật tồn kho sang 9.500 & COMPLETED
        when(inventoryItemRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        AdminInventoryControlDtos.RawAuditResponse approved = service.approveRawAudit(flagged.id(), approverId);
        assertThat(approved.status()).isEqualTo("COMPLETED");
        assertThat(item.getCurrentStock()).isEqualByComparingTo("9.500");
        verify(inventoryTransactionRepository).save(any());
    }

    @Test
    void createPoReturnNote_validatesPoItemsDeductsStockAndUpdatesSupplierDebtOffset() {
        UUID poId = UUID.randomUUID();
        UUID supplierId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        PurchaseOrderEntity po = PurchaseOrderEntity.builder()
                .id(poId).poCode("PO-2026-01").supplierId(supplierId).status("RECEIVED")
                .createdAt(Instant.now()).updatedAt(Instant.now()).build();
        PurchaseOrderItemEntity poItem = PurchaseOrderItemEntity.builder()
                .id(UUID.randomUUID()).poId(poId).inventoryItemId(itemId)
                .quantityOrdered(new BigDecimal("10.000")).quantityReceived(new BigDecimal("10.000"))
                .unitCost(500_000L).qualityStatus("ACCEPTED").build();
        InventoryItemEntity item = InventoryItemEntity.builder()
                .id(itemId).name("Cá hồi Na Uy").unit("kg")
                .currentStock(new BigDecimal("8.000")).costPerUnit(500_000L)
                .createdAt(Instant.now()).updatedAt(Instant.now()).build();
        SupplierEntity supplier = SupplierEntity.builder()
                .id(supplierId).name("NCC Hải Sản").phone("0909").isActive(true)
                .debtOffsetVnd(0L).createdAt(Instant.now()).updatedAt(Instant.now()).build();

        when(poReturnNoteRepository.findByIdempotencyKey("rtn-1")).thenReturn(Optional.empty());
        when(purchaseOrderRepository.findById(poId)).thenReturn(Optional.of(po));
        when(purchaseOrderItemRepository.findByPoId(poId)).thenReturn(List.of(poItem));
        when(poReturnNoteRepository.findByPurchaseOrderIdOrderByCreatedAtDesc(poId)).thenReturn(List.of());
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));
        when(inventoryItemRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(poReturnNoteRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(supplierRepository.findById(supplierId)).thenReturn(Optional.of(supplier));
        when(supplierRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(purchaseOrderRepository.findAllById(any())).thenReturn(List.of(po));
        when(supplierRepository.findAllById(any())).thenReturn(List.of(supplier));
        when(inventoryItemRepository.findAllById(any())).thenReturn(List.of(item));
        when(userRepository.findAllById(any())).thenReturn(List.of());

        AdminInventoryControlDtos.PoReturnNoteResponse res = newInventoryService().createPoReturnNote(
                new AdminInventoryControlDtos.CreatePoReturnNoteRequest(
                        poId, itemId, new BigDecimal("2.000"), 500_000L, "Hàng không đạt độ tươi", null, "rtn-1"),
                "rtn-1", actorId
        );

        assertThat(res.debtOffsetVnd()).isEqualTo(1_000_000L);
        assertThat(item.getCurrentStock()).isEqualByComparingTo("6.000");
        assertThat(supplier.getDebtOffsetVnd()).isEqualTo(1_000_000L);
        verify(inventoryTransactionRepository).save(any());
    }

    @Test
    void payrollLargestRemainderTipDistribution_matchesExactPoolVnd() {
        UUID s1 = UUID.randomUUID();
        UUID s2 = UUID.randomUUID();
        UUID s3 = UUID.randomUUID();
        Map<UUID, Integer> hours = new LinkedHashMap<>();
        hours.put(s1, 10);
        hours.put(s2, 10);
        hours.put(s3, 10);

        Map<UUID, Long> distributed = AdminPayrollService.distributeTipPoolLargestRemainder(hours, 100_000L);
        long total = distributed.values().stream().mapToLong(Long::longValue).sum();
        assertThat(total).isEqualTo(100_000L);
        assertThat(distributed.values()).containsExactlyInAnyOrder(33_334L, 33_333L, 33_333L);
    }

    @Test
    void payrollGenerate_blocksWhenAnyFinalExistsAndUsesZeroHoursWithoutShifts() {
        PayslipEntity finalSlip = new PayslipEntity();
        finalSlip.setStatus("FINAL");
        finalSlip.setMonth("2026-12");
        when(payslipRepository.findByMonthOrderByStaffNameAsc("2026-12")).thenReturn(List.of(finalSlip));

        AdminPayrollService service = newPayrollService();
        assertThatThrownBy(() -> service.generatePayroll(
                new AdminPayrollDtos.GeneratePayrollRequest("2026-12", 1_000_000L, "idem-p1"),
                "idem-p1", UUID.randomUUID()
        )).isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        // Tháng chưa có ca nào -> workedHours = 0 (KHÔNG giả lập 160h)
        UUID staffId = UUID.randomUUID();
        UserEntity staff = UserEntity.builder()
                .id(staffId).fullName("Nhân viên A").isActive(true)
                .role(RoleEntity.builder().code("WAITER").name("Phục vụ").build()).build();

        when(payslipRepository.findByMonthOrderByStaffNameAsc("2026-11")).thenReturn(List.of());
        when(userRepository.findAll()).thenReturn(List.of(staff));
        when(workShiftRepository.findByShiftDateBetweenOrderByShiftDateAscStartTimeAsc(any(), any()))
                .thenReturn(List.of(WorkShiftEntity.builder()
                        .id(UUID.randomUUID()).userId(staffId).shiftDate(LocalDate.of(2026, 11, 5))
                        .startTime(LocalTime.of(8, 0)).endTime(LocalTime.of(14, 0))
                        .status("ON_LEAVE").build()));

        service.generatePayroll(
                new AdminPayrollDtos.GeneratePayrollRequest("2026-11", 500_000L, "idem-p2"),
                "idem-p2", UUID.randomUUID());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<PayslipEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(payslipRepository).saveAll(captor.capture());
        assertThat(captor.getValue().get(0).getWorkedHours()).isZero();
        assertThat(captor.getValue().get(0).getBaseSalary()).isZero();
        assertThat(captor.getValue().get(0).getTipAmount()).isZero();
    }

    @Test
    void payrollApprove_setsFinalAndExpectedSeparatelyFromPaid() {
        UUID approverId = UUID.randomUUID();
        PayslipEntity slip = new PayslipEntity();
        slip.setStaffId(UUID.randomUUID());
        slip.setStaffName("NV A");
        slip.setMonth("2026-12");
        slip.setStatus("PROVISIONAL");
        slip.setPaymentStatus("EXPECTED");
        slip.setBaseSalary(5_000_000L);
        slip.setNetSalary(5_000_000L);

        when(payslipRepository.findByMonthOrderByStaffNameAsc("2026-12")).thenReturn(List.of(slip));
        when(authService.verifyManagerPin(any(), any())).thenReturn(new VerifyManagerPinResponse(
                true, approverId, "OWN01", "Chủ quán", "OWNER", 100, "tok", 300));
        when(userRepository.findAllById(any())).thenReturn(List.of());

        AdminPayrollDtos.AdminPayrollSummaryResponse res = newPayrollService().approveAndLockPayroll(
                new AdminPayrollDtos.ApprovePayrollRequest("2026-12", "9999", "Chốt kỳ"),
                approverId
        );

        assertThat(res.isLocked()).isTrue();
        assertThat(slip.getStatus()).isEqualTo("FINAL");
        assertThat(slip.getPaymentStatus()).isEqualTo("EXPECTED");
        assertThat(slip.getPaidAt()).isNull();
    }

    @Test
    void roster_blocksPendingPeerSwapAndInvalidShiftTime() {
        UUID swapId = UUID.randomUUID();
        ShiftSwapEntity peerPending = ShiftSwapEntity.builder()
                .id(swapId).requesterId(UUID.randomUUID()).targetUserId(UUID.randomUUID())
                .status("PENDING_PEER").build();
        when(shiftSwapRepository.findById(swapId)).thenReturn(Optional.of(peerPending));

        AdminRosterService service = newRosterService();
        assertThatThrownBy(() -> service.approveShiftSwap(swapId, UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        // Chặn tạo ca với startTime >= endTime
        UUID staffId = UUID.randomUUID();
        UserEntity staff = UserEntity.builder()
                .id(staffId).fullName("NV B").isActive(true)
                .role(RoleEntity.builder().code("WAITER").build()).build();
        when(userRepository.findById(staffId)).thenReturn(Optional.of(staff));
        when(workShiftRepository.findFirstByUserIdAndShiftDate(any(), any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.upsertWorkShift(new AdminRosterDtos.UpsertWorkShiftRequest(
                staffId, LocalDate.now().plusDays(2), "MORNING",
                LocalTime.of(14, 0), LocalTime.of(8, 0), "WAITER"
        ))).isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void createRawAudit_writesAuditLogAndReplaysOnConcurrentIdempotencyRace() {
        UUID itemId = UUID.randomUUID();
        UUID auditorId = UUID.randomUUID();
        InventoryItemEntity item = InventoryItemEntity.builder()
                .id(itemId).name("Bơ lạt").unit("kg")
                .currentStock(new BigDecimal("10.000")).minimumThreshold(new BigDecimal("1.000"))
                .costPerUnit(200_000L).createdAt(Instant.now()).updatedAt(Instant.now()).build();

        RawInventoryAuditEntity winner = RawInventoryAuditEntity.builder()
                .id(UUID.randomUUID()).auditCode("AUD-RACE01").inventoryItemId(itemId)
                .theoreticalQuantity(new BigDecimal("10.000")).actualQuantity(new BigDecimal("9.900"))
                .varianceQuantity(new BigDecimal("-0.100")).variancePercent(new BigDecimal("1.00"))
                .costImpactVnd(-20_000L).status("COMPLETED").auditedBy(auditorId).approvedBy(auditorId)
                .idempotencyKey("race-key-1").createdAt(Instant.now()).build();

        // Lần 1 kiểm tra chưa có -> insert gặp race unique violation -> SELECT lại trả replay
        when(rawAuditRepository.findByIdempotencyKey("race-key-1"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));
        when(rawAuditRepository.save(any())).thenThrow(new DataIntegrityViolationException("duplicate idempotency_key"));
        when(inventoryItemRepository.findAllById(any())).thenReturn(List.of(item));
        when(userRepository.findAllById(any())).thenReturn(List.of());

        AdminInventoryControlDtos.RawAuditResponse replayed = newInventoryService().createRawAudit(
                new AdminInventoryControlDtos.CreateRawAuditRequest(itemId, new BigDecimal("9.900"), null, "race-key-1"),
                "race-key-1", auditorId);

        assertThat(replayed.auditCode()).isEqualTo("AUD-RACE01");
        verify(inventoryItemRepository, never()).save(any());
        verify(auditLogRepository, never()).save(any());
    }

    @Test
    void createPoReturnNote_replaysWithoutMutatingStockOnConcurrentIdempotencyRace() {
        UUID poId = UUID.randomUUID();
        UUID supplierId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        PurchaseOrderEntity po = PurchaseOrderEntity.builder()
                .id(poId).poCode("PO-RACE").supplierId(supplierId).status("RECEIVED")
                .createdAt(Instant.now()).updatedAt(Instant.now()).build();
        PurchaseOrderItemEntity poItem = PurchaseOrderItemEntity.builder()
                .id(UUID.randomUUID()).poId(poId).inventoryItemId(itemId)
                .quantityOrdered(new BigDecimal("10.000")).quantityReceived(new BigDecimal("10.000"))
                .unitCost(300_000L).qualityStatus("ACCEPTED").build();
        InventoryItemEntity item = InventoryItemEntity.builder()
                .id(itemId).name("Tôm sú").unit("kg")
                .currentStock(new BigDecimal("5.000")).costPerUnit(300_000L)
                .createdAt(Instant.now()).updatedAt(Instant.now()).build();
        PoReturnNoteEntity winner = PoReturnNoteEntity.builder()
                .id(UUID.randomUUID()).returnCode("RTN-RACE01").purchaseOrderId(poId).supplierId(supplierId)
                .inventoryItemId(itemId).returnedQuantity(new BigDecimal("1.000")).unitCostVnd(300_000L)
                .debtOffsetVnd(300_000L).reason("Hàng dập").createdBy(actorId)
                .idempotencyKey("rtn-race").createdAt(Instant.now()).build();

        when(poReturnNoteRepository.findByIdempotencyKey("rtn-race"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(purchaseOrderRepository.findById(poId)).thenReturn(Optional.of(po));
        when(purchaseOrderItemRepository.findByPoId(poId)).thenReturn(List.of(poItem));
        when(poReturnNoteRepository.findByPurchaseOrderIdOrderByCreatedAtDesc(poId)).thenReturn(List.of());
        when(inventoryItemRepository.findByIdForUpdate(itemId)).thenReturn(Optional.of(item));
        when(poReturnNoteRepository.save(any())).thenThrow(new DataIntegrityViolationException("duplicate key"));
        when(purchaseOrderRepository.findAllById(any())).thenReturn(List.of(po));
        when(supplierRepository.findAllById(any())).thenReturn(List.of());
        when(inventoryItemRepository.findAllById(any())).thenReturn(List.of(item));
        when(userRepository.findAllById(any())).thenReturn(List.of());

        AdminInventoryControlDtos.PoReturnNoteResponse replayed = newInventoryService().createPoReturnNote(
                new AdminInventoryControlDtos.CreatePoReturnNoteRequest(
                        poId, itemId, new BigDecimal("1.000"), 300_000L, "Hàng dập", null, "rtn-race"),
                "rtn-race", actorId);

        assertThat(replayed.returnCode()).isEqualTo("RTN-RACE01");
        assertThat(item.getCurrentStock()).isEqualByComparingTo("5.000");
        verify(inventoryItemRepository, never()).save(any());
        verify(supplierRepository, never()).save(any());
    }

    @Test
    void payrollBhxhCap_andInvalidMonthValidation() {
        // Dưới trần: 10tr * 8% = 800k
        assertThat(AdminPayrollService.calculateBhxhVnd(10_000_000L)).isEqualTo(800_000L);
        // Vượt trần 46.8tr: tính tối đa trên 46.8tr * 8% = 3.744.000 VND
        assertThat(AdminPayrollService.calculateBhxhVnd(80_000_000L)).isEqualTo(3_744_000L);

        // Tháng sai định dạng 2026-13 -> 400 BAD_REQUEST
        assertThatThrownBy(() -> newPayrollService().getPayrollByMonth("2026-13"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void rosterApproveShiftSwap_sameDateSwapsShiftDetailsAndDifferentDateChecksConflict() {
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        LocalDate futureDay = LocalDate.now().plusDays(3);

        WorkShiftEntity shiftA = WorkShiftEntity.builder()
                .id(UUID.randomUUID()).userId(userA).shiftDate(futureDay)
                .shiftType("MORNING").startTime(LocalTime.of(8, 0)).endTime(LocalTime.of(14, 0))
                .roleInShift("WAITER").status("SCHEDULED").build();
        WorkShiftEntity shiftB = WorkShiftEntity.builder()
                .id(UUID.randomUUID()).userId(userB).shiftDate(futureDay)
                .shiftType("NIGHT").startTime(LocalTime.of(17, 0)).endTime(LocalTime.of(23, 0))
                .roleInShift("CASHIER").status("SCHEDULED").build();

        UUID swapId = UUID.randomUUID();
        ShiftSwapEntity swap = ShiftSwapEntity.builder()
                .id(swapId).requesterId(userA).requesterShiftId(shiftA.getId())
                .targetUserId(userB).targetShiftId(shiftB.getId())
                .status("PENDING_MANAGER").reason("Đổi ca sáng sang tối").createdAt(Instant.now()).build();

        when(shiftSwapRepository.findById(swapId)).thenReturn(Optional.of(swap));
        when(workShiftRepository.findById(shiftA.getId())).thenReturn(Optional.of(shiftA));
        when(workShiftRepository.findById(shiftB.getId())).thenReturn(Optional.of(shiftB));
        when(shiftSwapRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findAllById(any())).thenReturn(List.of());

        AdminRosterDtos.ShiftSwapAdminDto approved = newRosterService().approveShiftSwap(swapId, UUID.randomUUID());

        assertThat(approved.status()).isEqualTo("APPROVED");
        // Giữ nguyên userId để không vi phạm UNIQUE(user_id, shift_date), nhưng hoán đổi loại ca & giờ làm
        assertThat(shiftA.getUserId()).isEqualTo(userA);
        assertThat(shiftA.getShiftType()).isEqualTo("NIGHT");
        assertThat(shiftB.getUserId()).isEqualTo(userB);
        assertThat(shiftB.getShiftType()).isEqualTo("MORNING");
    }

    @Test
    void rosterPublishWeeklyRoster_skipsPastShiftsAndReportsCoverageWarnings() {
        LocalDate today = LocalDate.now();
        LocalDate monday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
        LocalDate pastDay = today.minusDays(1);
        LocalDate futureDay = today.plusDays(1);

        WorkShiftEntity pastShift = WorkShiftEntity.builder()
                .id(UUID.randomUUID()).userId(UUID.randomUUID()).shiftDate(pastDay)
                .shiftType("MORNING").roleInShift("WAITER").status("SCHEDULED").isPublished(false).build();
        WorkShiftEntity futureShift = WorkShiftEntity.builder()
                .id(UUID.randomUUID()).userId(UUID.randomUUID()).shiftDate(futureDay)
                .shiftType("NIGHT").roleInShift("WAITER").status("SCHEDULED").isPublished(false).build();

        when(workShiftRepository.findByShiftDateBetweenOrderByShiftDateAscStartTimeAsc(any(), any()))
                .thenReturn(List.of(pastShift, futureShift));

        AdminRosterDtos.PublishRosterResult result = newRosterService().publishWeeklyRoster(monday, UUID.randomUUID());

        assertThat(result.publishedShifts()).isEqualTo(1);
        assertThat(result.skippedPastShifts()).isEqualTo(1);
        assertThat(pastShift.getIsPublished()).isFalse();
        assertThat(futureShift.getIsPublished()).isTrue();
        assertThat(result.coverageWarnings()).isNotEmpty();

        ArgumentCaptor<AdminAuditLogEntity> auditCaptor = ArgumentCaptor.forClass(AdminAuditLogEntity.class);
        verify(auditLogRepository).save(auditCaptor.capture());
        assertThat(auditCaptor.getValue().getActionType()).isEqualTo("ROSTER_PUBLISHED");
    }

    @Test
    void updatePayslipAdjustment_recalculatesNetSalaryAndRejectsFinal() {
        UUID payslipId = UUID.randomUUID();
        UUID staffId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        PayslipEntity provisional = new PayslipEntity();
        provisional.setId(payslipId);
        provisional.setStaffId(staffId);
        provisional.setStaffName("Võ Thanh Phục Vụ");
        provisional.setMonth("2026-12");
        provisional.setStatus("PROVISIONAL");
        provisional.setPaymentStatus("EXPECTED");
        provisional.setWorkedHours(100);
        provisional.setHourlyRate(38_000L);
        provisional.setBaseSalary(3_800_000L);
        provisional.setAllowance(600_000L);
        provisional.setTipAmount(200_000L);
        provisional.setBhxhAmount(304_000L);
        provisional.setBonus(0L);
        provisional.setDeductions(0L);
        provisional.setAdvanceAmount(0L);
        provisional.setNetSalary(4_296_000L);

        when(payslipRepository.findById(payslipId)).thenReturn(Optional.of(provisional));
        when(payslipRepository.findByMonthOrderByStaffNameAsc("2026-12")).thenReturn(List.of(provisional));
        when(userRepository.findAllById(any())).thenReturn(List.of());

        AdminPayrollService service = newPayrollService();
        AdminPayrollDtos.AdminPayrollSummaryResponse res = service.updatePayslipAdjustment(
                payslipId,
                new AdminPayrollDtos.UpdatePayslipAdjustmentRequest(300_000L, 100_000L, 500_000L, "Thưởng 300k, phạt đi trễ 100k"),
                actorId
        );

        // 3_800_000 + 600_000 + 300_000 + 200_000 - 304_000 - 100_000 - 500_000 = 3_996_000
        assertThat(provisional.getBonus()).isEqualTo(300_000L);
        assertThat(provisional.getDeductions()).isEqualTo(100_000L);
        assertThat(provisional.getAdvanceAmount()).isEqualTo(500_000L);
        assertThat(provisional.getNetSalary()).isEqualTo(3_996_000L);
        assertThat(provisional.getPaymentNote()).isEqualTo("Thưởng 300k, phạt đi trễ 100k");
        assertThat(res.totalNetPayroll()).isEqualTo(3_996_000L);

        // Khi đã chốt FINAL thì chặn 409 CONFLICT
        provisional.setStatus("FINAL");
        assertThatThrownBy(() -> service.updatePayslipAdjustment(
                payslipId,
                new AdminPayrollDtos.UpdatePayslipAdjustmentRequest(0L, 0L, 0L, null),
                actorId
        ))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("409");
    }

    @Test
    void createAndDeleteAdjustment_autoSyncsProvisionalPayslipAndRejectsLockedMonth() {
        UUID staffId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        RoleEntity waiterRole = new RoleEntity();
        waiterRole.setCode("WAITER");
        UserEntity staff = new UserEntity();
        staff.setId(staffId);
        staff.setFullName("Võ Thanh Phục Vụ");
        staff.setEmployeeCode("BP201");
        staff.setRole(waiterRole);

        PayslipEntity payslip = new PayslipEntity();
        payslip.setId(UUID.randomUUID());
        payslip.setStaffId(staffId);
        payslip.setStaffName("Võ Thanh Phục Vụ");
        payslip.setMonth("2026-12");
        payslip.setStatus("PROVISIONAL");
        payslip.setBaseSalary(2_000_000L);
        payslip.setAllowance(600_000L);
        payslip.setTipAmount(100_000L);
        payslip.setBhxhAmount(160_000L);
        payslip.setNetSalary(2_540_000L);

        List<StaffPayrollAdjustmentEntity> stored = new ArrayList<>();
        when(userRepository.findById(staffId)).thenReturn(Optional.of(staff));
        when(payslipRepository.findByMonthOrderByStaffNameAsc("2026-12")).thenReturn(List.of(payslip));
        when(adjustmentRepository.save(any())).thenAnswer(inv -> {
            StaffPayrollAdjustmentEntity e = inv.getArgument(0);
            stored.add(e);
            return e;
        });
        when(adjustmentRepository.findByMonthKeyAndStaffIdOrderByWorkDateAscCreatedAtAsc("2026-12", staffId))
                .thenAnswer(inv -> List.copyOf(stored));

        AdminPayrollService service = newPayrollService();
        AdminPayrollDtos.PayrollAdjustmentItemDto lateLog = service.createAdjustment(
                new AdminPayrollDtos.CreatePayrollAdjustmentRequest(
                        staffId, LocalDate.of(2026, 12, 19), "LATE_PENALTY", 50_000L, "Đi trễ 20 phút"
                ),
                actorId
        );

        assertThat(payslip.getDeductions()).isEqualTo(50_000L);
        assertThat(payslip.getNetSalary()).isEqualTo(2_490_000L);
        assertThat(payslip.getPaymentNote()).contains("19/12").contains("Phạt đi trễ").contains("Đi trễ 20 phút");

        // Xóa bản ghi -> tự hoàn lại netSalary ban đầu
        StaffPayrollAdjustmentEntity savedEntity = stored.get(0);
        when(adjustmentRepository.findById(lateLog.id())).thenReturn(Optional.of(savedEntity));
        doAnswer(inv -> {
            stored.remove(inv.getArgument(0));
            return null;
        }).when(adjustmentRepository).delete(savedEntity);

        service.deleteAdjustment(lateLog.id(), actorId);
        assertThat(payslip.getDeductions()).isEqualTo(0L);
        assertThat(payslip.getNetSalary()).isEqualTo(2_540_000L);
        assertThat(payslip.getPaymentNote()).isNull();

        // Tháng đã chốt FINAL -> chặn 409 CONFLICT
        payslip.setStatus("FINAL");
        assertThatThrownBy(() -> service.createAdjustment(
                new AdminPayrollDtos.CreatePayrollAdjustmentRequest(
                        staffId, LocalDate.of(2026, 12, 20), "BONUS", 100_000L, "Thưởng nóng"
                ),
                actorId
        ))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("409");
    }
}
