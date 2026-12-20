package com.restaurantos.service;

import com.restaurantos.dto.reservation.CreateReservationRequest;
import com.restaurantos.dto.reservation.PublicReservationResponse;
import com.restaurantos.dto.reservation.RescheduleReservationRequest;
import com.restaurantos.dto.reservation.ReservationResponse;
import com.restaurantos.entity.DiningZoneEntity;
import com.restaurantos.entity.RestaurantTableEntity;
import com.restaurantos.entity.TableReservationEntity;
import com.restaurantos.enums.ReservationStatus;
import com.restaurantos.enums.TableStatus;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.repository.DiningZoneRepository;
import com.restaurantos.repository.RestaurantTableRepository;
import com.restaurantos.repository.TableReservationRepository;
import com.restaurantos.service.impl.ReservationServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReservationEmailConfirmationTest {

    @Mock
    private TableReservationRepository reservationRepository;
    @Mock
    private RestaurantTableRepository tableRepository;
    @Mock
    private DiningZoneRepository diningZoneRepository;
    @Mock
    private SimpMessagingTemplate messagingTemplate;
    @Mock
    private ReservationConfirmationEmailService confirmationEmailService;

    private ReservationServiceImpl reservationService;
    private RestaurantTableEntity table;
    private UUID tableId;
    private Instant futureSlot;

    @BeforeEach
    void setUp() {
        reservationService = new ReservationServiceImpl(
                reservationRepository, tableRepository, diningZoneRepository,
                messagingTemplate, confirmationEmailService);
        tableId = UUID.randomUUID();
        DiningZoneEntity zone = DiningZoneEntity.builder()
                .id(UUID.randomUUID()).name("Sảnh chính").displayOrder(1).build();
        table = RestaurantTableEntity.builder()
                .id(tableId).zone(zone).tableNumber("Bàn 03")
                .qrCodeToken("token-table-03").capacity(4).status(TableStatus.VACANT)
                .build();
        futureSlot = Instant.now().plus(3, ChronoUnit.HOURS);
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private void stubCreateHappyPath() {
        when(reservationRepository.existsByShortCode(anyString())).thenReturn(false);
        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
        when(reservationRepository.existsConflictForTable(any(), any(), any(), any())).thenReturn(false);
        when(reservationRepository.save(any(TableReservationEntity.class))).thenAnswer(inv -> {
            TableReservationEntity saved = inv.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });
    }

    @Test
    void createReservation_withEmail_generatesShortCodeTokenHashAndSendsConfirmation() throws Exception {
        stubCreateHappyPath();
        CreateReservationRequest req = new CreateReservationRequest(
                tableId, "Nguyễn Văn An", "0901234567", 4, futureSlot,
                0L, null, null, null, null, "an.nguyen@example.com");

        ReservationResponse res = reservationService.createReservation(req, null);

        assertEquals("an.nguyen@example.com", res.customerEmail());
        assertNotNull(res.shortCode());
        assertTrue(res.shortCode().matches("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{6}"),
                "short code must be 6 readable chars without 0/O/1/I: " + res.shortCode());

        ArgumentCaptor<TableReservationEntity> entityCaptor =
                ArgumentCaptor.forClass(TableReservationEntity.class);
        ArgumentCaptor<String> tokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(confirmationEmailService).sendConfirmation(entityCaptor.capture(), tokenCaptor.capture());

        TableReservationEntity saved = entityCaptor.getValue();
        String rawToken = tokenCaptor.getValue();
        assertNotNull(rawToken);
        assertTrue(rawToken.length() >= 32);
        assertNotEquals(rawToken, saved.getManageTokenHash(), "raw token must never be stored");
        assertEquals(sha256(rawToken), saved.getManageTokenHash());
        assertEquals(futureSlot, saved.getManageTokenExpiresAt());
        assertEquals(res.shortCode(), saved.getShortCode());
    }

    @Test
    void createReservation_withoutEmail_stillCreatesAndSendsNothing() {
        stubCreateHappyPath();
        CreateReservationRequest req = new CreateReservationRequest(
                tableId, "Nguyễn Văn An", "0901234567", 2, futureSlot,
                0L, null, null, null, null);

        ReservationResponse res = reservationService.createReservation(req, null);

        assertEquals(ReservationStatus.CONFIRMED, res.status());
        assertNull(res.customerEmail());
        assertNotNull(res.shortCode());
        verify(confirmationEmailService, never()).sendConfirmation(any(), anyString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void emailService_simulatedMode_sendsNothingAndBodyHasManageLinks() {
        JavaMailSender sender = org.mockito.Mockito.mock(JavaMailSender.class);
        ObjectProvider<JavaMailSender> provider = org.mockito.Mockito.mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);
        ReservationConfirmationEmailService service = new ReservationConfirmationEmailService(
                false, "", "", "https://demo.example.com/", provider);

        TableReservationEntity reservation = TableReservationEntity.builder()
                .id(UUID.randomUUID()).table(table)
                .customerName("Nguyễn Văn An").customerPhone("0901234567")
                .customerEmail("an.nguyen@example.com").shortCode("K7QX2M")
                .guestCount(4).reservationTime(futureSlot)
                .manageTokenExpiresAt(futureSlot)
                .status(ReservationStatus.CONFIRMED).build();

        boolean sentReal = service.sendConfirmation(reservation, "raw-token-abc");

        assertFalse(sentReal, "disabled mail must stay in simulated mode");
        verify(sender, never()).send(any(jakarta.mail.internet.MimeMessage.class));

        String body = service.buildBody(reservation, "raw-token-abc");
        assertTrue(body.contains("Chào Nguyễn Văn An,"));
        assertTrue(body.contains("K7QX2M"));
        assertTrue(body.contains("Bàn 03"));
        assertTrue(body.contains("Số khách: 4"));
        assertTrue(body.contains("12 Hàng Bè, Hoàn Kiếm, Hà Nội"));
        assertTrue(body.contains("0979880454"));
        assertTrue(body.contains("google.com/maps"));
        assertTrue(body.contains("calendar.google.com/calendar/render"));
        assertTrue(body.contains("giữ bàn tối đa 15 phút"));
        assertTrue(body.contains("hết hạn vào giờ đặt bàn"));
        assertTrue(body.contains("https://demo.example.com/reservations/manage/raw-token-abc?action=cancel"));
        assertTrue(body.contains("https://demo.example.com/reservations/manage/raw-token-abc?action=reschedule"));
        assertTrue(service.buildSubject(reservation).contains("K7QX2M"));
        assertTrue(service.buildSubject(reservation).contains(
                java.time.format.DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy")
                        .withZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).format(futureSlot)));
        String html = service.buildHtmlBody(reservation, "raw-token-abc");
        assertTrue(html.contains("Đổi giờ đặt bàn"));
        assertTrue(html.contains("Hủy đặt bàn"));
        assertTrue(html.contains("#8C1D2C"));
        assertTrue(html.contains("Thêm vào lịch"));
        assertTrue(html.contains("Chỉ đường trên Google Maps"));
        assertEquals("an***@example.com",
                ReservationConfirmationEmailService.maskEmail("an.nguyen@example.com"));
    }

    private TableReservationEntity reservationWithToken(String rawToken, Instant expiresAt) throws Exception {
        table.setStatus(TableStatus.RESERVED);
        return TableReservationEntity.builder()
                .id(UUID.randomUUID()).table(table)
                .customerName("Nguyễn Văn An").customerPhone("0901234567")
                .customerEmail("an.nguyen@example.com").shortCode("K7QX2M")
                .manageTokenHash(sha256(rawToken)).manageTokenExpiresAt(expiresAt)
                .guestCount(4).reservationTime(futureSlot).depositAmount(0L)
                .status(ReservationStatus.CONFIRMED).build();
    }

    @Test
    void manageToken_getReturnsMaskedInfo_cancelOnceThenSecondCancelConflicts() throws Exception {
        TableReservationEntity reservation =
                reservationWithToken("raw-token-abc", futureSlot);
        when(reservationRepository.findByManageTokenHash(sha256("raw-token-abc")))
                .thenReturn(Optional.of(reservation));
        when(reservationRepository.save(any(TableReservationEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
        when(reservationRepository.existsUpcomingActiveReservationForTable(any(), any(), any(), any()))
                .thenReturn(false);

        PublicReservationResponse view = reservationService.getReservationByManageToken("raw-token-abc");
        assertEquals("K7QX2M", view.shortCode());
        assertEquals("N*** A.", view.maskedCustomerName());
        assertEquals("090****567", view.maskedCustomerPhone());
        assertEquals("an***@example.com", view.maskedCustomerEmail());

        PublicReservationResponse cancelled =
                reservationService.cancelReservationByManageToken("raw-token-abc", null);
        assertEquals(ReservationStatus.CANCELLED, cancelled.status());
        assertEquals(TableStatus.VACANT, table.getStatus());
        // Token invalidated and cancellation confirmation email sent.
        assertNull(reservation.getManageTokenHash());
        assertNull(reservation.getManageTokenExpiresAt());
        verify(confirmationEmailService).sendCancellation(reservation);

        BusinessException second = assertThrows(BusinessException.class,
                () -> reservationService.cancelReservationByManageToken("raw-token-abc", null));
        assertEquals("RESERVATION_ALREADY_CANCELLED", second.getErrorCode());
        assertEquals(HttpStatus.CONFLICT, second.getStatus());
    }

    @Test
    void manageToken_wrongTokenIsForbidden() throws Exception {
        when(reservationRepository.findByManageTokenHash(sha256("wrong-token")))
                .thenReturn(Optional.empty());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> reservationService.getReservationByManageToken("wrong-token"));
        assertEquals("INVALID_MANAGE_TOKEN", ex.getErrorCode());
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
    }

    @Test
    void manageToken_expiredTokenIsGoneAndDoesNotCancel() throws Exception {
        TableReservationEntity reservation =
                reservationWithToken("raw-token-abc", Instant.now().minus(1, ChronoUnit.HOURS));
        when(reservationRepository.findByManageTokenHash(sha256("raw-token-abc")))
                .thenReturn(Optional.of(reservation));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> reservationService.cancelReservationByManageToken("raw-token-abc", null));
        assertEquals("MANAGE_TOKEN_EXPIRED", ex.getErrorCode());
        assertEquals(HttpStatus.GONE, ex.getStatus());
        assertEquals(ReservationStatus.CONFIRMED, reservation.getStatus());
        verify(reservationRepository, never()).save(any());
    }

    @Test
    void manageToken_rescheduleRotatesTokenAndSendsNewTimeEmail() throws Exception {
        TableReservationEntity reservation =
                reservationWithToken("raw-token-abc", futureSlot);
        Instant newSlot = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                .plusDays(2).atTime(18, 0)
                .atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        when(reservationRepository.findByManageTokenHash(sha256("raw-token-abc")))
                .thenReturn(Optional.of(reservation));
        when(tableRepository.findByIdForUpdate(tableId)).thenReturn(Optional.of(table));
        when(reservationRepository.existsConflictForTableExcluding(any(), any(), any(), any(), any()))
                .thenReturn(false);
        when(reservationRepository.save(any(TableReservationEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        PublicReservationResponse updated = reservationService.rescheduleReservationByManageToken(
                "raw-token-abc", new RescheduleReservationRequest(newSlot));

        assertEquals(newSlot, updated.reservationTime());
        assertEquals(newSlot, updated.manageTokenExpiresAt());
        // Token rotated: old emailed links die, new email carries the new token.
        assertNotEquals(sha256("raw-token-abc"), reservation.getManageTokenHash());
        org.mockito.ArgumentCaptor<String> newToken =
                org.mockito.ArgumentCaptor.forClass(String.class);
        verify(confirmationEmailService).sendRescheduledConfirmation(
                org.mockito.ArgumentMatchers.eq(reservation), newToken.capture(),
                org.mockito.ArgumentMatchers.eq(futureSlot));
        assertNotEquals("raw-token-abc", newToken.getValue());
        assertEquals(sha256(newToken.getValue()), reservation.getManageTokenHash());
    }

    @Test
    void manageToken_slotsAreOpeningHoursAndMarkConflictsUnavailable() throws Exception {
        TableReservationEntity reservation =
                reservationWithToken("raw-token-abc", futureSlot);
        when(reservationRepository.findByManageTokenHash(sha256("raw-token-abc")))
                .thenReturn(Optional.of(reservation));
        // Only the 18:00 slot conflicts with another booking on this table.
        when(reservationRepository.existsConflictForTableExcluding(any(), any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    Instant windowEnd = inv.getArgument(3);
                    Instant slot1800 = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                            .plusDays(1).atTime(18, 0)
                            .atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
                    return windowEnd.equals(slot1800.plus(2, ChronoUnit.HOURS));
                });

        var slots = reservationService.getManageTimeSlots("raw-token-abc",
                java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1));

        assertEquals(25, slots.size());
        assertEquals("10:00", slots.get(0).time());
        assertEquals("22:00", slots.get(slots.size() - 1).time());
        assertTrue(slots.stream().filter(slot -> slot.time().equals("17:30"))
                .findFirst().orElseThrow().available());
        assertFalse(slots.stream().filter(slot -> slot.time().equals("18:00"))
                .findFirst().orElseThrow().available());
    }

    @Test
    void manageToken_rescheduleRejectsClosedHour() throws Exception {
        TableReservationEntity reservation =
                reservationWithToken("raw-token-abc", futureSlot);
        when(reservationRepository.findByManageTokenHash(sha256("raw-token-abc")))
                .thenReturn(Optional.of(reservation));
        Instant closedHour = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                .plusDays(1).atTime(23, 0)
                .atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();

        BusinessException ex = assertThrows(BusinessException.class,
                () -> reservationService.rescheduleReservationByManageToken(
                        "raw-token-abc", new RescheduleReservationRequest(closedHour)));
        assertEquals("INVALID_RESERVATION_TIME", ex.getErrorCode());
    }

    @Test
    void emailService_rescheduleAndCancellationBodies() {
        ReservationConfirmationEmailService service = new ReservationConfirmationEmailService(
                false, "", "", "https://demo.example.com", null);
        TableReservationEntity reservation = TableReservationEntity.builder()
                .id(UUID.randomUUID()).table(table)
                .customerName("Nguyễn Văn An").customerPhone("0901234567")
                .customerEmail("an.nguyen@example.com").shortCode("K7QX2M")
                .guestCount(4).reservationTime(futureSlot.plus(1, ChronoUnit.DAYS))
                .status(ReservationStatus.CONFIRMED).build();

        String rescheduled = service.buildRescheduledBody(
                reservation, "new-raw-token", futureSlot);
        assertTrue(rescheduled.contains("đổi giờ thành công"));
        assertTrue(rescheduled.contains("Giờ cũ"));
        assertTrue(rescheduled.contains("Giờ mới"));
        assertTrue(rescheduled.contains(
                "https://demo.example.com/reservations/manage/new-raw-token?action=cancel"));
        assertTrue(service.buildRescheduledSubject(reservation).contains("Đã đổi giờ đặt bàn K7QX2M"));
        assertTrue(service.buildRescheduledHtmlBody(reservation, "new-raw-token", futureSlot)
                .contains("Đổi giờ đặt bàn"));

        reservation.setStatus(ReservationStatus.CANCELLED);
        reservation.setCancelReason("Gia đình có việc đột xuất");
        String cancelled = service.buildCancellationBody(reservation);
        assertTrue(cancelled.contains("hủy thành công"));
        assertTrue(cancelled.contains("Gia đình có việc đột xuất"));
        assertFalse(cancelled.contains("/reservations/manage/"));
        assertTrue(service.buildCancellationSubject(reservation).contains("Đã hủy đặt bàn K7QX2M"));
        assertTrue(service.buildCancellationHtmlBody(reservation).contains("Đặt bàn mới"));
    }

    @Test
    void emailService_senderShowsRestaurantName() throws Exception {
        ReservationConfirmationEmailService service = new ReservationConfirmationEmailService(
                true, "hxhbang@gmail.com", "smtp.gmail.com", "https://demo.example.com", null);
        assertEquals("Nhà hàng Phố Cổ", service.senderAddress().getPersonal());
        assertEquals("hxhbang@gmail.com", service.senderAddress().getAddress());
    }
}
