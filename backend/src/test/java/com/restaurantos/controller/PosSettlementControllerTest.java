package com.restaurantos.controller;

import com.restaurantos.config.SecurityConfig;
import com.restaurantos.dto.pos.PosSettlementDtos;
import com.restaurantos.exception.GlobalExceptionHandler;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.security.JwtTokenProvider;
import com.restaurantos.service.PosSettlementService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PosSettlementController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class PosSettlementControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private PosSettlementService posSettlementService;

    @MockBean
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private UserRepository userRepository;

    @Test
    void settleTable_withoutToken_returns401() throws Exception {
        mockMvc.perform(post("/api/v1/pos/tables/{id}/settle", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"CASH\",\"idempotencyKey\":\"k1\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = {"TABLE:STATE:UPDATE", "ORDER:ACTIVE:VIEW"})
    void settleTable_asWaiter_returns403() throws Exception {
        mockMvc.perform(post("/api/v1/pos/tables/{id}/settle", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"CASH\",\"idempotencyKey\":\"k2\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(authorities = "POS:SETTLEMENT:EXECUTE")
    void settleTable_asCashier_forwardsManagerApprovalTokenHeaderAndReturns200() throws Exception {
        UUID tableId = UUID.randomUUID();
        UUID billId = UUID.randomUUID();
        PosSettlementDtos.SettlementResponse mockRes = new PosSettlementDtos.SettlementResponse(
                billId, "HD-20261202-12345678", UUID.randomUUID(), tableId, "Bàn 04", List.of(tableId),
                200000L, 20000L, "VIP 10%", 14400L, 0L, 194400L, 0L, 194400L, "CASH", 200000L, 5600L,
                "idem-hdr-1", Instant.now(), List.of()
        );
        when(posSettlementService.settleTable(eq(tableId), any(), eq("idem-hdr-1"), any())).thenReturn(mockRes);

        mockMvc.perform(post("/api/v1/pos/tables/{id}/settle", tableId)
                        .header("X-Idempotency-Key", "idem-hdr-1")
                        .header("X-Manager-Approval-Token", "mgr-jwt-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"CASH\",\"cashReceived\":200000,\"discountAmount\":20000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.billCode").value("HD-20261202-12345678"));

        ArgumentCaptor<PosSettlementDtos.SettleTableRequest> reqCaptor = ArgumentCaptor.forClass(PosSettlementDtos.SettleTableRequest.class);
        verify(posSettlementService).settleTable(eq(tableId), reqCaptor.capture(), eq("idem-hdr-1"), any());
        assertThat(reqCaptor.getValue().managerApprovalToken()).isEqualTo("mgr-jwt-token");
    }

    @Test
    @WithMockUser(authorities = "POS:SETTLEMENT:EXECUTE")
    void hardwareEndpoints_returnSimulatedTrueFlag() throws Exception {
        mockMvc.perform(post("/api/v1/pos/hardware/escpos/print")
                        .header("X-Idempotency-Key", "hw-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiptNo\":\"HD-01\",\"tableLabel\":\"Bàn 04\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.simulated").value(true));
    }
}
