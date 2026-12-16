package com.restaurantos.service;

import com.restaurantos.controller.SepayWebhookController;
import com.restaurantos.dto.BillingDtos.PosVietQrPreviewResponse;
import com.restaurantos.dto.BillingDtos.SettleOrderResponse;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.service.SepayWebhookService.SepayWebhookPayload;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SepayWebhookTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private BillingService billingService;

    @InjectMocks
    private SepayWebhookService sepayWebhookService;

    private SepayWebhookController controller;

    private UUID orderId;
    private UUID tableId;
    private UUID ownerId;
    private OrderEntity openOrder;
    private UserEntity ownerUser;

    @BeforeEach
    void setUp() {
        controller = new SepayWebhookController(sepayWebhookService);
        ReflectionTestUtils.setField(controller, "configuredApiKey", "test-sepay-secret-key");

        orderId = UUID.randomUUID();
        tableId = UUID.randomUUID();
        ownerId = UUID.randomUUID();

        openOrder = OrderEntity.builder()
                .id(orderId)
                .tableId(tableId)
                .orderCode("ORD-1797354750587")
                .status("OPEN")
                .totalAmount(5000L)
                .build();

        ownerUser = UserEntity.builder()
                .id(ownerId)
                .username("owner")
                .build();
    }

    @Test
    @DisplayName("Controller trả về 503 SERVICE_UNAVAILABLE khi chưa cấu hình SEPAY_WEBHOOK_API_KEY")
    void controller_UnconfiguredKey_Returns503() {
        ReflectionTestUtils.setField(controller, "configuredApiKey", "");

        ResponseEntity<Map<String, Object>> response =
                controller.handleSepayWebhook("Apikey anything", null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).containsEntry("success", false);
    }

    @Test
    @DisplayName("Controller trả về 401 UNAUTHORIZED khi thiếu hoặc sai API Key")
    void controller_InvalidApiKey_Returns401() {
        ResponseEntity<Map<String, Object>> missingHeader =
                controller.handleSepayWebhook(null, null);
        ResponseEntity<Map<String, Object>> wrongKey =
                controller.handleSepayWebhook("Apikey wrong-key", null);

        assertThat(missingHeader.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(wrongKey.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Webhook giao dịch tiền vào khớp mã ORD-... và đủ tiền sẽ tự động chốt đơn VietQR")
    void handleWebhook_ValidIncomingTransfer_SettlesOrder() {
        SepayWebhookPayload payload = new SepayWebhookPayload(
                92704L, "MBBank", "2026-12-16 00:15:00", "0947755782",
                null, "BAN02 ORD-1797354750587", "in", 5000L,
                100000L, null, "MBVCB.123456", null
        );

        when(orderRepository.findByOrderCodeIgnoreCase("ORD-1797354750587"))
                .thenReturn(Optional.of(openOrder));
        when(billingService.getPosVietQrPreview(orderId, 0L))
                .thenReturn(mockPreview(5000L));
        when(userRepository.findByUsernameAndDeletedAtIsNull("owner"))
                .thenReturn(Optional.of(ownerUser));
        when(billingService.settleOrderFromBankWebhook(
                eq(orderId), eq(ownerId), eq("sepay-92704"), eq("MBVCB.123456")
        )).thenReturn(mockSettledResponse(5000L));

        ResponseEntity<Map<String, Object>> response =
                controller.handleSepayWebhook("Apikey test-sepay-secret-key", payload);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody())
                .containsEntry("success", true)
                .containsEntry("status", "SETTLED")
                .containsEntry("orderCode", "ORD-1797354750587")
                .containsEntry("billCode", "BILL-TEST-001");
        verify(billingService, times(1)).settleOrderFromBankWebhook(
                eq(orderId), eq(ownerId), eq("sepay-92704"), eq("MBVCB.123456")
        );
    }

    @Test
    @DisplayName("Webhook vẫn nhận diện được mã đơn khi ngân hàng bỏ dấu gạch ngang (ORD1797354750587)")
    void handleWebhook_HyphenStrippedOrderCode_SettlesOrder() {
        SepayWebhookPayload payload = new SepayWebhookPayload(
                92705L, "MBBank", "2026-12-16 00:16:00", "0947755782",
                null, "BAN02 ORD1797354750587", "in", 5000L,
                105000L, null, "MBVCB.654321", null
        );

        when(orderRepository.findByOrderCodeIgnoreCase("ORD-1797354750587"))
                .thenReturn(Optional.of(openOrder));
        when(billingService.getPosVietQrPreview(orderId, 0L))
                .thenReturn(mockPreview(5000L));
        when(userRepository.findByUsernameAndDeletedAtIsNull("owner"))
                .thenReturn(Optional.of(ownerUser));
        when(billingService.settleOrderFromBankWebhook(
                eq(orderId), eq(ownerId), eq("sepay-92705"), eq("MBVCB.654321")
        )).thenReturn(mockSettledResponse(5000L));

        Map<String, Object> result = sepayWebhookService.processWebhook(payload);

        assertThat(result).containsEntry("status", "SETTLED");
        verify(billingService, times(1)).settleOrderFromBankWebhook(
                eq(orderId), eq(ownerId), eq("sepay-92705"), eq("MBVCB.654321")
        );
    }

    @Test
    @DisplayName("Webhook bỏ qua giao dịch tiền ra (transferType = out)")
    void handleWebhook_OutgoingTransfer_Ignored() {
        SepayWebhookPayload payload = new SepayWebhookPayload(
                92706L, "MBBank", "2026-12-16 00:17:00", "0947755782",
                null, "BAN02 ORD-1797354750587", "out", 5000L,
                95000L, null, "MBVCB.OUT", null
        );

        Map<String, Object> result = sepayWebhookService.processWebhook(payload);

        assertThat(result).containsEntry("status", "IGNORED_NON_INCOMING");
        verify(billingService, never()).settleOrderFromBankWebhook(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Webhook không chốt đơn nếu khách chuyển thiếu tiền")
    void handleWebhook_Underpaid_Ignored() {
        SepayWebhookPayload payload = new SepayWebhookPayload(
                92707L, "MBBank", "2026-12-16 00:18:00", "0947755782",
                null, "BAN02 ORD-1797354750587", "in", 3000L,
                103000L, null, "MBVCB.LOW", null
        );

        when(orderRepository.findByOrderCodeIgnoreCase("ORD-1797354750587"))
                .thenReturn(Optional.of(openOrder));
        when(billingService.getPosVietQrPreview(orderId, 0L))
                .thenReturn(mockPreview(5000L));

        Map<String, Object> result = sepayWebhookService.processWebhook(payload);

        assertThat(result)
                .containsEntry("status", "IGNORED_UNDERPAID")
                .containsEntry("requiredAmount", 5000L)
                .containsEntry("receivedAmount", 3000L);
        verify(billingService, never()).settleOrderFromBankWebhook(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Webhook bỏ qua an toàn nếu đơn hàng đã thanh toán hoàn tất trước đó")
    void handleWebhook_AlreadyPaidOrder_Ignored() {
        openOrder.setStatus("COMPLETED");
        SepayWebhookPayload payload = new SepayWebhookPayload(
                92708L, "MBBank", "2026-12-16 00:19:00", "0947755782",
                null, "BAN02 ORD-1797354750587", "in", 5000L,
                108000L, null, "MBVCB.DUP", null
        );

        when(orderRepository.findByOrderCodeIgnoreCase("ORD-1797354750587"))
                .thenReturn(Optional.of(openOrder));

        Map<String, Object> result = sepayWebhookService.processWebhook(payload);

        assertThat(result).containsEntry("status", "ALREADY_PAID");
        verify(billingService, never()).settleOrderFromBankWebhook(any(), any(), any(), any());
    }

    private PosVietQrPreviewResponse mockPreview(long finalAmount) {
        return new PosVietQrPreviewResponse(
                orderId, "ORD-1797354750587", tableId, "Bàn 02",
                finalAmount, 0L, 0L, 0L, 0L, finalAmount,
                "https://img.vietqr.io/image/MB-0947755782-compact2.png",
                "MB", "0947755782", "RESTAURANT OS", "BAN02 ORD-1797354750587"
        );
    }

    private SettleOrderResponse mockSettledResponse(long finalAmount) {
        return new SettleOrderResponse(
                UUID.randomUUID(), "BILL-TEST-001", UUID.randomUUID(),
                orderId, "ORD-1797354750587", tableId, "Bàn 02",
                "CLEANING", "VIETQR", finalAmount, 0L, 0L, 0L,
                finalAmount, finalAmount, 0L, Instant.now(), "Đã thanh toán"
        );
    }
}
