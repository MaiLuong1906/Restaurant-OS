package com.restaurantos.controller;

import com.restaurantos.config.SecurityConfig;
import com.restaurantos.dto.OrderDtos;
import com.restaurantos.exception.GlobalExceptionHandler;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.security.JwtTokenProvider;
import com.restaurantos.service.TableService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PosTableMergeController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class PosTableMergeControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private TableService tableService;

    @MockBean
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private UserRepository userRepository;

    @Test
    void mergeAndSplit_withoutToken_returns401() throws Exception {
        String mergeBody = """
                {
                  "sourceTableIds": ["%s"],
                  "targetTableId": "%s",
                  "idempotencyKey": "idem-401"
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/api/v1/pos/invoices/merge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mergeBody))
                .andExpect(status().isUnauthorized());

        String splitBody = """
                {
                  "masterTableId": "%s",
                  "memberTableIds": ["%s"],
                  "idempotencyKey": "idem-401"
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/api/v1/pos/tables/split")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(splitBody))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(authorities = {"TABLE:STATE:UPDATE", "ORDER:ACTIVE:VIEW", "ORDER:CREATE:EXECUTE"})
    void mergeAndSplit_asWaiterWithTableStateUpdateOnly_returns403() throws Exception {
        String mergeBody = """
                {
                  "sourceTableIds": ["%s"],
                  "targetTableId": "%s",
                  "idempotencyKey": "idem-waiter-403"
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/api/v1/pos/invoices/merge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mergeBody))
                .andExpect(status().isForbidden());

        String splitBody = """
                {
                  "masterTableId": "%s",
                  "memberTableIds": ["%s"],
                  "idempotencyKey": "idem-waiter-split-403"
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/api/v1/pos/tables/split")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(splitBody))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(authorities = "POS:BILL_SPLIT_MERGE:EXECUTE")
    void mergeAndSplit_asCashier_returns200AndForwardsHeaderIdempotencyKey() throws Exception {
        UUID masterId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();

        OrderDtos.TableResponse resp = new OrderDtos.TableResponse(masterId, "Bàn 04", 6, "SERVING", UUID.randomUUID());
        when(tableService.mergeTables(any())).thenReturn(List.of(resp));
        when(tableService.splitMergedTables(any())).thenReturn(List.of(resp));

        String mergeBody = """
                {
                  "sourceTableIds": ["%s"],
                  "targetTableId": "%s"
                }
                """.formatted(memberId, masterId);

        mockMvc.perform(post("/api/v1/pos/invoices/merge")
                        .header("X-Idempotency-Key", "hdr-merge-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mergeBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].tableNumber").value("Bàn 04"));

        ArgumentCaptor<OrderDtos.MergeTablesRequest> mergeCaptor = ArgumentCaptor.forClass(OrderDtos.MergeTablesRequest.class);
        verify(tableService).mergeTables(mergeCaptor.capture());
        assertThat(mergeCaptor.getValue().idempotencyKey()).isEqualTo("hdr-merge-key-1");

        String splitBody = """
                {
                  "masterTableId": "%s",
                  "memberTableIds": ["%s"]
                }
                """.formatted(masterId, memberId);

        mockMvc.perform(post("/api/v1/pos/tables/split")
                        .header("X-Idempotency-Key", "hdr-split-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(splitBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        ArgumentCaptor<OrderDtos.SplitMergedTablesRequest> splitCaptor = ArgumentCaptor.forClass(OrderDtos.SplitMergedTablesRequest.class);
        verify(tableService).splitMergedTables(splitCaptor.capture());
        assertThat(splitCaptor.getValue().idempotencyKey()).isEqualTo("hdr-split-key-1");
    }

    @Test
    @WithMockUser(authorities = "POS:BILL_SPLIT_MERGE:EXECUTE")
    void mergeAndSplit_invalidPayload_returns400ValidationError() throws Exception {
        String invalidMerge = """
                {
                  "sourceTableIds": [],
                  "targetTableId": null
                }
                """;

        mockMvc.perform(post("/api/v1/pos/invoices/merge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidMerge))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        String invalidSplit = """
                {
                  "masterTableId": null,
                  "memberTableIds": []
                }
                """;

        mockMvc.perform(post("/api/v1/pos/tables/split")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidSplit))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }
}
