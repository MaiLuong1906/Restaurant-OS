package com.restaurantos.service;

import com.restaurantos.dto.CreatePrepBatchRequest;
import com.restaurantos.dto.CreateStockCountRequest;
import com.restaurantos.dto.CreateWastageRequest;
import com.restaurantos.dto.PrepBatchDto;
import com.restaurantos.dto.StockCountSessionDto;
import com.restaurantos.dto.StockItemWithStatusDto;
import com.restaurantos.dto.WasteLogDto;
import com.restaurantos.entity.DishEntity;
import com.restaurantos.entity.DishPortionEntity;
import com.restaurantos.entity.DishRecipeEntity;
import com.restaurantos.entity.InventoryItemEntity;
import com.restaurantos.entity.InventoryTransactionEntity;
import com.restaurantos.entity.KitchenWastageEntity;
import com.restaurantos.entity.PrepBatchEntity;
import com.restaurantos.entity.StockAuditSessionEntity;
import com.restaurantos.entity.UserEntity;
import com.restaurantos.repository.DishPortionRepository;
import com.restaurantos.repository.DishRecipeRepository;
import com.restaurantos.repository.DishRepository;
import com.restaurantos.repository.InventoryItemRepository;
import com.restaurantos.repository.InventoryTransactionRepository;
import com.restaurantos.repository.KitchenWastageRepository;
import com.restaurantos.repository.PrepBatchRepository;
import com.restaurantos.repository.StockAuditItemRepository;
import com.restaurantos.repository.StockAuditSessionRepository;
import com.restaurantos.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KdsStockServiceTest {

    @Mock
    private DishRepository dishRepository;

    @Mock
    private DishPortionRepository dishPortionRepository;

    @Mock
    private DishRecipeRepository dishRecipeRepository;

    @Mock
    private InventoryItemRepository inventoryItemRepository;

    @Mock
    private InventoryTransactionRepository inventoryTransactionRepository;

    @Mock
    private PrepBatchRepository prepBatchRepository;

    @Mock
    private StockAuditSessionRepository stockAuditSessionRepository;

    @Mock
    private StockAuditItemRepository stockAuditItemRepository;

    @Mock
    private KitchenWastageRepository kitchenWastageRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private KdsStockService kdsStockService;

    private UUID currentUserId;

    @BeforeEach
    void setUpAuth() {
        currentUserId = UUID.randomUUID();
        UserEntity chef = UserEntity.builder().id(currentUserId).username("chef1").build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(chef, null, List.of()));
    }

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Case 6: listStock trả đúng số lượng và trạng thái đủ / sắp hết / hết")
    void listStock_returnsStatusesCorrectly() {
        UUID d1 = UUID.randomUUID();
        UUID d2 = UUID.randomUUID();
        UUID d3 = UUID.randomUUID();

        DishEntity dish1 = DishEntity.builder().id(d1).name("Phở Bò").isAvailable(true).build();
        DishEntity dish2 = DishEntity.builder().id(d2).name("Bún Chả").isAvailable(true).build();
        DishEntity dish3 = DishEntity.builder().id(d3).name("Cơm Tấm").isAvailable(true).build();

        DishPortionEntity p1 = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(d1).isDefault(true)
                .availablePortions(10).lowStockThreshold(3).build();
        DishPortionEntity p2 = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(d2).isDefault(true)
                .availablePortions(2).lowStockThreshold(3).build();
        DishPortionEntity p3 = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(d3).isDefault(true)
                .availablePortions(0).lowStockThreshold(3).build();

        when(dishRepository.findAll()).thenReturn(List.of(dish1, dish2, dish3));
        when(dishPortionRepository.findAll()).thenReturn(List.of(p1, p2, p3));

        List<StockItemWithStatusDto> result = kdsStockService.listStock();

        assertThat(result).hasSize(3);
        assertThat(result.get(0).getStatus()).isEqualTo("đủ");
        assertThat(result.get(1).getStatus()).isEqualTo("sắp hết");
        assertThat(result.get(2).getStatus()).isEqualTo("hết");
        assertThat(result.get(2).getAutoOut()).isTrue();
    }

    @Test
    @DisplayName("Case 6: getStockById trả về empty khi ID không tồn tại")
    void getStockById_notFound_returnsEmpty() {
        UUID missingId = UUID.randomUUID();
        when(dishRepository.findById(missingId)).thenReturn(Optional.empty());

        Optional<StockItemWithStatusDto> result = kdsStockService.getStockById(missingId);

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("Case 7: createPrepBatch đủ nguyên liệu -> trừ kho, tăng portion, idempotent không trừ 2 lần")
    void createPrepBatch_sufficientStock_updatesAndIsIdempotent() {
        UUID dishId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder().id(dishId).name("Phở Bò").isAvailable(true).build();
        DishPortionEntity portion = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(dishId).isDefault(true)
                .availablePortions(5).build();
        DishRecipeEntity recipe = DishRecipeEntity.builder().id(UUID.randomUUID()).dishId(dishId).inventoryItemId(invId)
                .quantityRequired(new BigDecimal("0.200")).build();
        InventoryItemEntity inv = InventoryItemEntity.builder().id(invId).name("Thịt bò").unit("kg")
                .currentStock(new BigDecimal("5.000")).build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findDefaultByDishIdForUpdate(dishId)).thenReturn(Optional.of(portion));
        when(dishRecipeRepository.findByDishId(dishId)).thenReturn(List.of(recipe));
        when(inventoryItemRepository.findByIdForUpdate(invId)).thenReturn(Optional.of(inv));

        CreatePrepBatchRequest req = new CreatePrepBatchRequest(dishId, 10);
        when(prepBatchRepository.findByIdempotencyKey("idem-prep-1")).thenReturn(Optional.empty());
        PrepBatchDto res1 = kdsStockService.createPrepBatch(req, "idem-prep-1");
        when(prepBatchRepository.findByIdempotencyKey("idem-prep-1")).thenReturn(Optional.of(
                PrepBatchEntity.builder().id(res1.getId()).batchCode("PREP-1").preppedAt(res1.getCreatedAt()).build()));
        PrepBatchDto res2 = kdsStockService.createPrepBatch(req, "idem-prep-1");

        assertThat(res1.getDishName()).isEqualTo("Phở Bò");
        assertThat(res1.getPortions()).isEqualTo(10);
        assertThat(res2.getId()).isEqualTo(res1.getId());
        assertThat(res2.getDishName()).isEqualTo("Phở Bò");
        assertThat(inv.getCurrentStock()).isEqualByComparingTo("3.000");
        assertThat(portion.getAvailablePortions()).isEqualTo(15);
        verify(prepBatchRepository, times(1)).save(any());

        when(dishRepository.findAll()).thenReturn(List.of(dish));
        when(prepBatchRepository.findByPreppedAtGreaterThanEqualOrderByPreppedAtDesc(any())).thenReturn(List.of(
                PrepBatchEntity.builder().id(res1.getId()).dishId(dishId).portions(10).batchCode("PREP-1").preppedAt(res1.getCreatedAt()).build()
        ));
        List<PrepBatchDto> listed = kdsStockService.listPrepBatches();
        assertThat(listed).hasSize(1);
        assertThat(listed.get(0).getDishId()).isEqualTo(dishId);
        assertThat(listed.get(0).getDishName()).isEqualTo("Phở Bò");
        assertThat(listed.get(0).getPortions()).isEqualTo(10);
    }

    @Test
    @DisplayName("Case 7: createPrepBatch thiếu nguyên liệu -> ném 400, không trừ kho")
    void createPrepBatch_insufficientStock_throws400AndDoesNotDeduct() {
        UUID dishId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder().id(dishId).name("Phở Bò").isAvailable(true).build();
        DishPortionEntity portion = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(dishId).isDefault(true)
                .availablePortions(5).build();
        DishRecipeEntity recipe = DishRecipeEntity.builder().id(UUID.randomUUID()).dishId(dishId).inventoryItemId(invId)
                .quantityRequired(new BigDecimal("1.000")).build();
        InventoryItemEntity inv = InventoryItemEntity.builder().id(invId).name("Thịt bò").unit("kg")
                .currentStock(new BigDecimal("2.000")).build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findDefaultByDishIdForUpdate(dishId)).thenReturn(Optional.of(portion));
        when(dishRecipeRepository.findByDishId(dishId)).thenReturn(List.of(recipe));
        when(inventoryItemRepository.findByIdForUpdate(invId)).thenReturn(Optional.of(inv));

        CreatePrepBatchRequest req = new CreatePrepBatchRequest(dishId, 5);
        assertThatThrownBy(() -> kdsStockService.createPrepBatch(req, "idem-prep-fail"))
                .isInstanceOf(ResponseStatusException.class);

        verify(inventoryItemRepository, never()).saveAll(any());
        verify(prepBatchRepository, never()).save(any());
    }

    @Test
    @DisplayName("Case 8: createStockCount khớp sổ -> chốt được; lệch có lý do -> chốt được & xem lại được")
    void createStockCount_validMatchedAndVarianceWithReason_succeeds() {
        UUID d1 = UUID.randomUUID();
        DishPortionEntity p1 = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(d1).isDefault(true)
                .availablePortions(10).build();
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(d1)).thenReturn(Optional.of(p1));

        // Khớp sổ
        CreateStockCountRequest matchedReq = new CreateStockCountRequest(
                List.of(new CreateStockCountRequest.StockCountItemInput(d1, 10, null)),
                "CHEF");
        StockCountSessionDto matchedSession = kdsStockService.createStockCount(matchedReq);
        assertThat(matchedSession.getItems()).hasSize(1);
        assertThat(matchedSession.getItems().get(0).getVariance()).isEqualTo(0);

        // Lệch có lý do hợp lệ
        CreateStockCountRequest varianceReq = new CreateStockCountRequest(
                List.of(new CreateStockCountRequest.StockCountItemInput(d1, 8, "Khách làm rơi 2 phần")),
                "CHEF");
        StockCountSessionDto varianceSession = kdsStockService.createStockCount(varianceReq);
        assertThat(varianceSession.getItems().get(0).getVariance()).isEqualTo(-2);
        assertThat(varianceSession.getItems().get(0).getReason()).isEqualTo("Khách làm rơi 2 phần");
        verify(stockAuditSessionRepository, times(2)).save(any());

        when(dishPortionRepository.findAll()).thenReturn(List.of(p1));
        when(stockAuditSessionRepository.findBySessionDateOrderByCreatedAtDesc(any())).thenReturn(List.of(
                com.restaurantos.entity.StockAuditSessionEntity.builder()
                        .id(varianceSession.getId())
                        .auditedBy(currentUserId)
                        .createdAt(varianceSession.getCountedAt())
                        .build()
        ));
        when(stockAuditItemRepository.findBySessionId(varianceSession.getId())).thenReturn(List.of(
                com.restaurantos.entity.StockAuditItemEntity.builder()
                        .id(UUID.randomUUID())
                        .sessionId(varianceSession.getId())
                        .portionId(p1.getId())
                        .theoreticalPortions(10)
                        .actualPortions(8)
                        .reason("Khách làm rơi 2 phần")
                        .build()
        ));
        when(userRepository.findAllById(any())).thenReturn(List.of(
                UserEntity.builder().id(currentUserId).fullName("Bếp trưởng An").employeeCode("NV-CHEF01").build()
        ));
        List<StockCountSessionDto> listed = kdsStockService.listStockCounts();
        assertThat(listed).hasSize(1);
        assertThat(listed.get(0).getCountedBy()).isEqualTo("Bếp trưởng An");
        assertThat(listed.get(0).getItems().get(0).getItemId()).isEqualTo(d1);
    }

    @Test
    @DisplayName("Case 8: createStockCount lệch không lý do hoặc lý do < 5 ký tự -> ném 400")
    void createStockCount_varianceWithoutReason_throws400() {
        UUID d1 = UUID.randomUUID();
        DishPortionEntity p1 = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(d1).isDefault(true)
                .availablePortions(10).build();
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(d1)).thenReturn(Optional.of(p1));

        CreateStockCountRequest badReq = new CreateStockCountRequest(
                List.of(new CreateStockCountRequest.StockCountItemInput(d1, 7, "Hư")),
                "CHEF");
        assertThatThrownBy(() -> kdsStockService.createStockCount(badReq))
                .isInstanceOf(ResponseStatusException.class);
        verify(stockAuditSessionRepository, never()).save(any());
    }

    @Test
    @DisplayName("Case 9: createWastage hợp lệ -> lưu và getTodayWastages tăng đúng")
    void createWastage_valid_savesAndUpdatesTodaySummary() {
        UUID dishId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder().id(dishId).name("Phở Bò").isAvailable(true).build();
        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishRecipeRepository.findByDishId(dishId)).thenReturn(List.of());
        when(kitchenWastageRepository.findByIdempotencyKey("idem-w-1")).thenReturn(Optional.empty());

        CreateWastageRequest req = new CreateWastageRequest(dishId, 2, "Nấu hỏng", null);
        WasteLogDto res = kdsStockService.createWastage(req, "idem-w-1");

        assertThat(res.getDishName()).isEqualTo("Phở Bò");
        assertThat(res.getQuantity()).isEqualTo(2);
        assertThat(res.getReason()).isEqualTo("Nấu hỏng");
        verify(kitchenWastageRepository, times(1)).save(any(KitchenWastageEntity.class));
    }

    @Test
    @DisplayName("Case 9: createWastage 'Lý do khác' thiếu note -> ném 400")
    void createWastage_otherReasonWithoutNote_throws400() {
        UUID dishId = UUID.randomUUID();
        CreateWastageRequest badReq = new CreateWastageRequest(dishId, 1, "Lý do khác", "Ngắn");

        assertThatThrownBy(() -> kdsStockService.createWastage(badReq, null))
                .isInstanceOf(ResponseStatusException.class);
        verify(kitchenWastageRepository, never()).save(any());
    }

    @Test
    @DisplayName("Fix 1: Không có user trong SecurityContext -> ném 401 UNAUTHORIZED")
    void createWastage_withoutAuthUser_throws401() {
        SecurityContextHolder.clearContext();
        UUID dishId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder().id(dishId).name("Phở Bò").isAvailable(true).build();
        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishRecipeRepository.findByDishId(dishId)).thenReturn(List.of());

        CreateWastageRequest req = new CreateWastageRequest(dishId, 1, "Nấu hỏng", null);
        assertThatThrownBy(() -> kdsStockService.createWastage(req, null))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("401");
    }

    @Test
    @DisplayName("Mục 2: createPrepBatch rawKg = 0 -> ném 400 và không lưu")
    void createPrepBatch_rawKgZero_throws400() {
        UUID dishId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder().id(dishId).name("Sườn Nướng").isAvailable(true).build();
        DishPortionEntity portion = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(dishId).isDefault(true)
                .availablePortions(5).build();
        DishRecipeEntity recipe = DishRecipeEntity.builder().id(UUID.randomUUID()).dishId(dishId).inventoryItemId(invId)
                .quantityRequired(new BigDecimal("0.300")).build();
        InventoryItemEntity inv = InventoryItemEntity.builder().id(invId).name("Sườn heo").unit("kg")
                .currentStock(new BigDecimal("10.000")).build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findDefaultByDishIdForUpdate(dishId)).thenReturn(Optional.of(portion));
        when(dishRecipeRepository.findByDishId(dishId)).thenReturn(List.of(recipe));
        when(inventoryItemRepository.findByIdForUpdate(invId)).thenReturn(Optional.of(inv));

        CreatePrepBatchRequest req = new CreatePrepBatchRequest(dishId, 10, BigDecimal.ZERO, null);
        assertThatThrownBy(() -> kdsStockService.createPrepBatch(req, null))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Khối lượng nguyên liệu thô (rawKg) phải lớn hơn 0");

        verify(inventoryItemRepository, never()).saveAll(any());
        verify(prepBatchRepository, never()).save(any());
    }

    @Test
    @DisplayName("Mục 2: createPrepBatch preppedKg âm -> ném 400 và không lưu")
    void createPrepBatch_negativePreppedKg_throws400() {
        UUID dishId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder().id(dishId).name("Sườn Nướng").isAvailable(true).build();
        DishPortionEntity portion = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(dishId).isDefault(true)
                .availablePortions(5).build();
        DishRecipeEntity recipe = DishRecipeEntity.builder().id(UUID.randomUUID()).dishId(dishId).inventoryItemId(invId)
                .quantityRequired(new BigDecimal("0.300")).build();
        InventoryItemEntity inv = InventoryItemEntity.builder().id(invId).name("Sườn heo").unit("kg")
                .currentStock(new BigDecimal("10.000")).build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findDefaultByDishIdForUpdate(dishId)).thenReturn(Optional.of(portion));
        when(dishRecipeRepository.findByDishId(dishId)).thenReturn(List.of(recipe));
        when(inventoryItemRepository.findByIdForUpdate(invId)).thenReturn(Optional.of(inv));

        CreatePrepBatchRequest req = new CreatePrepBatchRequest(dishId, 10, new BigDecimal("5.0"), new BigDecimal("-0.5"));
        assertThatThrownBy(() -> kdsStockService.createPrepBatch(req, null))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Khối lượng thành phẩm (preppedKg) không được âm");

        verify(inventoryItemRepository, never()).saveAll(any());
        verify(prepBatchRepository, never()).save(any());
    }

    @Test
    @DisplayName("Mục 2: createPrepBatch rawKg=2.0 + preppedKg=null với BOM primaryRequired=3.0 -> ném 400")
    void createPrepBatch_usableWeightGreaterThanRawWeight_throws400() {
        UUID dishId = UUID.randomUUID();
        UUID invId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder().id(dishId).name("Sườn Nướng").isAvailable(true).build();
        DishPortionEntity portion = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(dishId).isDefault(true)
                .availablePortions(5).build();
        DishRecipeEntity recipe = DishRecipeEntity.builder().id(UUID.randomUUID()).dishId(dishId).inventoryItemId(invId)
                .quantityRequired(new BigDecimal("0.300")).build();
        InventoryItemEntity inv = InventoryItemEntity.builder().id(invId).name("Sườn heo").unit("kg")
                .currentStock(new BigDecimal("10.000")).build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findDefaultByDishIdForUpdate(dishId)).thenReturn(Optional.of(portion));
        when(dishRecipeRepository.findByDishId(dishId)).thenReturn(List.of(recipe));
        when(inventoryItemRepository.findByIdForUpdate(invId)).thenReturn(Optional.of(inv));

        CreatePrepBatchRequest req = new CreatePrepBatchRequest(dishId, 10, new BigDecimal("2.0"), null);
        assertThatThrownBy(() -> kdsStockService.createPrepBatch(req, null))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Khối lượng thành phẩm không được lớn hơn khối lượng thô");

        verify(inventoryItemRepository, never()).saveAll(any());
        verify(prepBatchRepository, never()).save(any());
    }

    @Test
    @DisplayName("Mục 4: createWastage trừ availablePortions đúng theo số lượng hao hụt")
    void createWastage_deductsAvailablePortions() {
        UUID dishId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder().id(dishId).name("Phở Bò").isAvailable(true).build();
        DishPortionEntity portion = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(dishId).isDefault(true)
                .availablePortions(10).build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishRecipeRepository.findByDishId(dishId)).thenReturn(List.of());
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)).thenReturn(Optional.of(portion));

        CreateWastageRequest req = new CreateWastageRequest(dishId, 2, "Nấu hỏng", null);
        kdsStockService.createWastage(req, null);

        assertThat(portion.getAvailablePortions()).isEqualTo(8);
        verify(dishPortionRepository, times(1)).save(portion);
    }

    @Test
    @DisplayName("Mục 4: createWastage vượt số phần còn lại -> kẹp về 0, không âm")
    void createWastage_exceedingStock_clampsToZero() {
        UUID dishId = UUID.randomUUID();
        DishEntity dish = DishEntity.builder().id(dishId).name("Phở Bò").isAvailable(true).build();
        DishPortionEntity portion = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(dishId).isDefault(true)
                .availablePortions(2).build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishRecipeRepository.findByDishId(dishId)).thenReturn(List.of());
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)).thenReturn(Optional.of(portion));

        CreateWastageRequest req = new CreateWastageRequest(dishId, 5, "Rơi vỡ", null);
        kdsStockService.createWastage(req, null);

        assertThat(portion.getAvailablePortions()).isEqualTo(0);
        verify(dishPortionRepository, times(1)).save(portion);
        verify(inventoryTransactionRepository, never()).saveAll(any());
        verify(inventoryTransactionRepository, never()).save(any());
    }

    @Test
    @DisplayName("Ledger Part A: createPrepBatch Phở Bò 3 nguyên liệu -> ghi đúng 3 dòng SALE_BOM_OUT")
    void createPrepBatch_threeIngredientBom_recordsThreeSaleBomOutLedgerEntries() {
        UUID dishId = UUID.randomUUID();
        UUID beefId = UUID.randomUUID();
        UUID noodleId = UUID.randomUUID();
        UUID boneId = UUID.randomUUID();

        DishEntity dish = DishEntity.builder().id(dishId).name("Phở Bò Đặc Biệt").isAvailable(true).build();
        DishPortionEntity portion = DishPortionEntity.builder().id(UUID.randomUUID()).dishId(dishId).isDefault(true)
                .availablePortions(0).build();

        InventoryItemEntity beef = InventoryItemEntity.builder()
                .id(beefId).name("Thịt bò nạm").currentStock(new BigDecimal("20.000")).costPerUnit(280_000L).build();
        InventoryItemEntity noodle = InventoryItemEntity.builder()
                .id(noodleId).name("Bánh phở tươi").currentStock(new BigDecimal("10.000")).costPerUnit(25_000L).build();
        InventoryItemEntity bone = InventoryItemEntity.builder()
                .id(boneId).name("Xương bò").currentStock(new BigDecimal("15.000")).costPerUnit(90_000L).build();

        when(dishRepository.findById(dishId)).thenReturn(Optional.of(dish));
        when(dishPortionRepository.findDefaultByDishIdForUpdate(dishId)).thenReturn(Optional.of(portion));
        when(dishRecipeRepository.findByDishId(dishId)).thenReturn(List.of(
                DishRecipeEntity.builder().dishId(dishId).inventoryItemId(beefId).quantityRequired(new BigDecimal("0.150")).build(),
                DishRecipeEntity.builder().dishId(dishId).inventoryItemId(noodleId).quantityRequired(new BigDecimal("0.200")).build(),
                DishRecipeEntity.builder().dishId(dishId).inventoryItemId(boneId).quantityRequired(new BigDecimal("0.300")).build()));
        when(inventoryItemRepository.findByIdForUpdate(beefId)).thenReturn(Optional.of(beef));
        when(inventoryItemRepository.findByIdForUpdate(noodleId)).thenReturn(Optional.of(noodle));
        when(inventoryItemRepository.findByIdForUpdate(boneId)).thenReturn(Optional.of(bone));

        PrepBatchDto result = kdsStockService.createPrepBatch(new CreatePrepBatchRequest(dishId, 10, null, null), null);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<InventoryTransactionEntity>> ledgerCaptor = ArgumentCaptor.forClass(List.class);
        verify(inventoryTransactionRepository, times(1)).saveAll(ledgerCaptor.capture());

        List<InventoryTransactionEntity> saved = ledgerCaptor.getValue();
        assertThat(saved).hasSize(3);
        assertThat(saved).allSatisfy(tx -> {
            assertThat(tx.getTransactionType()).isEqualTo("SALE_BOM_OUT");
            assertThat(tx.getReferenceId()).isEqualTo(result.getId());
            assertThat(tx.getPerformedBy()).isEqualTo(currentUserId);
            assertThat(tx.getNotes()).contains("Phở Bò Đặc Biệt").contains("x10 suất");
            assertThat(tx.getIdempotencyKey()).isEqualTo("PREP-" + result.getId() + "-" + tx.getInventoryItemId());
        });

        java.util.Map<UUID, InventoryTransactionEntity> byInvId = saved.stream()
                .collect(java.util.stream.Collectors.toMap(
                        InventoryTransactionEntity::getInventoryItemId,
                        java.util.function.Function.identity()));

        InventoryTransactionEntity beefTx = byInvId.get(beefId);
        assertThat(beefTx.getQuantityChange()).isEqualByComparingTo("-1.500");
        assertThat(beefTx.getBalanceAfter()).isEqualByComparingTo("18.500");
        assertThat(beefTx.getCostPrice()).isEqualTo(280_000L);

        InventoryTransactionEntity noodleTx = byInvId.get(noodleId);
        assertThat(noodleTx.getQuantityChange()).isEqualByComparingTo("-2.000");
        assertThat(noodleTx.getBalanceAfter()).isEqualByComparingTo("8.000");
        assertThat(noodleTx.getCostPrice()).isEqualTo(25_000L);

        InventoryTransactionEntity boneTx = byInvId.get(boneId);
        assertThat(boneTx.getQuantityChange()).isEqualByComparingTo("-3.000");
        assertThat(boneTx.getBalanceAfter()).isEqualByComparingTo("12.000");
        assertThat(boneTx.getCostPrice()).isEqualTo(90_000L);
    }

    @Test
    @DisplayName("Ledger Part A: replay createPrepBatch cùng idempotencyKey -> không ghi thêm ledger")
    void createPrepBatch_replayIdempotencyKey_doesNotWriteLedger() {
        UUID dishId = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        when(prepBatchRepository.findByIdempotencyKey("prep-idem-1")).thenReturn(Optional.of(
                PrepBatchEntity.builder().id(batchId).dishId(dishId).portions(5).build()));
        when(dishRepository.findById(dishId)).thenReturn(Optional.of(
                DishEntity.builder().id(dishId).name("Phở Bò").build()));

        PrepBatchDto res = kdsStockService.createPrepBatch(
                new CreatePrepBatchRequest(dishId, 5, null, null), "prep-idem-1");

        assertThat(res.getId()).isEqualTo(batchId);
        verify(inventoryItemRepository, never()).findByIdForUpdate(any());
        verify(inventoryTransactionRepository, never()).saveAll(any());
        verify(inventoryTransactionRepository, never()).save(any());
    }

    @Test
    @DisplayName("Ledger Part A: món không có BOM hoặc thiếu tồn -> 400, không ghi ledger")
    void createPrepBatch_noBomOrInsufficientStock_writesNoLedger() {
        UUID dishId = UUID.randomUUID();
        when(dishRepository.findById(dishId)).thenReturn(Optional.of(
                DishEntity.builder().id(dishId).name("Món mới").build()));
        when(dishPortionRepository.findDefaultByDishIdForUpdate(dishId)).thenReturn(Optional.of(
                DishPortionEntity.builder().id(UUID.randomUUID()).dishId(dishId).isDefault(true).build()));
        when(dishRecipeRepository.findByDishId(dishId)).thenReturn(List.of());

        assertThatThrownBy(() -> kdsStockService.createPrepBatch(
                new CreatePrepBatchRequest(dishId, 2, null, null), null))
                .isInstanceOf(ResponseStatusException.class);
        verify(inventoryTransactionRepository, never()).saveAll(any());

        UUID invId = UUID.randomUUID();
        when(dishRecipeRepository.findByDishId(dishId)).thenReturn(List.of(
                DishRecipeEntity.builder().dishId(dishId).inventoryItemId(invId).quantityRequired(new BigDecimal("2.000")).build()));
        when(inventoryItemRepository.findByIdForUpdate(invId)).thenReturn(Optional.of(
                InventoryItemEntity.builder().id(invId).name("Thịt").currentStock(new BigDecimal("1.000")).build()));

        assertThatThrownBy(() -> kdsStockService.createPrepBatch(
                new CreatePrepBatchRequest(dishId, 2, null, null), null))
                .isInstanceOf(ResponseStatusException.class);
        verify(inventoryTransactionRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("Ledger Part A (UC23): createStockCount ghi shiftType = END_OF_DAY, không ghi ledger, listStockCounts vẫn trả session ADHOC cũ")
    void createStockCount_recordsEndOfDayAndNoLedger() {
        UUID dishId = UUID.randomUUID();
        DishPortionEntity portion = DishPortionEntity.builder()
                .id(UUID.randomUUID()).dishId(dishId).isDefault(true).availablePortions(10).build();
        when(dishPortionRepository.findByDishIdAndIsDefaultTrue(dishId)).thenReturn(Optional.of(portion));

        StockCountSessionDto dto = kdsStockService.createStockCount(new CreateStockCountRequest(
                List.of(new CreateStockCountRequest.StockCountItemInput(dishId, 10, null)),
                "CHEF"));

        assertThat(dto.getId()).isNotNull();

        ArgumentCaptor<StockAuditSessionEntity> sessionCaptor = ArgumentCaptor.forClass(StockAuditSessionEntity.class);
        verify(stockAuditSessionRepository, times(1)).save(sessionCaptor.capture());
        assertThat(sessionCaptor.getValue().getShiftType()).isEqualTo("END_OF_DAY");
        verify(inventoryTransactionRepository, never()).saveAll(any());
        verify(inventoryTransactionRepository, never()).save(any());

        // listStockCounts vẫn trả session ADHOC cũ
        UUID oldSessionId = UUID.randomUUID();
        when(stockAuditSessionRepository.findBySessionDateOrderByCreatedAtDesc(any())).thenReturn(List.of(
                StockAuditSessionEntity.builder().id(oldSessionId).shiftType("ADHOC").auditedBy(currentUserId).build()));
        when(userRepository.findAllById(any())).thenReturn(List.of());
        when(stockAuditItemRepository.findBySessionId(oldSessionId)).thenReturn(List.of());
        assertThat(kdsStockService.listStockCounts()).hasSize(1);
    }
}
