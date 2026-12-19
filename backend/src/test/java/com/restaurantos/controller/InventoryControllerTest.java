package com.restaurantos.controller;

import com.restaurantos.config.SecurityConfig;
import com.restaurantos.dto.InventoryItemStockResponse;
import com.restaurantos.dto.InventoryStockInResponse;
import com.restaurantos.exception.ResourceNotFoundException;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.security.JwtTokenProvider;
import com.restaurantos.service.InventoryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(InventoryController.class)
@Import(SecurityConfig.class)
class InventoryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private InventoryService inventoryService;

    @MockBean
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private UserRepository userRepository;

    @Test
    @WithMockUser(authorities = "INVENTORY:STOCK:VIEW")
    void getInventoryItems_returnsAll13SeededItemsWithCorrectStatus() throws Exception {
        UUID supplierMeatId = UUID.fromString("11111111-1111-1111-1111-111111111001");
        UUID supplierFreshId = UUID.fromString("11111111-1111-1111-1111-111111111002");
        List<InventoryItemStockResponse> items = List.of(
                item("NL-BO-NAM", "Thịt bò nạm", "kg", "20.000", "5.000", 280000L, 5600000L, "ok", supplierMeatId, "NCC Thực Phẩm Miền Trung"),
                item("NL-XUONG-BO", "Xương bò", "kg", "15.000", "5.000", 90000L, 1350000L, "ok", supplierMeatId, "NCC Thực Phẩm Miền Trung"),
                item("NL-BANH-PHO", "Bánh phở tươi", "kg", "10.000", "3.000", 25000L, 250000L, "ok", supplierFreshId, "Chợ Hàn — Sạp Rau Củ"),
                item("NL-BA-CHI", "Thịt ba chỉ", "kg", "12.000", "5.000", 180000L, 2160000L, "ok", supplierMeatId, "NCC Thực Phẩm Miền Trung"),
                item("NL-BUN", "Bún tươi", "kg", "8.000", "3.000", 18000L, 144000L, "ok", supplierFreshId, "Chợ Hàn — Sạp Rau Củ"),
                item("NL-RAU-SONG", "Rau sống", "kg", "6.000", "3.000", 40000L, 240000L, "ok", supplierFreshId, "Chợ Hàn — Sạp Rau Củ"),
                item("NL-CAPHE", "Cà phê Robusta", "kg", "6.000", "2.000", 180000L, 1080000L, "ok", supplierMeatId, "NCC Thực Phẩm Miền Trung"),
                item("NL-MUOI", "Muối biển", "kg", "3.000", "1.000", 15000L, 45000L, "ok", supplierMeatId, "NCC Thực Phẩm Miền Trung"),
                item("NL-SUA-DAC", "Sữa đặc", "lít", "10.000", "2.000", 65000L, 650000L, "ok", supplierMeatId, "NCC Thực Phẩm Miền Trung"),
                item("NL-TRA-LAI", "Trà lài", "kg", "0.500", "1.000", 220000L, 110000L, "low", supplierMeatId, "NCC Thực Phẩm Miền Trung"),
                item("NL-MANG-CAU", "Mãng cầu xiêm", "kg", "8.000", "3.000", 60000L, 480000L, "ok", supplierFreshId, "Chợ Hàn — Sạp Rau Củ"),
                item("NL-HEO-XAY", "Thịt heo xay", "kg", "10.000", "5.000", 140000L, 1400000L, "ok", supplierMeatId, "NCC Thực Phẩm Miền Trung"),
                item("NL-SA", "Sả cây", "kg", "5.000", "2.000", 30000L, 150000L, "ok", supplierFreshId, "Chợ Hàn — Sạp Rau Củ")
        );

        when(inventoryService.getInventoryItems(null, null, null)).thenReturn(items);

        mockMvc.perform(get("/api/v1/inventory/items"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(13))
                .andExpect(jsonPath("$.data[9].code").value("NL-TRA-LAI"))
                .andExpect(jsonPath("$.data[9].status").value("low"));
    }

    @Test
    @WithMockUser(authorities = "INVENTORY:STOCK:VIEW")
    void getInventoryItems_searchByCoffee_returnsOneRow() throws Exception {
        UUID supplierMeatId = UUID.fromString("11111111-1111-1111-1111-111111111001");
        when(inventoryService.getInventoryItems(null, "cà phê", null)).thenReturn(List.of(
                item("NL-CAPHE", "Cà phê Robusta", "kg", "6.000", "2.000", 180000L, 1080000L, "ok", supplierMeatId, "NCC Thực Phẩm Miền Trung")
        ));

        mockMvc.perform(get("/api/v1/inventory/items").param("q", "cà phê"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].code").value("NL-CAPHE"));
    }

    @Test
    @WithMockUser(authorities = "INVENTORY:STOCK:VIEW")
    void getInventoryItems_lowStockTrue_passesFlagToService() throws Exception {
        UUID supplierId = UUID.fromString("11111111-1111-1111-1111-111111111001");
        when(inventoryService.getInventoryItems(null, null, true)).thenReturn(List.of(
                item("NL-TRA-LAI", "Trà lài", "kg", "0.500", "1.000", 220000L, 110000L, "low", supplierId, "NCC")
        ));

        mockMvc.perform(get("/api/v1/inventory/items").param("lowStock", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].status").value("low"));
    }

    @Test
    @WithMockUser(authorities = "INVENTORY:STOCK:VIEW")
    void getInventoryItemDetail_notFound_returns404() throws Exception {
        UUID missingId = UUID.randomUUID();
        when(inventoryService.getInventoryItemDetail(missingId))
                .thenThrow(new ResourceNotFoundException("Không tìm thấy nguyên liệu với ID: " + missingId));

        mockMvc.perform(get("/api/v1/inventory/items/{id}", missingId))
                .andExpect(status().isNotFound());
    }

    @Test
    void getInventoryItems_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/inventory/items"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = "ORDER:ACTIVE:VIEW")
    void getInventoryItems_withoutInventoryPermission_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/inventory/items"))
                .andExpect(status().isForbidden());
    }

    @Test
    void stockIn_withoutToken_returns401() throws Exception {
        String body = """
                {
                  "itemId": "%s",
                  "quantity": 5,
                  "unitCost": 200000,
                  "idempotencyKey": "idem-unauth"
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/v1/inventory/stock-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = {
            "INVENTORY:STOCK:VIEW",
            "INVENTORY:PREP_PRODUCTION:EXECUTE",
            "INVENTORY:STOCK_AUDIT:EXECUTE",
            "KDS:QUEUE:VIEW",
            "KDS:COOKING_STATUS:UPDATE"
    })
    void stockIn_asChefRole_returns403() throws Exception {
        String body = """
                {
                  "itemId": "%s",
                  "quantity": 5,
                  "unitCost": 200000,
                  "idempotencyKey": "idem-chef-403"
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/v1/inventory/stock-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(authorities = "INVENTORY:PO_INBOUND:APPROVE")
    void stockIn_withInboundApprovePermission_returns200() throws Exception {
        UUID itemId = UUID.randomUUID();
        UUID txId = UUID.randomUUID();
        when(inventoryService.stockIn(any())).thenReturn(InventoryStockInResponse.builder()
                .itemId(itemId)
                .newStock(new BigDecimal("25.000"))
                .newCostPerUnit(264_000L)
                .balanceAfter(new BigDecimal("25.000"))
                .transactionId(txId)
                .build());

        String body = """
                {
                  "itemId": "%s",
                  "quantity": 5.0,
                  "unitCost": 200000,
                  "idempotencyKey": "idem-ok-1"
                }
                """.formatted(itemId);

        mockMvc.perform(post("/api/v1/inventory/stock-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.itemId").value(itemId.toString()))
                .andExpect(jsonPath("$.data.newStock").value(25.0))
                .andExpect(jsonPath("$.data.newCostPerUnit").value(264000))
                .andExpect(jsonPath("$.data.balanceAfter").value(25.0))
                .andExpect(jsonPath("$.data.transactionId").value(txId.toString()));
    }

    @Test
    @WithMockUser(authorities = "INVENTORY:PO_INBOUND:APPROVE")
    void stockIn_invalidPayload_returns400() throws Exception {
        String zeroQtyBody = """
                {
                  "itemId": "%s",
                  "quantity": 0,
                  "unitCost": 200000,
                  "idempotencyKey": "idem-bad-qty"
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/v1/inventory/stock-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(zeroQtyBody))
                .andExpect(status().isBadRequest());

        String negCostBody = """
                {
                  "itemId": "%s",
                  "quantity": 5,
                  "unitCost": -1,
                  "idempotencyKey": "idem-bad-cost"
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/v1/inventory/stock-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(negCostBody))
                .andExpect(status().isBadRequest());

        String tinyQtyBody = """
                {
                  "itemId": "%s",
                  "quantity": 0.0004,
                  "unitCost": 200000,
                  "idempotencyKey": "idem-tiny-qty"
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/v1/inventory/stock-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tinyQtyBody))
                .andExpect(status().isBadRequest());

        String hugeQtyBody = """
                {
                  "itemId": "%s",
                  "quantity": 1000000000,
                  "unitCost": 200000,
                  "idempotencyKey": "idem-huge-qty"
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/v1/inventory/stock-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(hugeQtyBody))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(authorities = "INVENTORY:PO_INBOUND:APPROVE")
    void stockIn_idempotencyKeyConflict_returns409() throws Exception {
        when(inventoryService.stockIn(any()))
                .thenThrow(new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.CONFLICT,
                        "idempotencyKey đã được sử dụng cho nguyên liệu khác"));

        String body = """
                {
                  "itemId": "%s",
                  "quantity": 5,
                  "unitCost": 200000,
                  "idempotencyKey": "idem-conflict"
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/v1/inventory/stock-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(authorities = "INVENTORY:PO_INBOUND:APPROVE")
    void stockIn_missingItem_returns404() throws Exception {
        UUID missingId = UUID.randomUUID();
        when(inventoryService.stockIn(any()))
                .thenThrow(new ResourceNotFoundException("Không tìm thấy nguyên liệu với ID: " + missingId));

        String body = """
                {
                  "itemId": "%s",
                  "quantity": 5,
                  "unitCost": 200000,
                  "idempotencyKey": "idem-missing"
                }
                """.formatted(missingId);

        mockMvc.perform(post("/api/v1/inventory/stock-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound());
    }

    private InventoryItemStockResponse item(
            String code,
            String name,
            String unit,
            String currentStock,
            String minimumThreshold,
            Long costPerUnit,
            Long totalValue,
            String status,
            UUID supplierId,
            String supplierName) {
        return InventoryItemStockResponse.builder()
                .id(UUID.randomUUID())
                .code(code)
                .name(name)
                .unit(unit)
                .currentStock(new BigDecimal(currentStock))
                .minimumThreshold(new BigDecimal(minimumThreshold))
                .costPerUnit(costPerUnit)
                .totalValue(totalValue)
                .status(status)
                .preferredSupplierId(supplierId)
                .preferredSupplierName(supplierName)
                .build();
    }
}
