package com.restaurantos.controller;

import com.restaurantos.config.SecurityConfig;
import com.restaurantos.dto.AdminFloorPlanDtos;
import com.restaurantos.dto.OrderDtos;
import com.restaurantos.exception.GlobalExceptionHandler;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.security.JwtTokenProvider;
import com.restaurantos.service.AdminFloorPlanService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminFloorPlanController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class AdminFloorPlanControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AdminFloorPlanService adminFloorPlanService;

    @MockBean
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private UserRepository userRepository;

    @Test
    void zonesEndpoint_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/admin/zones"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = {"TABLE:FLOOR_PLAN:VIEW"})
    void listZones_withFloorPlanViewAuthority_returns200() throws Exception {
        UUID zoneId = UUID.randomUUID();
        when(adminFloorPlanService.listZones()).thenReturn(List.of(
                new AdminFloorPlanDtos.AdminZoneResponse(zoneId, "Tầng 1", 1, 6L)
        ));

        mockMvc.perform(get("/api/v1/admin/zones"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].name").value("Tầng 1"))
                .andExpect(jsonPath("$.data[0].tableCount").value(6));
    }

    @Test
    @WithMockUser(authorities = {"TABLE:FLOOR_PLAN:VIEW"})
    void createTable_withoutLayoutUpdateAuthority_returns403() throws Exception {
        String body = """
                {
                  "tableNumber": "A10",
                  "zoneId": "%s",
                  "capacity": 4
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/v1/admin/tables")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(authorities = {"TABLE:FLOOR_LAYOUT:UPDATE"})
    void createTable_withLayoutUpdateAuthority_returns201() throws Exception {
        UUID zoneId = UUID.randomUUID();
        UUID tableId = UUID.randomUUID();
        OrderDtos.TableLayoutCoordinates coords = new OrderDtos.TableLayoutCoordinates(80, 120, 100, 80, "RECTANGLE", 0);
        when(adminFloorPlanService.createTable(any())).thenReturn(new OrderDtos.TableResponse(
                tableId, "A10", 4, "VACANT", null, zoneId, "Tầng 1", null, null, null, null, "TBL-123456", coords
        ));

        String body = """
                {
                  "tableNumber": "A10",
                  "zoneId": "%s",
                  "capacity": 4,
                  "layoutCoordinates": { "x": 80, "y": 120, "width": 100, "height": 80, "shape": "RECTANGLE", "rotation": 0 }
                }
                """.formatted(zoneId);

        mockMvc.perform(post("/api/v1/admin/tables")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.tableNumber").value("A10"))
                .andExpect(jsonPath("$.data.qrCodeToken").value("TBL-123456"))
                .andExpect(jsonPath("$.data.layoutCoordinates.x").value(80));
    }

    @Test
    @WithMockUser(authorities = {"TABLE:FLOOR_LAYOUT:UPDATE"})
    void batchUpdateLayout_withValidPayload_returns200() throws Exception {
        UUID tableId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        OrderDtos.TableLayoutCoordinates coords = new OrderDtos.TableLayoutCoordinates(200, 140, 90, 90, "CIRCLE", 0);
        when(adminFloorPlanService.batchUpdateLayout(any())).thenReturn(List.of(
                new OrderDtos.TableResponse(
                        tableId, "VIP-01", 6, "VACANT", null, zoneId, "Tầng 2", null, null, null, null, "TBL-VIP01", coords
                )
        ));

        String body = """
                {
                  "tables": [
                    {
                      "tableId": "%s",
                      "zoneId": "%s",
                      "layoutCoordinates": { "x": 200, "y": 140, "width": 90, "height": 90, "shape": "CIRCLE", "rotation": 0 }
                    }
                  ]
                }
                """.formatted(tableId, zoneId);

        mockMvc.perform(put("/api/v1/admin/tables/layout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].layoutCoordinates.shape").value("CIRCLE"));
    }

    @Test
    @WithMockUser(authorities = {"TABLE:FLOOR_LAYOUT:UPDATE"})
    void createTable_invalidCapacity_returns400() throws Exception {
        String body = """
                {
                  "tableNumber": "A10",
                  "zoneId": "%s",
                  "capacity": 0
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/v1/admin/tables")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(authorities = {"TABLE:FLOOR_LAYOUT:UPDATE"})
    void deleteZoneAndTable_andRegenerateQr_return200() throws Exception {
        UUID zoneId = UUID.randomUUID();
        UUID tableId = UUID.randomUUID();
        when(adminFloorPlanService.regenerateQrToken(tableId)).thenReturn(new OrderDtos.TableResponse(
                tableId, "A10", 4, "VACANT", null, zoneId, "Tầng 1", null, null, null, null, "TBL-NEWQR",
                OrderDtos.TableLayoutCoordinates.defaultCoordinates()
        ));

        mockMvc.perform(post("/api/v1/admin/tables/" + tableId + "/regenerate-qr"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.qrCodeToken").value("TBL-NEWQR"));

        mockMvc.perform(delete("/api/v1/admin/tables/" + tableId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        mockMvc.perform(delete("/api/v1/admin/zones/" + zoneId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    @WithMockUser(authorities = {"TABLE:FLOOR_PLAN:VIEW"})
    void listTablesForAdmin_withoutLayoutUpdateAuthority_returns403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/tables"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(authorities = {"TABLE:FLOOR_LAYOUT:UPDATE"})
    void listTablesForAdmin_withLayoutUpdateAuthority_returns200WithQrCodeToken() throws Exception {
        UUID tableId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        when(adminFloorPlanService.listTables()).thenReturn(List.of(
                new OrderDtos.TableResponse(
                        tableId, "A01", 4, "VACANT", null, zoneId, "Tầng 1", null, null, null, null,
                        "TBL-ADMIN-SECRET", OrderDtos.TableLayoutCoordinates.defaultCoordinates()
                )
        ));

        mockMvc.perform(get("/api/v1/admin/tables"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].qrCodeToken").value("TBL-ADMIN-SECRET"));
    }
}
