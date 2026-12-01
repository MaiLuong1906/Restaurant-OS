package com.restaurantos.service;

import com.restaurantos.dto.pos.PosShiftDtos;
import com.restaurantos.entity.CashShiftEntity;
import com.restaurantos.entity.CashShiftPayoutEntity;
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

    @BeforeEach
    void setUp() {
        shiftService = new PosShiftService(cashShiftRepository, payoutRepository, userRepository);
    }

    @Test
    void getOrCreateCurrentShift_noShiftToday_autoOpensNewShift() {
        UUID cashierId = UUID.randomUUID();
        UserEntity cashier = UserEntity.builder().id(cashierId).fullName("Nguyễn Thị Thu Ngân").build();

        when(cashShiftRepository.findFirstByStatusOrderByStartTimeDesc("OPEN")).thenReturn(Optional.empty());
        when(cashShiftRepository.findFirstByOrderByStartTimeDesc()).thenReturn(Optional.empty());
        when(cashShiftRepository.save(any(CashShiftEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(any())).thenReturn(List.of());
        when(userRepository.findAllById(any())).thenReturn(List.of(cashier));

        PosShiftDtos.CashShiftResponse res = shiftService.getOrCreateCurrentShift(cashierId);

        assertThat(res.status()).isEqualTo("OPEN");
        assertThat(res.cashierName()).isEqualTo("Nguyễn Thị Thu Ngân");
        assertThat(res.openingCash()).isEqualTo(0L);
        assertThat(res.cashSales()).isEqualTo(0L);
        assertThat(res.expectedCashInDrawer()).isEqualTo(0L);
        verify(cashShiftRepository).save(any(CashShiftEntity.class));
    }

    @Test
    void recordInternalPayout_validAmountAndNote_updatesExpectedCashAndReturnsShift() {
        UUID shiftId = UUID.randomUUID();
        UUID cashierId = UUID.randomUUID();
        Instant now = Instant.now();

        CashShiftEntity openShift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(cashierId)
                .startTime(now)
                .openingCash(1000000L)
                .closingCashSystem(1500000L) // 1M đầu ca + 500k doanh thu tiền mặt
                .depositCashCollected(0L)
                .totalPayouts(0L)
                .totalVietqrSales(200000L)
                .totalCardSales(0L)
                .totalOrdersSettled(3)
                .status("OPEN")
                .createdAt(now)
                .updatedAt(now)
                .build();

        CashShiftPayoutEntity savedPayout = CashShiftPayoutEntity.builder()
                .id(UUID.randomUUID())
                .shiftId(shiftId)
                .amount(75000L)
                .note("Mua đá viên & chanh tươi")
                .createdBy(cashierId)
                .idempotencyKey("idem-payout-1")
                .createdAt(now)
                .build();

        when(payoutRepository.findByIdempotencyKey("idem-payout-1")).thenReturn(Optional.empty());
        when(cashShiftRepository.findById(shiftId)).thenReturn(Optional.of(openShift));
        when(payoutRepository.save(any(CashShiftPayoutEntity.class))).thenReturn(savedPayout);
        when(cashShiftRepository.save(any(CashShiftEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of(savedPayout));
        when(userRepository.findAllById(any())).thenReturn(List.of(UserEntity.builder().id(cashierId).fullName("Bảo").build()));

        PosShiftDtos.RecordPayoutRequest req = new PosShiftDtos.RecordPayoutRequest(
                shiftId, 75000L, "Mua đá viên & chanh tươi", "idem-payout-1"
        );

        PosShiftDtos.CashShiftResponse res = shiftService.recordInternalPayout(req, "idem-payout-1", cashierId);

        // Kiểm tra bất biến số học: openingCash(1M) + cashSales(500k) - payouts(75k) = expected(1,425,000)
        assertThat(res.openingCash()).isEqualTo(1000000L);
        assertThat(res.cashSales()).isEqualTo(500000L);
        assertThat(res.cashRefundsOrPayouts()).isEqualTo(75000L);
        assertThat(res.expectedCashInDrawer()).isEqualTo(1425000L);
        assertThat(res.payoutLogs()).hasSize(1);
    }

    @Test
    void recordInternalPayout_idempotentReplay_doesNotSaveDuplicate() {
        UUID shiftId = UUID.randomUUID();
        UUID cashierId = UUID.randomUUID();
        Instant now = Instant.now();

        CashShiftPayoutEntity existing = CashShiftPayoutEntity.builder()
                .id(UUID.randomUUID())
                .shiftId(shiftId)
                .amount(50000L)
                .note("Mua đá")
                .createdBy(cashierId)
                .idempotencyKey("idem-dup-payout")
                .createdAt(now)
                .build();

        CashShiftEntity shift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(cashierId)
                .startTime(now)
                .openingCash(1000000L)
                .closingCashSystem(950000L)
                .totalPayouts(50000L)
                .status("OPEN")
                .createdAt(now)
                .updatedAt(now)
                .build();

        when(payoutRepository.findByIdempotencyKey("idem-dup-payout")).thenReturn(Optional.of(existing));
        when(cashShiftRepository.findById(shiftId)).thenReturn(Optional.of(shift));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of(existing));
        when(userRepository.findAllById(any())).thenReturn(List.of());

        PosShiftDtos.RecordPayoutRequest req = new PosShiftDtos.RecordPayoutRequest(
                shiftId, 50000L, "Mua đá", "idem-dup-payout"
        );

        PosShiftDtos.CashShiftResponse res = shiftService.recordInternalPayout(req, "idem-dup-payout", cashierId);

        assertThat(res.cashRefundsOrPayouts()).isEqualTo(50000L);
        verify(payoutRepository, never()).save(any());
    }

    @Test
    void settleShift_discrepancyWithoutReason_throwsBadRequest() {
        UUID shiftId = UUID.randomUUID();
        Instant now = Instant.now();

        CashShiftEntity openShift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(UUID.randomUUID())
                .startTime(now)
                .openingCash(1000000L)
                .closingCashSystem(1200000L)
                .status("OPEN")
                .createdAt(now)
                .updatedAt(now)
                .build();

        when(cashShiftRepository.findById(shiftId)).thenReturn(Optional.of(openShift));

        PosShiftDtos.SettleShiftRequest req = new PosShiftDtos.SettleShiftRequest(
                shiftId, 1150000L, "   ", null
        );

        assertThatThrownBy(() -> shiftService.settleShift(req, null, UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void settleShift_discrepancyWithReason_closesShiftAndRecordsDiscrepancy() {
        UUID shiftId = UUID.randomUUID();
        UUID cashierId = UUID.randomUUID();
        Instant now = Instant.now();

        CashShiftEntity openShift = CashShiftEntity.builder()
                .id(shiftId)
                .cashierId(cashierId)
                .startTime(now)
                .openingCash(1000000L)
                .closingCashSystem(1200000L)
                .totalVietqrSales(300000L)
                .totalCardSales(100000L)
                .totalOrdersSettled(5)
                .status("OPEN")
                .createdAt(now)
                .updatedAt(now)
                .build();

        when(cashShiftRepository.findByIdempotencyKey("idem-close-1")).thenReturn(Optional.empty());
        when(cashShiftRepository.findById(shiftId)).thenReturn(Optional.of(openShift));
        when(cashShiftRepository.save(any(CashShiftEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(payoutRepository.findByShiftIdOrderByCreatedAtDesc(shiftId)).thenReturn(List.of());
        when(userRepository.findAllById(any())).thenReturn(List.of(UserEntity.builder().id(cashierId).fullName("Bảo").build()));

        PosShiftDtos.SettleShiftRequest req = new PosShiftDtos.SettleShiftRequest(
                shiftId, 1205000L, "Khách không lấy 5.000đ tiền thừa", "idem-close-1"
        );

        PosShiftDtos.CashShiftResponse res = shiftService.settleShift(req, "idem-close-1", cashierId);

        assertThat(res.status()).isEqualTo("CLOSED");
        assertThat(res.actualCountedCash()).isEqualTo(1205000L);
        assertThat(res.discrepancy()).isEqualTo(5000L);
        assertThat(res.discrepancyReason()).isEqualTo("Khách không lấy 5.000đ tiền thừa");
        assertThat(res.totalRevenue()).isEqualTo(600000L); // 200k cash + 300k qr + 100k card
    }
}
