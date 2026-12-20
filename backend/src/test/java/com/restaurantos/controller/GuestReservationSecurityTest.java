package com.restaurantos.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.config.SecurityConfig;
import com.restaurantos.dto.reservation.AvailableTableResponse;
import com.restaurantos.dto.reservation.CreateReservationRequest;
import com.restaurantos.dto.reservation.GuestCancelReservationRequest;
import com.restaurantos.dto.reservation.PublicReservationResponse;
import com.restaurantos.dto.reservation.ReservationResponse;
import com.restaurantos.enums.DepositMethod;
import com.restaurantos.enums.ReservationStatus;
import com.restaurantos.enums.TableStatus;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.exception.GlobalExceptionHandler;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.security.JwtAuthenticationFilter;
import com.restaurantos.security.JwtTokenProvider;
import com.restaurantos.security.ManageLinkRateLimiter;
import com.restaurantos.service.ReservationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReservationController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class, JwtAuthenticationFilter.class})
class GuestReservationSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private ReservationService reservationService;

    @MockBean
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private ManageLinkRateLimiter manageLinkRateLimiter;

    @MockBean
    private UserRepository userRepository;

    @Test
    void guest_canCheckAvailableTables_withoutToken() throws Exception {
        UUID tableId = UUID.randomUUID();
        when(reservationService.getAvailableTables(any(Instant.class), eq(4), any()))
                .thenReturn(List.of(new AvailableTableResponse(
                        tableId, "T01", 4, TableStatus.VACANT, UUID.randomUUID(), "Sảnh chính", null
                )));

        mockMvc.perform(get("/api/v1/reservations/available-tables")
                        .param("time", Instant.now().plus(2, ChronoUnit.HOURS).toString())
                        .param("guestCount", "4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].tableNumber").value("T01"))
                .andExpect(jsonPath("$.data[0].qrCodeToken").doesNotExist());
    }

    @Test
    void guest_canCreateReservation_withoutToken() throws Exception {
        UUID reservationId = UUID.randomUUID();
        UUID tableId = UUID.randomUUID();
        Instant time = Instant.now().plus(3, ChronoUnit.HOURS);

        when(reservationService.createReservation(any(CreateReservationRequest.class), eq("idem-guest-1")))
                .thenReturn(new ReservationResponse(
                        reservationId, tableId, "T01", 4, TableStatus.RESERVED, null,
                        UUID.randomUUID(), "Sảnh chính",
                        "Nguyen Van A", "0901234567", 4, time,
                        0L, DepositMethod.VIETQR, ReservationStatus.CONFIRMED,
                        "Bàn gần cửa", null, null, null, null, null, Instant.now(), Instant.now()
                ));

        CreateReservationRequest req = new CreateReservationRequest(
                tableId, "Nguyen Van A", "0901234567", 4, time, 0L, DepositMethod.VIETQR, "Bàn gần cửa", null, null
        );

        mockMvc.perform(post("/api/v1/reservations")
                        .header("X-Idempotency-Key", "idem-guest-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(reservationId.toString()))
                .andExpect(jsonPath("$.data.qrCodeToken").doesNotExist());
    }

    @Test
    void guest_cancelByCode_withWrongPhone_returns403() throws Exception {
        when(reservationService.cancelReservationByCode(any(GuestCancelReservationRequest.class), any()))
                .thenThrow(new BusinessException(HttpStatus.FORBIDDEN, "PHONE_MISMATCH", "Số điện thoại không khớp với thông tin đặt bàn"));

        GuestCancelReservationRequest req = new GuestCancelReservationRequest(
                UUID.randomUUID().toString(), "0999999999", "Đổi lịch"
        );

        mockMvc.perform(post("/api/v1/reservations/cancel-by-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void guest_cannotListReservations_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/reservations"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = {"TABLE:RESERVATION:VIEW"})
    void staff_canListReservations_withAuthority() throws Exception {
        when(reservationService.listReservations(any(), any(), any())).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/reservations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void guest_canViewAndCancelReservation_viaManageToken_withoutLogin() throws Exception {
        Instant time = Instant.now().plus(3, ChronoUnit.HOURS);
        PublicReservationResponse view = new PublicReservationResponse(
                "K7QX2M", "N*** A.", "090****567", "an***@example.com",
                "Bàn 03", "Sảnh chính", 4, time, ReservationStatus.CONFIRMED,
                time.plus(24, ChronoUnit.HOURS));
        when(reservationService.getReservationByManageToken("raw-token-abc")).thenReturn(view);
        when(reservationService.cancelReservationByManageToken(eq("raw-token-abc"), any()))
                .thenReturn(new PublicReservationResponse(
                        "K7QX2M", "N*** A.", "090****567", "an***@example.com",
                        "Bàn 03", "Sảnh chính", 4, time, ReservationStatus.CANCELLED,
                        time.plus(24, ChronoUnit.HOURS)));

        mockMvc.perform(get("/api/v1/reservations/manage/raw-token-abc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.shortCode").value("K7QX2M"))
                .andExpect(jsonPath("$.data.maskedCustomerPhone").value("090****567"));

        mockMvc.perform(post("/api/v1/reservations/manage/raw-token-abc/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
    }
}
