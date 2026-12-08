package com.restaurantos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.dto.PurchaseOrderDtos;
import com.restaurantos.dto.admin.AdminAiHubDtos;
import com.restaurantos.dto.admin.AdminBranchDeviceDtos;
import com.restaurantos.entity.AutoPoRunEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.OrderEntity;
import com.restaurantos.entity.OrderItemEntity;
import com.restaurantos.entity.PosDeviceEntity;
import com.restaurantos.entity.RestaurantBranchEntity;
import com.restaurantos.entity.ReviewEntity;
import com.restaurantos.entity.SupplierEntity;
import com.restaurantos.repository.AdminAuditLogRepository;
import com.restaurantos.repository.AutoPoRunRepository;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.PosDeviceRepository;
import com.restaurantos.repository.RestaurantBranchRepository;
import com.restaurantos.repository.ReviewRepository;
import com.restaurantos.repository.SupplierRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminPhase4ServiceTest {

    @Mock private InventoryItemRepository inventoryItemRepository;
    @Mock private SupplierRepository supplierRepository;
    @Mock private DishRecipeRepository dishRecipeRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private PurchaseOrderService purchaseOrderService;
    @Mock private ReviewRepository reviewRepository;
    @Mock private AutoPoRunRepository autoPoRunRepository;

    @Mock private RestaurantBranchRepository branchRepository;
    @Mock private PosDeviceRepository deviceRepository;
    @Mock private AdminAuditLogRepository auditLogRepository;

    private AdminAiHubService newAiHubService() {
        return new AdminAiHubService(
                inventoryItemRepository, supplierRepository, dishRecipeRepository,
                orderRepository, orderItemRepository, purchaseOrderService,
                reviewRepository, autoPoRunRepository, new ObjectMapper());
    }

    @Test
    void sentimentClassifier_respectsWordBoundariesNegationsAndSevereKeywords() {
        AdminAiHubService service = newAiHubService();

        // Word-boundary check: "Tôi rất hài lòng" must NOT match severe keyword "ôi"
        assertThat(service.isSevereReview(5, "Tôi rất hài lòng, môi trường sạch sẽ")).isFalse();
        assertThat(service.classifySentiment(5, "Tôi rất hài lòng, môi trường sạch sẽ")).isEqualTo("POSITIVE");

        // Negation handling: "không ngon" must be NEGATIVE (never POSITIVE)
        assertThat(service.classifySentiment(3, "Món ăn không ngon, phục vụ bình thường")).isEqualTo("NEGATIVE");

        // Real severe keyword triggers Red Alert & NEGATIVE
        assertThat(service.isSevereReview(3, "Phát hiện có dị vật trong tô phở")).isTrue();
        assertThat(service.classifySentiment(3, "Phát hiện có dị vật trong tô phở")).isEqualTo("NEGATIVE");
        assertThat(service.isSevereReview(4, "Thịt có mùi ôi thiu")).isTrue();

        List<String> topics = service.extractTopics("Món ăn hơi mặn, nhân viên phục vụ chậm nhưng quán sạch sẽ");
        assertThat(topics).contains("Chất lượng món ăn", "Tốc độ phục vụ", "Vệ sinh an toàn", "Thái độ nhân viên");
    }

    @Test
    void sentimentDashboard_isStrictlyReadOnlyAndPaginated() {
        ReviewEntity r1 = ReviewEntity.builder()
                .id(UUID.randomUUID()).ratingStars(5).comment("Tôi rất thích món phở")
                .createdAt(Instant.now()).build();
        ReviewEntity r2 = ReviewEntity.builder()
                .id(UUID.randomUUID()).ratingStars(1).comment("Đồ ăn nguội")
                .createdAt(Instant.now()).build();
        when(reviewRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(r1, r2));

        AdminAiHubDtos.SentimentDashboardResponse res = newAiHubService().getSentimentDashboard(0, 1);
        assertThat(res.totalReviews()).isEqualTo(2);
        assertThat(res.reviews()).hasSize(1);
        assertThat(res.positiveCount()).isEqualTo(1);
        assertThat(res.negativeCount()).isEqualTo(1);
        // MF5: GET must NEVER call save()
        verify(reviewRepository, never()).save(any());
    }

    @Test
    void demandForecast_excludesDeadStockAndUnassignedSuppliersAndRespectsPortionRecipes() {
        UUID orderId = UUID.randomUUID();
        UUID dishId = UUID.randomUUID();
        UUID portionM = UUID.randomUUID();
        UUID portionL = UUID.randomUUID();
        UUID beefId = UUID.randomUUID();
        UUID deadStockId = UUID.randomUUID();
        UUID noSupId = UUID.randomUUID();
        UUID supId = UUID.randomUUID();

        OrderEntity order = OrderEntity.builder().id(orderId).status("COMPLETED").build();
        OrderItemEntity soldM = OrderItemEntity.builder()
                .id(UUID.randomUUID()).orderId(orderId).dishId(dishId).portionId(portionM)
                .quantity(30).status("SERVED").build();

        // 2 portions: Size M uses 0.2kg beef, Size L uses 0.5kg beef -> only Size M should count (30 * 0.2 = 6kg)
        DishRecipeEntity recipeM = DishRecipeEntity.builder()
                .id(UUID.randomUUID()).dishId(dishId).portionId(portionM).inventoryItemId(beefId)
                .quantityRequired(new BigDecimal("0.200")).wastageRate(BigDecimal.ZERO).build();
        DishRecipeEntity recipeL = DishRecipeEntity.builder()
                .id(UUID.randomUUID()).dishId(dishId).portionId(portionL).inventoryItemId(beefId)
                .quantityRequired(new BigDecimal("0.500")).wastageRate(BigDecimal.ZERO).build();
        DishRecipeEntity recipeNoSup = DishRecipeEntity.builder()
                .id(UUID.randomUUID()).dishId(dishId).portionId(portionM).inventoryItemId(noSupId)
                .quantityRequired(new BigDecimal("0.100")).wastageRate(BigDecimal.ZERO).build();

        SupplierEntity supplier = SupplierEntity.builder().id(supId).name("NCC Thịt Bò").build();
        InventoryItemEntity beef = InventoryItemEntity.builder()
                .id(beefId).name("Thịt bò").unit("kg").preferredSupplierId(supId)
                .currentStock(new BigDecimal("1.000")).minimumThreshold(new BigDecimal("2.000"))
                .costPerUnit(300_000L).build();
        InventoryItemEntity deadStock = InventoryItemEntity.builder()
                .id(deadStockId).name("Hàng không bán").unit("kg").preferredSupplierId(supId)
                .currentStock(BigDecimal.ZERO).minimumThreshold(new BigDecimal("5.000"))
                .costPerUnit(200_000L).build();
        InventoryItemEntity noSupItem = InventoryItemEntity.builder()
                .id(noSupId).name("Gia vị chưa gán NCC").unit("kg").preferredSupplierId(null)
                .currentStock(BigDecimal.ZERO).minimumThreshold(new BigDecimal("1.000"))
                .costPerUnit(50_000L).build();

        when(orderRepository.findByCreatedAtBetweenOrderByCreatedAtDesc(any(), any())).thenReturn(List.of(order));
        when(orderItemRepository.findByOrderIdIn(any())).thenReturn(List.of(soldM));
        when(dishRecipeRepository.findAll()).thenReturn(List.of(recipeM, recipeL, recipeNoSup));
        when(inventoryItemRepository.findAll()).thenReturn(List.of(beef, deadStock, noSupItem));
        when(supplierRepository.findAll()).thenReturn(List.of(supplier));

        AdminAiHubDtos.DemandForecastResponse fc = newAiHubService().getDemandForecast("normal");

        var beefRow = fc.items().stream().filter(i -> i.inventoryItemId().equals(beefId)).findFirst().orElseThrow();
        // 6kg / 30 * 7 = 1.400 kg projected7d; target = 1.4 + 2.0 = 3.4; reorder = 3.4 - 1.0 = 2.400 kg
        assertThat(beefRow.projected7DayDemand()).isEqualByComparingTo("1.400");
        assertThat(beefRow.recommendedReorderQty()).isEqualByComparingTo("2.400");

        // MF8: deadStock has 0 sales in 30d -> reorderQty MUST be 0
        var deadRow = fc.items().stream().filter(i -> i.inventoryItemId().equals(deadStockId)).findFirst().orElseThrow();
        assertThat(deadRow.recommendedReorderQty()).isEqualByComparingTo("0.000");

        // MF3: noSupItem MUST NOT fallback to supplier "NCC Thịt Bò"
        var noSupRow = fc.items().stream().filter(i -> i.inventoryItemId().equals(noSupId)).findFirst().orElseThrow();
        assertThat(noSupRow.preferredSupplierId()).isNull();
        assertThat(noSupRow.supplierName()).isEqualTo("Chưa gán NCC");
        assertThat(fc.unassignedSupplierCount()).isEqualTo(1);
    }

    @Test
    void generateAutoPurchaseOrders_requiresIdempotencyKeyAndReplaysWithoutDuplicateCreation() {
        AdminAiHubService service = newAiHubService();

        // Missing idempotencyKey -> 400
        assertThatThrownBy(() -> service.generateAutoPurchaseOrders("normal", " ", null, UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        // Replay existing key -> returns saved response without calling createPurchaseOrder
        when(autoPoRunRepository.findByIdempotencyKey("po-key-1")).thenReturn(Optional.of(
                AutoPoRunEntity.builder()
                        .id(UUID.randomUUID()).idempotencyKey("po-key-1").factor("normal")
                        .createdPoCount(1).totalAmountVnd(720_000L)
                        .responseJson("{\"createdPoCount\":1,\"totalAmountVnd\":720000,\"purchaseOrders\":[]}")
                        .createdAt(Instant.now()).build()));

        AdminAiHubDtos.AutoPoGenerationResponse replay =
                service.generateAutoPurchaseOrders("normal", "po-key-1", null, UUID.randomUUID());
        assertThat(replay.createdPoCount()).isEqualTo(1);
        assertThat(replay.totalAmountVnd()).isEqualTo(720_000L);
        verify(purchaseOrderService, never()).createPurchaseOrder(any());
    }

    @Test
    void branchDevice_encryptsWifiRejectsDuplicateCodeAndPerformsRealTcpProbe() {
        AdminBranchDeviceService unreachableService = new AdminBranchDeviceService(
                branchRepository, deviceRepository, auditLogRepository) {
            @Override
            protected int probeTcpDevice(String ipAddress, int port) throws IOException {
                throw new IOException("Connection refused");
            }
        };

        // MF6: duplicate branchCode -> 409
        when(branchRepository.findByBranchCodeIgnoreCase("BR-01"))
                .thenReturn(Optional.of(RestaurantBranchEntity.builder().id(UUID.randomUUID()).branchCode("BR-01").build()));
        assertThatThrownBy(() -> unreachableService.createBranch(
                new AdminBranchDeviceDtos.UpsertBranchRequest(
                        "BR-01", "CN1", null, "Addr", "0909", null, "MB", "123", "OWNER",
                        null, null, "Wifi1", "SecretPass123", null, null, 50, 30, true),
                UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        // MF7: wifi password is encrypted before persistence (never stored plaintext)
        when(branchRepository.findByBranchCodeIgnoreCase("BR-02")).thenReturn(Optional.empty());
        when(branchRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        unreachableService.createBranch(
                new AdminBranchDeviceDtos.UpsertBranchRequest(
                        "BR-02", "CN2", null, "Addr", "0909", null, "MB", "123", "OWNER",
                        null, null, "Wifi2", "MySecretWifi!", null, null, 50, 30, true),
                UUID.randomUUID());
        ArgumentCaptor<RestaurantBranchEntity> branchCaptor = ArgumentCaptor.forClass(RestaurantBranchEntity.class);
        verify(branchRepository).save(branchCaptor.capture());
        assertThat(branchCaptor.getValue().getWifiPassword()).startsWith("ENC:");
        assertThat(branchCaptor.getValue().getWifiPassword()).doesNotContain("MySecretWifi!");

        // MF1: new device starts UNKNOWN with null ping; failed TCP probe marks OFFLINE & throws 502
        when(deviceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        AdminBranchDeviceDtos.DeviceResponse created = unreachableService.createDevice(
                new AdminBranchDeviceDtos.CreateDeviceRequest(null, "Printer 1", "CASHIER_PRINTER", "Epson", "192.168.1.99", 9100));
        assertThat(created.status()).isEqualTo("UNKNOWN");
        assertThat(created.lastPingMs()).isNull();

        PosDeviceEntity stored = PosDeviceEntity.builder()
                .id(created.id()).name("Printer 1").deviceType("CASHIER_PRINTER")
                .ipAddress("192.168.1.99").port(9100).status("UNKNOWN").build();
        when(deviceRepository.findById(created.id())).thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> unreachableService.testPrintDevice(created.id()))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(stored.getStatus()).isEqualTo("OFFLINE");
    }
}
