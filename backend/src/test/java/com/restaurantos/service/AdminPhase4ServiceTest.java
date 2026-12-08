package com.restaurantos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.OrderItemRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.ReviewRepository;
import com.restaurantos.repository.SupplierRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class AdminPhase4ServiceTest {

    @Mock private InventoryItemRepository inventoryItemRepository;
    @Mock private SupplierRepository supplierRepository;
    @Mock private DishRecipeRepository dishRecipeRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private PurchaseOrderService purchaseOrderService;
    @Mock private ReviewRepository reviewRepository;

    @Test
    void sentimentClassifier_triggersRedAlertOnSevereKeywordsAndExtractsTopics() {
        AdminAiHubService service = new AdminAiHubService(
                inventoryItemRepository, supplierRepository, dishRecipeRepository,
                orderRepository, orderItemRepository, purchaseOrderService,
                reviewRepository, new ObjectMapper());

        assertThat(service.isSevereReview(3, "Phát hiện có dị vật trong tô phở")).isTrue();
        assertThat(service.classifySentiment(3, "Phát hiện có dị vật trong tô phở")).isEqualTo("NEGATIVE");
        List<String> topics = service.extractTopics("Món ăn hơi mặn, nhân viên phục vụ chậm nhưng quán sạch sẽ");
        assertThat(topics).contains("Chất lượng món ăn", "Tốc độ phục vụ", "Vệ sinh an toàn", "Thái độ nhân viên");
    }
}
