package com.restaurantos.controller;

import com.restaurantos.config.SecurityConfig;
import com.restaurantos.dto.InventoryItemStockResponse;
import com.restaurantos.exception.ResourceNotFoundException;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.security.JwtTokenProvider;
import com.restaurantos.service.InventoryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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

        when(inventoryService.getInventoryItems(null, null)).thenReturn(items);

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
        when(inventoryService.getInventoryItems(null, "cà phê")).thenReturn(List.of(
                item("NL-CAPHE", "Cà phê Robusta", "kg", "6.000", "2.000", 180000L, 1080000L, "ok", supplierMeatId, "NCC Thực Phẩm Miền Trung")
        ));

        mockMvc.perform(get("/api/v1/inventory/items").param("q", "cà phê"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].code").value("NL-CAPHE"));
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
