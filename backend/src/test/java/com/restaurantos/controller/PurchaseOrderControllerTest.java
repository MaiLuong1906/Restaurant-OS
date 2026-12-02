package com.restaurantos.controller;

import com.restaurantos.config.SecurityConfig;
import com.restaurantos.dto.PurchaseOrderDtos.PurchaseOrderResponse;
import com.restaurantos.dto.SupplierSummaryResponse;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.security.JwtTokenProvider;
import com.restaurantos.service.PurchaseOrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PurchaseOrderController.class)
@Import(SecurityConfig.class)
class PurchaseOrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private PurchaseOrderService purchaseOrderService;

    @MockBean
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private UserRepository userRepository;

    @Test
    void getPurchaseOrders_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/inventory/purchase-orders"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = {"INVENTORY:STOCK:VIEW", "INVENTORY:PO_INBOUND:APPROVE"})
    void createPurchaseOrder_asManagerWithoutCreateApprove_returns403() throws Exception {
        String body = """
                {
                  "supplierId": "%s",
                  "items": [{"itemId": "%s", "quantityOrdered": 5, "unitCost": 100000}]
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/api/v1/inventory/purchase-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(authorities = {"INVENTORY:STOCK:VIEW", "KDS:QUEUE:VIEW"})
    void receivePurchaseOrder_asChefWithoutInboundApprove_returns403() throws Exception {
        String body = """
                {
                  "items": [{"itemId": "%s", "quantityReceived": 5, "qualityStatus": "ACCEPTED"}]
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/v1/inventory/purchase-orders/{id}/receive", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(authorities = "INVENTORY:STOCK:VIEW")
    void getPurchaseOrders_asChefWithStockView_returns200() throws Exception {
        when(purchaseOrderService.getPurchaseOrders(null, null, null)).thenReturn(List.of(
                PurchaseOrderResponse.builder().id(UUID.randomUUID()).poCode("PO-20261202-01").status("DRAFT").build()));

        mockMvc.perform(get("/api/v1/inventory/purchase-orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].poCode").value("PO-20261202-01"));
    }

    @Test
    @WithMockUser(authorities = "INVENTORY:STOCK:VIEW")
    void getActiveSuppliers_returns200() throws Exception {
        when(purchaseOrderService.getActiveSuppliers()).thenReturn(List.of(
                SupplierSummaryResponse.builder().id(UUID.randomUUID()).name("Chợ Hàn — Sạp Rau Củ").build(),
                SupplierSummaryResponse.builder().id(UUID.randomUUID()).name("NCC Thực Phẩm Miền Trung").build()));

        mockMvc.perform(get("/api/v1/inventory/suppliers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
    }

    @Test
    @WithMockUser(authorities = "INVENTORY:PO:CREATE_APPROVE")
    void createPurchaseOrder_asOwner_returns201() throws Exception {
        UUID poId = UUID.randomUUID();
        when(purchaseOrderService.createPurchaseOrder(any())).thenReturn(
                PurchaseOrderResponse.builder().id(poId).poCode("PO-20261202-01").status("DRAFT").totalCost(500_000L).build());

        String body = """
                {
                  "supplierId": "%s",
                  "items": [{"itemId": "%s", "quantityOrdered": 5, "unitCost": 100000}]
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/api/v1/inventory/purchase-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.totalCost").value(500000));
    }
}
