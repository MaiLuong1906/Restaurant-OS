package com.restaurantos.service;

import com.restaurantos.dto.pos.PosShiftDtos;
import com.restaurantos.entity.CashShiftEntity;
import com.restaurantos.entity.CashShiftPayoutEntity;
import com.restaurantos.entity.RoleEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.CashShiftPayoutRepository;
import com.restaurantos.repository.CashShiftRepository;
import com.restaurantos.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PosShiftServiceTest {

    @Mock
    private CashShiftRepository cashShiftRepository;
    @Mock
    private CashShiftPayoutRepository payoutRepository;
    @Mock
    private UserRepository userRepository;

    private PosShiftService shiftService;

    private UUID cashierId;
    private UUID otherCashierId;
    private UUID managerId;
    private UserEntity cashierUser;
    private UserEntity otherCashierUser;
    private UserEntity managerUser;

    @BeforeEach
    void setUp() {
        shiftService = new PosShiftService(cashShiftRepository, payoutRepository, userRepository);
        cashierId = UUID.randomUUID();
        otherCashierId = UUID.randomUUID();
        managerId = UUID.randomUUID();

        cashierUser = buildUser(cashierId, "CASHIER", "Nguyễn Thị Thu Ngân");
        otherCashierUser = buildUser(otherCashierId, "CASHIER", "Thu ngân khác");
        managerUser = buildUser(managerId, "MANAGER", "Quản lý ca");

        lenient().when(userRepository.findById(cashierId)).thenReturn(Optional.of(cashierUser));
        lenient().when(userRepository.findById(otherCashierId)).thenReturn(Optional.of(otherCashierUser));
        lenient().when(userRepository.findById(managerId)).thenReturn(Optional.of(managerUser));
        lenient().when(userRepository.findAllById(any())).thenReturn(List.of(cashierUser, managerUser));
        lenient().when(cashShiftRepository.save(any(CashShiftEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(any())).thenReturn(List.of());
    }

    private UserEntity buildUser(UUID id, String roleCode, String fullName) {
        RoleEntity role = RoleEntity.builder().id(UUID.randomUUID()).code(roleCode).name(roleCode).build();
        return UserEntity.builder().id(id).username(roleCode.toLowerCase()).fullName(fullName).role(role).build();
    }

    @Test
    void getCurrentShift_noShiftToday_throwsNotFoundAndNeverCreatesShift() {
        when(cashShiftRepository.findFirstByStatusOrderByStartTimeDesc("OPEN")).thenReturn(Optional.empty());
        when(cashShiftRepository.findFirstByOrderByStartTimeDesc()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> shiftService.getCurrentShift())
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));

        verify(cashShiftRepository, never()).save(any());
    }

    @Test
    void openNewShift_whenAlreadyOpen_throwsConflictInsteadOfSilentlyReturningExisting() {
        CashShiftEntity existingOpen = CashShiftEntity.builder()
                .id(UUID.randomUUID()).cashierId(cashierId).status("OPEN").openingCash(500000L).startTime(Instant.now()).build();
        when(cashShiftRepository.findByIdempotencyKey("idem-open-2")).thenReturn(Optional.empty());
        when(cashShiftRepository.findByStatusOrderByStartTimeDescForUpdate("OPEN")).thenReturn(List.of(existingOpen));

        PosShiftDtos.OpenShiftRequest req = new PosShiftDtos.OpenShiftRequest(2000000L, "Ca tối", "idem-open-2");

        assertThatThrownBy(() -> shiftService.openNewShift(req, "idem-open-2", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        verify(cashShiftRepository, never()).save(any());
    }

    @Test
    void openNewShift_idempotentReplay_returnsExistingEvenAfterClosedAndRejectsOpeningCashMismatch() {
        CashShiftEntity closedShift = CashShiftEntity.builder()
                .id(UUID.randomUUID()).cashierId(cashierId).status("CLOSED").openingCash(1000000L)
                .closingCashSystem(1200000L).idempotencyKey("idem-open-1").startTime(Instant.now()).build();
        when(cashShiftRepository.findByIdempotencyKey("idem-open-1")).thenReturn(Optional.of(closedShift));

        PosShiftDtos.CashShiftResponse replayed = shiftService.openNewShift(
                new PosShiftDtos.OpenShiftRequest(1000000L, null, "idem-open-1"), "idem-open-1", cashierId);
        assertThat(replayed.id()).isEqualTo(closedShift.getId());
        verify(cashShiftRepository, never()).save(any());

        assertThatThrownBy(() -> shiftService.openNewShift(
                new PosShiftDtos.OpenShiftRequest(2000000L, null, "idem-open-1"), "idem-open-1", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void recordInternalPayout_validAmountAndNote_updatesExpectedCashAndReturnsShift() {
        UUID shiftId = UUID.randomUUID();
        Instant now = Instant.now();

        CashShiftEntity openShift = CashShiftEntity.builder()
                .id(shiftId).cashierId(cashierId).startTime(now).openingCash(1000000L)
                .closingCashSystem(1500000L).depositCashCollected(0L).totalPayouts(0L)
                .totalVietqrSales(200000L).totalCardSales(0L).totalOrdersSettled(3).status("OPEN")
                .createdAt(now).updatedAt(now).build();

        CashShiftPayoutEntity savedPayout = CashShiftPayoutEntity.builder()
                .id(UUID.randomUUID()).shiftId(shiftId).amount(75000L).note("Mua đá viên & chanh tươi")
                .createdBy(cashierId).idempotencyKey("idem-payout-1").createdAt(now).build();

        when(payoutRepository.findByIdempotencyKey("idem-payout-1")).thenReturn(Optional.empty());
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(openShift));
        when(payoutRepository.save(any(CashShiftPayoutEntity.class))).thenReturn(savedPayout);
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of(savedPayout));

        PosShiftDtos.RecordPayoutRequest req = new PosShiftDtos.RecordPayoutRequest(
                shiftId, 75000L, "Mua đá viên & chanh tươi", "idem-payout-1");

        PosShiftDtos.CashShiftResponse res = shiftService.recordInternalPayout(req, "idem-payout-1", cashierId);

        assertThat(res.openingCash()).isEqualTo(1000000L);
        assertThat(res.cashSales()).isEqualTo(500000L);
        assertThat(res.cashRefundsOrPayouts()).isEqualTo(75000L);
        assertThat(res.expectedCashInDrawer()).isEqualTo(1425000L);
        assertThat(res.payoutLogs()).hasSize(1);
    }

    @Test
    void recordInternalPayout_exceedsDrawerBalance_throwsBadRequest() {
        UUID shiftId = UUID.randomUUID();
        CashShiftEntity openShift = CashShiftEntity.builder()
                .id(shiftId).cashierId(cashierId).openingCash(1000000L).closingCashSystem(1000000L)
                .status("OPEN").startTime(Instant.now()).build();

        when(payoutRepository.findByIdempotencyKey("idem-overdraw")).thenReturn(Optional.empty());
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(openShift));

        PosShiftDtos.RecordPayoutRequest req = new PosShiftDtos.RecordPayoutRequest(
                shiftId, 2000000L, "Chi vượt két", "idem-overdraw");

        assertThatThrownBy(() -> shiftService.recordInternalPayout(req, "idem-overdraw", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(payoutRepository, never()).save(any());
    }

    @Test
    void recordInternalPayout_onClosedShiftOrByAnotherCashier_throwsConflictAndForbidden() {
        UUID shiftId = UUID.randomUUID();
        CashShiftEntity closedShift = CashShiftEntity.builder()
                .id(shiftId).cashierId(cashierId).closingCashSystem(1000000L).status("CLOSED").startTime(Instant.now()).build();
        when(payoutRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(closedShift));

        assertThatThrownBy(() -> shiftService.recordInternalPayout(
                new PosShiftDtos.RecordPayoutRequest(shiftId, 50000L, "Mua đá", "idem-closed-payout"),
                "idem-closed-payout", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        CashShiftEntity openShift = CashShiftEntity.builder()
                .id(shiftId).cashierId(cashierId).closingCashSystem(1000000L).status("OPEN").startTime(Instant.now()).build();
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(openShift));

        // SF-9: Thu ngân khác không có quyền chi trên ca của cashierId -> 403
        assertThatThrownBy(() -> shiftService.recordInternalPayout(
                new PosShiftDtos.RecordPayoutRequest(shiftId, 50000L, "Mua đá", "idem-other-cashier"),
                "idem-other-cashier", otherCashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void recordInternalPayout_idempotentReplayValidatesAmountAndShift() {
        UUID shiftId = UUID.randomUUID();
        Instant now = Instant.now();

        CashShiftPayoutEntity existing = CashShiftPayoutEntity.builder()
                .id(UUID.randomUUID()).shiftId(shiftId).amount(50000L).note("Mua đá")
                .createdBy(cashierId).idempotencyKey("idem-dup-payout").createdAt(now).build();
        CashShiftEntity shift = CashShiftEntity.builder()
                .id(shiftId).cashierId(cashierId).startTime(now).openingCash(1000000L)
                .closingCashSystem(950000L).totalPayouts(50000L).status("OPEN").createdAt(now).updatedAt(now).build();

        when(payoutRepository.findByIdempotencyKey("idem-dup-payout")).thenReturn(Optional.of(existing));
        when(cashShiftRepository.findById(shiftId)).thenReturn(Optional.of(shift));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of(existing));

        // Replay khớp amount + shiftId -> 200 OK
        PosShiftDtos.CashShiftResponse res = shiftService.recordInternalPayout(
                new PosShiftDtos.RecordPayoutRequest(shiftId, 50000L, "Mua đá", "idem-dup-payout"),
                "idem-dup-payout", cashierId);
        assertThat(res.cashRefundsOrPayouts()).isEqualTo(50000L);
        verify(payoutRepository, never()).save(any());

        // MF-7: Cùng key nhưng khác amount -> 409 CONFLICT
        assertThatThrownBy(() -> shiftService.recordInternalPayout(
                new PosShiftDtos.RecordPayoutRequest(shiftId, 99000L, "Mua đá", "idem-dup-payout"),
                "idem-dup-payout", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void settleShift_discrepancyByCashierTransitionsToPendingApprovalAndManagerApprovesToClosed() {
        UUID shiftId = UUID.randomUUID();
        Instant now = Instant.now();

        CashShiftEntity openShift = CashShiftEntity.builder()
                .id(shiftId).cashierId(cashierId).startTime(now).openingCash(1000000L)
                .closingCashSystem(1200000L).totalVietqrSales(300000L).totalCardSales(100000L)
                .totalOrdersSettled(5).status("OPEN").createdAt(now).updatedAt(now).build();

        when(cashShiftRepository.findBySettleIdempotencyKey("idem-close-var")).thenReturn(Optional.empty());
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(openShift));

        // 1. Lệch két không nhập lý do -> 400
        assertThatThrownBy(() -> shiftService.settleShift(
                new PosShiftDtos.SettleShiftRequest(shiftId, 1150000L, "  ", "idem-close-var"),
                "idem-close-var", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        // 2. Thu ngân chốt lệch két có lý do -> PENDING_APPROVAL (SF-10)
        PosShiftDtos.CashShiftResponse pendingRes = shiftService.settleShift(
                new PosShiftDtos.SettleShiftRequest(shiftId, 1205000L, "Khách không lấy 5.000đ tiền thừa", "idem-close-var"),
                "idem-close-var", cashierId);
        assertThat(pendingRes.status()).isEqualTo("PENDING_APPROVAL");
        assertThat(pendingRes.discrepancy()).isEqualTo(5000L);
        assertThat(pendingRes.totalRevenue()).isEqualTo(600000L);
        assertThat(openShift.getSettleIdempotencyKey()).isEqualTo("idem-close-var");

        // 3. Double-settle với key mới trên ca không còn OPEN -> 409 CONFLICT (MF-3)
        when(cashShiftRepository.findBySettleIdempotencyKey("idem-double-close")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> shiftService.settleShift(
                new PosShiftDtos.SettleShiftRequest(shiftId, 1200000L, "", "idem-double-close"),
                "idem-double-close", cashierId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        // 4. Replay idempotent với cùng key -> 200 OK
        when(cashShiftRepository.findBySettleIdempotencyKey("idem-close-var")).thenReturn(Optional.of(openShift));
        PosShiftDtos.CashShiftResponse replayRes = shiftService.settleShift(
                new PosShiftDtos.SettleShiftRequest(shiftId, 1205000L, "Khách không lấy 5.000đ tiền thừa", "idem-close-var"),
                "idem-close-var", cashierId);
        assertThat(replayRes.status()).isEqualTo("PENDING_APPROVAL");

        // 5. Quản lý ký duyệt đóng ca -> CLOSED + ghi verifiedBy (SF-10)
        PosShiftDtos.CashShiftResponse approvedRes = shiftService.approveShift(shiftId, "Đã kiểm két khớp biên bản", managerId);
        assertThat(approvedRes.status()).isEqualTo("CLOSED");
        assertThat(approvedRes.verifiedBy()).isEqualTo(managerId);
        assertThat(approvedRes.verifiedByName()).isEqualTo("Quản lý ca");
    }

    @Test
    void settleShift_exactMatchClosesDirectlyWithoutPendingApproval() {
        UUID shiftId = UUID.randomUUID();
        Instant now = Instant.now();

        CashShiftEntity openShift = CashShiftEntity.builder()
                .id(shiftId).cashierId(cashierId).startTime(now).openingCash(1000000L)
                .closingCashSystem(1200000L).depositCashCollected(100000L).totalPayouts(0L)
                .status("OPEN").createdAt(now).updatedAt(now).build();

        when(cashShiftRepository.findBySettleIdempotencyKey("idem-exact")).thenReturn(Optional.empty());
        when(cashShiftRepository.findByIdForUpdate(shiftId)).thenReturn(Optional.of(openShift));

        PosShiftDtos.CashShiftResponse res = shiftService.settleShift(
                new PosShiftDtos.SettleShiftRequest(shiftId, 1200000L, "", "idem-exact"),
                "idem-exact", cashierId);

        assertThat(res.status()).isEqualTo("CLOSED");
        assertThat(res.discrepancy()).isEqualTo(0L);
        assertThat(res.depositCashCollected()).isEqualTo(100000L);
        assertThat(res.cashSales()).isEqualTo(100000L); // 1.2M - 1.0M opening - 100k deposit
    }
}
