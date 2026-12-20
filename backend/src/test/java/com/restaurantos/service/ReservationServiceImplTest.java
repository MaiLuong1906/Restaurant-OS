package com.restaurantos.service;

import com.restaurantos.dto.reservation.*;
import com.restaurantos.entity.DiningZoneEntity;
import com.restaurantos.entity.RestaurantTableEntity;
import com.restaurantos.entity.TableReservationEntity;
import com.restaurantos.enums.DepositMethod;
import com.restaurantos.enums.ReservationStatus;
import com.restaurantos.enums.TableStatus;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.exception.ResourceNotFoundException;
import com.restaurantos.repository.DiningZoneRepository;
import com.restaurantos.repository.RestaurantTableRepository;
import com.restaurantos.repository.TableReservationRepository;
import com.restaurantos.service.impl.ReservationServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReservationServiceImplTest {

    @Mock
    private TableReservationRepository reservationRepository;

    @Mock
    private RestaurantTableRepository tableRepository;

    @Mock
    private DiningZoneRepository diningZoneRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @InjectMocks
    private ReservationServiceImpl reservationService;

    private DiningZoneEntity mainZone;
    private RestaurantTableEntity table03;
    private UUID tableId;
    private Instant futureSlot;

    @BeforeEach
    void setUp() {
        tableId = UUID.randomUUID();
        mainZone = DiningZoneEntity.builder()
                .id(UUID.randomUUID())
                .name("Tầng 1 - Sảnh Chính")
                .displayOrder(1)
                .build();

        table03 = RestaurantTableEntity.builder()
                .id(tableId)
                .zone(mainZone)
                .tableNumber("Bàn 03")
                .qrCodeToken("token-table-03")
                .capacity(4)
                .status(TableStatus.VACANT)
                .build();

        futureSlot = Instant.now().plus(1, ChronoUnit.HOURS);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createReservation_withDeposit_marksTableReservedAndBroadcastsStomp() {
        CreateReservationRequest req = new CreateReservationRequest(
                tableId, "Nguyễn Minh Quân", "0903456789", 4, futureSlot,
                200000L, DepositMethod.VIETQR, "Sinh nhật", null, null
        );

        when(reservationRepository.findByIdempotencyKey("idem-001")).thenReturn(Optional.empty());
        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table03));
        when(reservationRepository.existsConflictForTable(eq(tableId), any(), any(), anySet())).thenReturn(false);
        when(reservationRepository.save(any(TableReservationEntity.class))).thenAnswer(inv -> {
            TableReservationEntity saved = inv.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });

        ReservationResponse res = reservationService.createReservation(req, "idem-001");

        assertNotNull(res.id());
        assertEquals(ReservationStatus.CONFIRMED, res.status());
        assertEquals(200000L, res.depositAmount());
        assertEquals(TableStatus.RESERVED, table03.getStatus());
        verify(tableRepository).save(table03);
        verify(messagingTemplate).convertAndSend(eq(ReservationServiceImpl.POS_TABLES_TOPIC), any(PosTableEvent.class));
    }

    @Test
    void createReservation_idempotentReplay_returnsExistingWithoutDuplicating() {
        TableReservationEntity existing = TableReservationEntity.builder()
                .id(UUID.randomUUID())
                .table(table03)
                .customerName("Nguyễn Minh Quân")
                .customerPhone("0903456789")
                .guestCount(2)
                .reservationTime(futureSlot)
                .depositAmount(200000L)
                .depositMethod(DepositMethod.VIETQR)
                .status(ReservationStatus.CONFIRMED)
                .idempotencyKey("idem-dup")
                .build();

        when(reservationRepository.findByIdempotencyKey("idem-dup")).thenReturn(Optional.of(existing));

        CreateReservationRequest req = new CreateReservationRequest(
                tableId, "Nguyễn Minh Quân", "0903456789", 2, futureSlot,
                200000L, DepositMethod.VIETQR, null, null, null
        );

        ReservationResponse res = reservationService.createReservation(req, "idem-dup");

        assertEquals(existing.getId(), res.id());
        verify(reservationRepository, never()).save(any());
        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
    }

    @Test
    void createReservation_insufficientCapacity_throwsUnprocessableEntity() {
        CreateReservationRequest req = new CreateReservationRequest(
                tableId, "Đoàn Khách Lớn", "0988112334", 8, futureSlot,
                0L, null, null, null, null
        );

        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table03));

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> reservationService.createReservation(req, null)
        );
        assertEquals("INSUFFICIENT_TABLE_CAPACITY", ex.getErrorCode());
    }

    @Test
    void createReservation_timeWindowConflict_throwsConflict() {
        CreateReservationRequest req = new CreateReservationRequest(
                tableId, "Lê Hoàng Nam", "0912345678", 2, futureSlot,
                0L, null, null, null, null
        );

        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table03));
        when(reservationRepository.existsConflictForTable(eq(tableId), any(), any(), anySet())).thenReturn(true);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> reservationService.createReservation(req, null)
        );
        assertEquals("RESERVATION_TIME_CONFLICT", ex.getErrorCode());
    }

    @Test
    void checkInReservation_transitionsToSeatedAndTableServing() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "cashier-1",
                        null,
                        List.of(
                                new SimpleGrantedAuthority("TABLE:RESERVATION:VIEW"),
                                new SimpleGrantedAuthority("TABLE:RESERVATION:UPDATE")
                        )
                )
        );
        table03.setStatus(TableStatus.RESERVED);
        UUID resId = UUID.randomUUID();
        TableReservationEntity entity = TableReservationEntity.builder()
                .id(resId)
                .table(table03)
                .customerName("Trần Thanh Hương")
                .customerPhone("0988112334")
                .guestCount(4)
                .reservationTime(futureSlot)
                .depositAmount(500000L)
                .depositMethod(DepositMethod.CASH)
                .status(ReservationStatus.CONFIRMED)
                .build();

        when(reservationRepository.findByIdWithTableAndZone(resId)).thenReturn(Optional.of(entity));
        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table03));
        when(reservationRepository.save(any(TableReservationEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        ReservationResponse res = reservationService.checkInReservation(resId);

        assertEquals(ReservationStatus.SEATED, res.status());
        assertNotNull(res.checkedInAt());
        assertEquals(TableStatus.SERVING, table03.getStatus());
        assertNotNull(table03.getOccupiedAt());
        assertEquals("token-table-03", res.qrCodeToken());
        assertEquals(500000L, res.depositAmount());
        verify(messagingTemplate).convertAndSend(eq(ReservationServiceImpl.POS_TABLES_TOPIC), any(PosTableEvent.class));
    }

    @Test
    void cancelReservation_releasesReservedTableBackToVacant() {
        table03.setStatus(TableStatus.RESERVED);
        UUID resId = UUID.randomUUID();
        TableReservationEntity entity = TableReservationEntity.builder()
                .id(resId)
                .table(table03)
                .customerName("Khách Báo Hủy")
                .customerPhone("0909000111")
                .guestCount(2)
                .reservationTime(futureSlot)
                .depositAmount(0L)
                .status(ReservationStatus.CONFIRMED)
                .build();

        when(reservationRepository.findByIdWithTableAndZone(resId)).thenReturn(Optional.of(entity));
        when(reservationRepository.save(any(TableReservationEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table03));
        when(reservationRepository.existsUpcomingActiveReservationForTable(eq(tableId), eq(resId), anySet(), any()))
                .thenReturn(false);

        ReservationResponse res = reservationService.cancelReservation(resId, new CancelReservationRequest("Khách đổi lịch"));

        assertEquals(ReservationStatus.CANCELLED, res.status());
        assertEquals("Khách đổi lịch", res.cancelReason());
        assertEquals(TableStatus.VACANT, table03.getStatus());
        verify(tableRepository).save(table03);
    }

    @Test
    void getAvailableTables_filtersOutConflictingTables() {
        when(tableRepository.findAllWithMinCapacity(4)).thenReturn(List.of(table03));
        when(reservationRepository.findConflictingTableIds(any(), any(), anySet())).thenReturn(Set.of());

        List<AvailableTableResponse> available = reservationService.getAvailableTables(futureSlot, 4, null);

        assertEquals(1, available.size());
        assertEquals("Bàn 03", available.get(0).tableNumber());
    }

    @Test
    void qrCodeToken_isHiddenForAnonymousGuests_inAvailableTablesAndReservationResponse() {
        SecurityContextHolder.clearContext();
        when(tableRepository.findAllWithMinCapacity(4)).thenReturn(List.of(table03));
        when(reservationRepository.findConflictingTableIds(any(), any(), anySet())).thenReturn(Set.of());

        List<AvailableTableResponse> available = reservationService.getAvailableTables(futureSlot, 4, null);
        assertEquals(1, available.size());
        assertNull(available.get(0).qrCodeToken());

        UUID resId = UUID.randomUUID();
        TableReservationEntity entity = TableReservationEntity.builder()
                .id(resId)
                .table(table03)
                .customerName("Khách Ẩn Danh")
                .customerPhone("0901234567")
                .guestCount(2)
                .reservationTime(futureSlot)
                .depositAmount(0L)
                .status(ReservationStatus.CONFIRMED)
                .build();
        when(reservationRepository.findByIdWithTableAndZone(resId)).thenReturn(Optional.of(entity));

        ReservationResponse detail = reservationService.getReservationById(resId);
        assertNull(detail.qrCodeToken());
    }

    @Test
    void qrCodeToken_isVisibleForStaffWithReservationViewAuthority() {
        var auth = new UsernamePasswordAuthenticationToken(
                "staff-1",
                null,
                List.of(new SimpleGrantedAuthority("TABLE:RESERVATION:VIEW"))
        );
        SecurityContextHolder.getContext().setAuthentication(auth);

        when(tableRepository.findAllWithMinCapacity(4)).thenReturn(List.of(table03));
        when(reservationRepository.findConflictingTableIds(any(), any(), anySet())).thenReturn(Set.of());

        List<AvailableTableResponse> available = reservationService.getAvailableTables(futureSlot, 4, null);
        assertEquals(1, available.size());
        assertEquals("token-table-03", available.get(0).qrCodeToken());

        UUID resId = UUID.randomUUID();
        TableReservationEntity entity = TableReservationEntity.builder()
                .id(resId)
                .table(table03)
                .customerName("Khách Staff Xem")
                .customerPhone("0901234567")
                .guestCount(2)
                .reservationTime(futureSlot)
                .depositAmount(0L)
                .status(ReservationStatus.CONFIRMED)
                .build();
        when(reservationRepository.findByIdWithTableAndZone(resId)).thenReturn(Optional.of(entity));

        ReservationResponse detail = reservationService.getReservationById(resId);
        assertEquals("token-table-03", detail.qrCodeToken());
    }

    @Test
    void cancelReservationByCode_withReason_cancelsReleasesTableAndPublishesStomp() {
        table03.setStatus(TableStatus.RESERVED);
        UUID resId = UUID.randomUUID();
        TableReservationEntity entity = TableReservationEntity.builder()
                .id(resId)
                .table(table03)
                .customerName("Khách Hủy")
                .customerPhone("0901234567")
                .guestCount(2)
                .reservationTime(futureSlot)
                .depositAmount(0L)
                .status(ReservationStatus.CONFIRMED)
                .build();

        when(reservationRepository.findByIdWithTableAndZone(resId)).thenReturn(Optional.of(entity));
        when(reservationRepository.save(any(TableReservationEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table03));
        when(reservationRepository.existsUpcomingActiveReservationForTable(eq(tableId), eq(resId), anySet(), any()))
                .thenReturn(false);

        ReservationResponse res = reservationService.cancelReservationByCode(
                new GuestCancelReservationRequest(resId.toString(), "0901234567", "Đổi kế hoạch"),
                "idem-cancel-1"
        );

        assertEquals(ReservationStatus.CANCELLED, res.status());
        assertEquals("Đổi kế hoạch", res.cancelReason());
        assertNotNull(res.cancelledAt());
        assertEquals(TableStatus.VACANT, table03.getStatus());
        verify(reservationRepository).save(entity);
        verify(tableRepository).save(table03);
        verify(messagingTemplate).convertAndSend(eq("/topic/pos/tables"), any(Object.class));
    }

    @Test
    void cancelReservationByCode_withoutReason_usesDefaultReason() {
        table03.setStatus(TableStatus.RESERVED);
        UUID resId = UUID.randomUUID();
        TableReservationEntity entity = TableReservationEntity.builder()
                .id(resId)
                .table(table03)
                .customerName("Khách Hủy")
                .customerPhone("0901234567")
                .guestCount(2)
                .reservationTime(futureSlot)
                .depositAmount(0L)
                .status(ReservationStatus.CONFIRMED)
                .build();

        when(reservationRepository.findByIdWithTableAndZone(resId)).thenReturn(Optional.of(entity));
        when(reservationRepository.save(any(TableReservationEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table03));
        when(reservationRepository.existsUpcomingActiveReservationForTable(eq(tableId), eq(resId), anySet(), any()))
                .thenReturn(false);

        ReservationResponse res = reservationService.cancelReservationByCode(
                new GuestCancelReservationRequest(resId.toString(), "0901234567", null),
                "idem-cancel-2"
        );

        assertEquals(ReservationStatus.CANCELLED, res.status());
        assertEquals("Khách hủy qua trợ lý AI", res.cancelReason());
    }

    @Test
    void cancelReservationByCode_phoneWithSpaces_matchesStoredPhone() {
        table03.setStatus(TableStatus.RESERVED);
        UUID resId = UUID.randomUUID();
        TableReservationEntity entity = TableReservationEntity.builder()
                .id(resId)
                .table(table03)
                .customerName("Khách Hủy")
                .customerPhone("0901234567")
                .guestCount(2)
                .reservationTime(futureSlot)
                .depositAmount(0L)
                .status(ReservationStatus.CONFIRMED)
                .build();

        when(reservationRepository.findByIdWithTableAndZone(resId)).thenReturn(Optional.of(entity));
        when(reservationRepository.save(any(TableReservationEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table03));
        when(reservationRepository.existsUpcomingActiveReservationForTable(eq(tableId), eq(resId), anySet(), any()))
                .thenReturn(false);

        ReservationResponse res = reservationService.cancelReservationByCode(
                new GuestCancelReservationRequest(resId.toString(), "090 123 4567", "Bận đột xuất"),
                null
        );

        assertEquals(ReservationStatus.CANCELLED, res.status());
    }

    @Test
    void cancelReservationByCode_wrongPhone_throws403PhoneMismatch() {
        UUID resId = UUID.randomUUID();
        TableReservationEntity entity = TableReservationEntity.builder()
                .id(resId)
                .table(table03)
                .customerName("Khách Hủy")
                .customerPhone("0901234567")
                .guestCount(2)
                .reservationTime(futureSlot)
                .depositAmount(0L)
                .status(ReservationStatus.CONFIRMED)
                .build();

        when(reservationRepository.findByIdWithTableAndZone(resId)).thenReturn(Optional.of(entity));

        BusinessException ex = assertThrows(BusinessException.class, () ->
                reservationService.cancelReservationByCode(
                        new GuestCancelReservationRequest(resId.toString(), "0999999999", null),
                        null
                )
        );
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
        assertEquals("PHONE_MISMATCH", ex.getErrorCode());
    }

    @Test
    void cancelReservationByCode_invalidUuid_throws400InvalidBookingCode() {
        BusinessException ex = assertThrows(BusinessException.class, () ->
                reservationService.cancelReservationByCode(
                        new GuestCancelReservationRequest("not-a-uuid", "0901234567", null),
                        null
                )
        );
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        assertEquals("INVALID_BOOKING_CODE", ex.getErrorCode());
    }

    @Test
    void cancelReservationByShortCode_withMatchingPhone_cancels() {
        table03.setStatus(TableStatus.RESERVED);
        UUID resId = UUID.randomUUID();
        TableReservationEntity entity = TableReservationEntity.builder()
                .id(resId)
                .table(table03)
                .customerName("Khách Hủy Mã Ngắn")
                .customerPhone("0901234567")
                .shortCode("Q3ESD4")
                .guestCount(2)
                .reservationTime(futureSlot)
                .depositAmount(0L)
                .status(ReservationStatus.CONFIRMED)
                .build();

        when(reservationRepository.findByShortCodeWithTableAndZone("Q3ESD4")).thenReturn(Optional.of(entity));
        when(reservationRepository.save(any(TableReservationEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table03));
        when(reservationRepository.existsUpcomingActiveReservationForTable(eq(tableId), eq(resId), anySet(), any()))
                .thenReturn(false);

        ReservationResponse res = reservationService.cancelReservationByCode(
                new GuestCancelReservationRequest("q3esd4", "0901234567", null),
                null
        );

        assertEquals(ReservationStatus.CANCELLED, res.status());
        assertEquals("Q3ESD4", res.shortCode());
    }

    @Test
    void cancelReservationByCode_notFound_throwsResourceNotFound() {
        UUID resId = UUID.randomUUID();
        when(reservationRepository.findByIdWithTableAndZone(resId)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () ->
                reservationService.cancelReservationByCode(
                        new GuestCancelReservationRequest(resId.toString(), "0901234567", null),
                        null
                )
        );
    }

    @Test
    void cancelReservationByCode_nullStoredPhone_throws403() {
        UUID resId = UUID.randomUUID();
        TableReservationEntity entity = TableReservationEntity.builder()
                .id(resId)
                .table(table03)
                .customerName("Khách Không SĐT")
                .customerPhone(null)
                .guestCount(2)
                .reservationTime(futureSlot)
                .depositAmount(0L)
                .status(ReservationStatus.CONFIRMED)
                .build();

        when(reservationRepository.findByIdWithTableAndZone(resId)).thenReturn(Optional.of(entity));

        BusinessException ex = assertThrows(BusinessException.class, () ->
                reservationService.cancelReservationByCode(
                        new GuestCancelReservationRequest(resId.toString(), "0901234567", null),
                        null
                )
        );
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
    }

    @Test
    void cancelReservationByCode_retryWhenAlreadyCancelled_isIdempotentAndReturns200() {
        UUID resId = UUID.randomUUID();
        Instant cancelledAt = Instant.now().minus(5, ChronoUnit.MINUTES);
        TableReservationEntity entity = TableReservationEntity.builder()
                .id(resId)
                .table(table03)
                .customerName("Khách Hủy")
                .customerPhone("0901234567")
                .guestCount(2)
                .reservationTime(futureSlot)
                .depositAmount(0L)
                .status(ReservationStatus.CANCELLED)
                .cancelledAt(cancelledAt)
                .cancelReason("Khách hủy qua trợ lý AI")
                .build();

        when(reservationRepository.findByIdWithTableAndZone(resId)).thenReturn(Optional.of(entity));

        ReservationResponse res = reservationService.cancelReservationByCode(
                new GuestCancelReservationRequest(resId.toString(), "0901234567", null),
                "idem-retry-1"
        );

        assertEquals(ReservationStatus.CANCELLED, res.status());
        assertEquals(cancelledAt, res.cancelledAt());
        verify(reservationRepository, never()).save(any());
    }

    @Test
    void getAvailableTables_servingTable_isAvailableForFutureSlotBeyondImmediateWindow() {
        table03.setStatus(TableStatus.SERVING);
        Instant futureSlotBeyondImmediate = Instant.now().plus(1, ChronoUnit.HOURS);
        when(tableRepository.findAllWithMinCapacity(4)).thenReturn(List.of(table03));
        when(reservationRepository.findConflictingTableIds(any(), any(), anySet())).thenReturn(Set.of());

        List<AvailableTableResponse> available =
                reservationService.getAvailableTables(futureSlotBeyondImmediate, 4, null);

        assertEquals(1, available.size());
        assertEquals("Bàn 03", available.get(0).tableNumber());
    }

    @Test
    void createReservation_servingTable_futureSlot_succeedsWithoutFlippingTableStatus() {
        table03.setStatus(TableStatus.SERVING);
        Instant futureSlotBeyondImmediate = Instant.now().plus(1, ChronoUnit.HOURS);
        CreateReservationRequest req = new CreateReservationRequest(
                tableId, "Nguyễn Văn An", "0901234567", 4, futureSlotBeyondImmediate,
                0L, null, null, "AI_CHAT", null, "an.nguyen@example.com"
        );

        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table03));
        when(reservationRepository.existsConflictForTable(eq(tableId), any(), any(), anySet())).thenReturn(false);
        when(reservationRepository.save(any(TableReservationEntity.class))).thenAnswer(inv -> {
            TableReservationEntity saved = inv.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });

        ReservationResponse res = reservationService.createReservation(req, null);

        assertEquals(ReservationStatus.CONFIRMED, res.status());
        assertEquals("an.nguyen@example.com", res.customerEmail());
        assertNotNull(res.shortCode());
        // Bàn đang phục vụ khách hiện tại: không lật trạng thái vì đơn đặt trước tương lai
        assertEquals(TableStatus.SERVING, table03.getStatus());
        verify(tableRepository, never()).save(table03);
    }

    @Test
    void createReservation_servingTable_immediateSlot_blockedNamingChosenTable() {
        table03.setStatus(TableStatus.SERVING);
        Instant immediateSlot = Instant.now().plus(10, ChronoUnit.MINUTES);
        CreateReservationRequest req = new CreateReservationRequest(
                tableId, "Nguyễn Văn An", "0901234567", 4, immediateSlot,
                0L, null, null, "AI_CHAT", null
        );

        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table03));

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> reservationService.createReservation(req, null)
        );
        assertEquals("TABLE_NOT_VACANT", ex.getErrorCode());
        assertTrue(ex.getMessage().contains("Bàn 03"), ex.getMessage());
        verify(reservationRepository, never()).save(any());
    }
}
