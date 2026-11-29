package com.restaurantos.controller;

import com.restaurantos.config.KdsLocalSecurityConfig;
import com.restaurantos.config.SecurityConfig;
import com.restaurantos.service.KdsStockService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(KdsStockController.class)
@Import({SecurityConfig.class, KdsLocalSecurityConfig.class})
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
}
