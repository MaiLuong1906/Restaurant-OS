package com.restaurantos.controller;

import com.restaurantos.config.SecurityConfig;
import com.restaurantos.dto.pos.PosShiftDtos;
import com.restaurantos.exception.GlobalExceptionHandler;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.security.JwtTokenProvider;
import com.restaurantos.service.PosShiftService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PosShiftController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class PosShiftControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private PosShiftService posShiftService;

    @MockBean
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private UserRepository userRepository;

    @Test
    @WithMockUser(authorities = "TABLE:FLOOR_PLAN:VIEW")
    void getCurrentShift_asWaiterWithoutPosShiftPermission_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/pos/shifts/current"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(authorities = "POS:CASH_SHIFT:EXECUTE")
    void approveShift_asCashierWithoutApprovePermission_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/pos/shifts/{shiftId}/approve", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approvalNote\":\"OK\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(authorities = "POS:CASH_SHIFT:APPROVE")
    void approveShift_asManager_returns200() throws Exception {
        UUID shiftId = UUID.randomUUID();
        PosShiftDtos.CashShiftResponse mockRes = new PosShiftDtos.CashShiftResponse(
                shiftId, UUID.randomUUID(), "Thu ngân", Instant.now(), Instant.now(),
                1000000L, 200000L, 0L, 0L, 1200000L, 0L, 0L, 0L, 2, 200000L,
                1205000L, 5000L, "Thừa 5k", "CLOSED", UUID.randomUUID(), "Quản lý", null, List.of()
        );
        when(posShiftService.approveShift(eq(shiftId), eq("Đã kiểm tra"), any())).thenReturn(mockRes);

        mockMvc.perform(post("/api/v1/pos/shifts/{shiftId}/approve", shiftId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approvalNote\":\"Đã kiểm tra\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("CLOSED"));
    }

    @Test
    @WithMockUser(authorities = "POS:CASH_SHIFT:EXECUTE")
    void recordPayout_invalidAmountOrBlankNote_returns400ValidationError() throws Exception {
        mockMvc.perform(post("/api/v1/pos/shifts/payouts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":0,\"note\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }
}
