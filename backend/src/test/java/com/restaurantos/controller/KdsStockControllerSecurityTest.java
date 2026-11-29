package com.restaurantos.controller;

import com.restaurantos.config.KdsLocalSecurityConfig;
import com.restaurantos.config.SecurityConfig;
import com.restaurantos.dto.WasteLogDto;
import com.restaurantos.service.KdsStockService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(KdsStockController.class)
@Import({ SecurityConfig.class, KdsLocalSecurityConfig.class })
@ActiveProfiles("test")
class KdsStockControllerSecurityTest {

        @Autowired
        private MockMvc mockMvc;

        @MockBean
        private KdsStockService kdsStockService;

        @Test
        @DisplayName("Case 6: GET /api/v1/kds/stock và /stock/{id} không token trả về 401")
        void listStock_withoutToken_returns401() throws Exception {
                mockMvc.perform(get("/api/v1/kds/stock"))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(get("/api/v1/kds/stock/" + UUID.randomUUID()))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(post("/api/v1/kds/prep-batches"))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(post("/api/v1/kds/stock-counts"))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(post("/api/v1/kds/wastages"))
                                .andExpect(status().isUnauthorized());
        }

    @Test
    @WithMockUser(authorities = "KDS:QUEUE:VIEW")
    @DisplayName("Case 9: POST /api/v1/kds/wastages với role không có KDS:WASTAGE:CREATE trả về 403")
    void createWastage_withoutPermission_returns403() throws Exception {
        String body = String.format(
                "{\"dishId\":\"%s\",\"quantity\":1,\"reason\":\"Nấu hỏng\"}",
                UUID.randomUUID()
        );
        mockMvc.perform(post("/api/v1/kds/wastages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(authorities = "KDS:WASTAGE:CREATE")
    @DisplayName("Case 9: POST /api/v1/kds/wastages với quyền KDS:WASTAGE:CREATE trả về 200")
    void createWastage_withPermission_returns200() throws Exception {
        UUID dishId = UUID.randomUUID();
        when(kdsStockService.createWastage(any(), any())).thenReturn(
                WasteLogDto.builder()
                        .id(UUID.randomUUID())
                        .dishId(dishId)
                        .dishName("Phở Bò")
                        .quantity(1)
                        .reason("Nấu hỏng")
                        .recordedBy("CHEF")
                        .recordedAt(Instant.now())
                        .build()
        );
        String body = String.format(
                "{\"dishId\":\"%s\",\"quantity\":1,\"reason\":\"Nấu hỏng\"}",
                dishId
        );
        mockMvc.perform(post("/api/v1/kds/wastages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
    }
}
