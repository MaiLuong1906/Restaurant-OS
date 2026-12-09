package com.restaurantos.service;

import com.restaurantos.exception.BusinessException;
import com.restaurantos.config.VietQrProperties;
import com.restaurantos.dto.BillingDtos.PosVietQrPreviewResponse;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.entity.TableReservationEntity;
import com.restaurantos.repository.BillRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.PaymentRepository;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.repository.TableReservationRepository;
import com.restaurantos.security.CustomerTableAuthService;
import com.restaurantos.security.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PosBillingVietQrTest {

    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private TableRepository tableRepository;
    @Mock private TableReservationRepository tableReservationRepository;
    @Mock private BillRepository billRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private CustomerTableAuthService customerTableAuthService;
    @Mock private JwtTokenProvider jwtTokenProvider;
    @Mock private VietQrProperties vietQrProperties;
    @Mock private ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    @Mock private ObjectProvider<TableSessionService> tableSessionServiceProvider;

    @InjectMocks
    private BillingService billingService;

    @Test
    void getPosVietQrPreview_shouldBuildDynamicUrlWithDiscount() {
        UUID orderId = UUID.randomUUID();
        UUID tableId = UUID.randomUUID();

        OrderEntity order = new OrderEntity();
        order.setId(orderId);
        order.setTableId(tableId);
        order.setOrderCode("ORD-1001");
        order.setTotalAmount(200_000L);

        OrderItemEntity item = new OrderItemEntity();
        item.setQuantity(2);
        item.setUnitPrice(100_000L);
        item.setStatus("SERVED");

        TableEntity table = new TableEntity();
        table.setId(tableId);
        table.setTableNumber("Bàn 05");

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
        when(vietQrProperties.getBankId()).thenReturn("MB");
        when(vietQrProperties.getAccountNo()).thenReturn("0123456789");
        when(vietQrProperties.getAccountName()).thenReturn("PHO CO RESTAURANT");

        PosVietQrPreviewResponse res = billingService.getPosVietQrPreview(orderId, 20_000L);

        assertThat(res.subtotal()).isEqualTo(200_000L);
        assertThat(res.discountAmount()).isEqualTo(20_000L);
        assertThat(res.finalAmount()).isEqualTo(180_000L);
        assertThat(res.bankId()).isEqualTo("MB");
        assertThat(res.accountNo()).isEqualTo("0123456789");
        assertThat(res.vietQrUrl())
                .startsWith("https://img.vietqr.io/image/MB-0123456789-compact2.png?amount=180000");
    }

    @Test
    void getPosVietQrPreview_shouldRejectDiscountExceedingSubtotal() {
        UUID orderId = UUID.randomUUID();
        UUID tableId = UUID.randomUUID();

        OrderEntity order = new OrderEntity();
        order.setId(orderId);
        order.setTableId(tableId);
        order.setTotalAmount(100_000L);

        TableEntity table = new TableEntity();
        table.setId(tableId);
        table.setTableNumber("Bàn 01");

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));

        assertThatThrownBy(() -> billingService.getPosVietQrPreview(orderId, 150_000L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void getPosVietQrPreview_shouldDeductDepositAndComputeRefundWhenBillSmallerThanDeposit() {
        UUID orderId = UUID.randomUUID();
        UUID tableId = UUID.randomUUID();

        OrderEntity order = new OrderEntity();
        order.setId(orderId);
        order.setTableId(tableId);
        order.setOrderCode("ORD-1002");
        order.setTotalAmount(105_000L);

        TableEntity table = new TableEntity();
        table.setId(tableId);
        table.setTableNumber("Bàn 1");

        TableReservationEntity reservation = new TableReservationEntity();
        reservation.setDepositAmount(200_000L);

        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));
        when(tableReservationRepository.findActiveSeatedWithDepositByTableId(tableId))
                .thenReturn(List.of(reservation));
        when(vietQrProperties.getBankId()).thenReturn("MB");
        when(vietQrProperties.getAccountNo()).thenReturn("0123456789");
        when(vietQrProperties.getAccountName()).thenReturn("PHO CO RESTAURANT");

        PosVietQrPreviewResponse res = billingService.getPosVietQrPreview(orderId, 0L);

        assertThat(res.subtotal()).isEqualTo(105_000L);
        assertThat(res.depositAmount()).isEqualTo(200_000L);
        assertThat(res.depositApplied()).isEqualTo(105_000L);
        assertThat(res.depositRefund()).isEqualTo(95_000L);
        assertThat(res.finalAmount()).isEqualTo(0L);
        assertThat(res.vietQrUrl()).isNull();
    }

    @Test
    void getPosVietQrPreview_shouldThrow404WhenOrderMissing() {
        UUID orderId = UUID.randomUUID();
        when(orderRepository.findById(orderId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> billingService.getPosVietQrPreview(orderId, 0L))
                .isInstanceOf(ResponseStatusException.class);
    }
}
