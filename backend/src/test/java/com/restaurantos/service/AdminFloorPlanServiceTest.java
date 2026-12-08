package com.restaurantos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.dto.AdminFloorPlanDtos;
import com.restaurantos.dto.OrderDtos;
import com.restaurantos.entity.DiningZoneEntity;
import com.restaurantos.entity.RestaurantTableEntity;
import com.restaurantos.enums.TableStatus;
import com.restaurantos.exception.BusinessException;
import com.restaurantos.repository.DiningZoneRepository;
import com.restaurantos.repository.OrderRepository;
import com.restaurantos.repository.RestaurantTableRepository;
import com.restaurantos.repository.TableReservationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminFloorPlanServiceTest {

    @Mock
    private DiningZoneRepository diningZoneRepository;

    @Mock
    private RestaurantTableRepository restaurantTableRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private TableReservationRepository tableReservationRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;

    @Mock
    private ObjectProvider<ObjectMapper> objectMapperProvider;

    private AdminFloorPlanService service;

    @BeforeEach
    void setUp() {
        lenient().when(messagingTemplateProvider.getIfAvailable()).thenReturn(messagingTemplate);
        lenient().when(objectMapperProvider.getIfAvailable()).thenReturn(new ObjectMapper());
        service = new AdminFloorPlanService(
                diningZoneRepository,
                restaurantTableRepository,
                orderRepository,
                tableReservationRepository,
                messagingTemplateProvider,
                objectMapperProvider
        );
    }

    @Test
    void listZones_returnsSortedZonesWithTableCounts() {
        UUID z1Id = UUID.randomUUID();
        UUID z2Id = UUID.randomUUID();
        DiningZoneEntity z1 = DiningZoneEntity.builder().id(z1Id).name("Tầng 1").displayOrder(1).build();
        DiningZoneEntity z2 = DiningZoneEntity.builder().id(z2Id).name("Tầng 2 VIP").displayOrder(2).build();

        RestaurantTableEntity t1 = RestaurantTableEntity.builder().id(UUID.randomUUID()).zone(z1).tableNumber("A01").build();
        RestaurantTableEntity t2 = RestaurantTableEntity.builder().id(UUID.randomUUID()).zone(z1).tableNumber("A02").build();

        when(diningZoneRepository.findAllByOrderByDisplayOrderAsc()).thenReturn(List.of(z1, z2));
        when(restaurantTableRepository.findAll()).thenReturn(List.of(t1, t2));

        List<AdminFloorPlanDtos.AdminZoneResponse> result = service.listZones();

        assertThat(result).hasSize(2);
        assertThat(result.get(0).name()).isEqualTo("Tầng 1");
        assertThat(result.get(0).tableCount()).isEqualTo(2L);
        assertThat(result.get(1).name()).isEqualTo("Tầng 2 VIP");
        assertThat(result.get(1).tableCount()).isEqualTo(0L);
    }

    @Test
    void createZone_duplicateName_throwsConflict() {
        when(diningZoneRepository.existsByNameIgnoreCase("Sân Vườn")).thenReturn(true);

        assertThatThrownBy(() -> service.createZone(new AdminFloorPlanDtos.CreateZoneRequest("  Sân Vườn ", 3)))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException be = (BusinessException) ex;
                    assertThat(be.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(be.getErrorCode()).isEqualTo("ZONE_NAME_DUPLICATE");
                });
    }

    @Test
    void createZone_success_savesAndBroadcasts() {
        when(diningZoneRepository.existsByNameIgnoreCase("Sân Thượng VIP")).thenReturn(false);
        when(diningZoneRepository.save(any(DiningZoneEntity.class))).thenAnswer(inv -> {
            DiningZoneEntity e = inv.getArgument(0);
            e.setId(UUID.randomUUID());
            return e;
        });

        AdminFloorPlanDtos.AdminZoneResponse res = service.createZone(
                new AdminFloorPlanDtos.CreateZoneRequest("  Sân Thượng VIP ", 5)
        );

        assertThat(res.name()).isEqualTo("Sân Thượng VIP");
        assertThat(res.displayOrder()).isEqualTo(5);
        assertThat(res.tableCount()).isEqualTo(0L);
        verify(messagingTemplate).convertAndSend(eq(TableService.POS_TABLES_TOPIC), any(Map.class));
    }

    @Test
    void updateZone_success_updatesNameAndOrder() {
        UUID zoneId = UUID.randomUUID();
        DiningZoneEntity zone = DiningZoneEntity.builder().id(zoneId).name("Cũ").displayOrder(1).build();
        when(diningZoneRepository.findById(zoneId)).thenReturn(Optional.of(zone));
        when(diningZoneRepository.existsByNameIgnoreCaseAndIdNot("Mới", zoneId)).thenReturn(false);
        when(diningZoneRepository.save(any(DiningZoneEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(restaurantTableRepository.countByZone_Id(zoneId)).thenReturn(3L);

        AdminFloorPlanDtos.AdminZoneResponse res = service.updateZone(
                zoneId, new AdminFloorPlanDtos.UpdateZoneRequest("  Mới ", 2)
        );

        assertThat(res.name()).isEqualTo("Mới");
        assertThat(res.displayOrder()).isEqualTo(2);
        assertThat(res.tableCount()).isEqualTo(3L);
        verify(messagingTemplate).convertAndSend(eq(TableService.POS_TABLES_TOPIC), any(Map.class));
    }

    @Test
    void deleteZone_whenEmpty_deletesAndBroadcasts() {
        UUID zoneId = UUID.randomUUID();
        DiningZoneEntity zone = DiningZoneEntity.builder().id(zoneId).name("Khu Trống").displayOrder(4).build();
        when(diningZoneRepository.findById(zoneId)).thenReturn(Optional.of(zone));
        when(restaurantTableRepository.existsByZone_Id(zoneId)).thenReturn(false);

        service.deleteZone(zoneId);

        verify(diningZoneRepository).delete(zone);
        verify(messagingTemplate).convertAndSend(eq(TableService.POS_TABLES_TOPIC), any(Map.class));
    }

    @Test
    void deleteZone_whenStillHasTables_throwsConflict() {
        UUID zoneId = UUID.randomUUID();
        DiningZoneEntity zone = DiningZoneEntity.builder().id(zoneId).name("Tầng 1").displayOrder(1).build();
        when(diningZoneRepository.findById(zoneId)).thenReturn(Optional.of(zone));
        when(restaurantTableRepository.existsByZone_Id(zoneId)).thenReturn(true);

        assertThatThrownBy(() -> service.deleteZone(zoneId))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException be = (BusinessException) ex;
                    assertThat(be.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(be.getErrorCode()).isEqualTo("ZONE_NOT_EMPTY");
                });
        verify(diningZoneRepository, never()).delete(any());
    }

    @Test
    void createTable_success_generatesQrTokenAndBroadcasts() {
        UUID zoneId = UUID.randomUUID();
        DiningZoneEntity zone = DiningZoneEntity.builder().id(zoneId).name("Tầng 1").displayOrder(1).build();
        when(restaurantTableRepository.existsByTableNumberIgnoreCase("VIP-09")).thenReturn(false);
        when(diningZoneRepository.findById(zoneId)).thenReturn(Optional.of(zone));
        when(restaurantTableRepository.existsByQrCodeToken(any())).thenReturn(false);
        when(restaurantTableRepository.save(any(RestaurantTableEntity.class))).thenAnswer(inv -> {
            RestaurantTableEntity e = inv.getArgument(0);
            e.setId(UUID.randomUUID());
            return e;
        });

        OrderDtos.TableLayoutCoordinates coords = new OrderDtos.TableLayoutCoordinates(120, 240, 100, 100, "circle", 45);
        OrderDtos.TableResponse created = service.createTable(
                new AdminFloorPlanDtos.CreateTableRequest("  VIP-09 ", zoneId, 6, coords)
        );

        assertThat(created.tableNumber()).isEqualTo("VIP-09");
        assertThat(created.capacity()).isEqualTo(6);
        assertThat(created.status()).isEqualTo("VACANT");
        assertThat(created.qrCodeToken()).startsWith("TBL-");
        assertThat(created.layoutCoordinates().shape()).isEqualTo("CIRCLE");
        assertThat(created.layoutCoordinates().x()).isEqualTo(120);
        verify(messagingTemplate).convertAndSend(eq(TableService.POS_TABLES_TOPIC), any(Map.class));
    }

    @Test
    void deleteTable_whenNotVacant_throwsConflict() {
        UUID tableId = UUID.randomUUID();
        RestaurantTableEntity table = RestaurantTableEntity.builder()
                .id(tableId)
                .tableNumber("B01")
                .status(TableStatus.SERVING)
                .build();
        when(restaurantTableRepository.findById(tableId)).thenReturn(Optional.of(table));

        assertThatThrownBy(() -> service.deleteTable(tableId))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("TABLE_IN_USE"));
    }

    @Test
    void deleteTable_whenHasOrders_throwsConflict() {
        UUID tableId = UUID.randomUUID();
        RestaurantTableEntity table = RestaurantTableEntity.builder()
                .id(tableId)
                .tableNumber("B02")
                .status(TableStatus.VACANT)
                .build();
        when(restaurantTableRepository.findById(tableId)).thenReturn(Optional.of(table));
        when(orderRepository.existsByTableId(tableId)).thenReturn(true);

        assertThatThrownBy(() -> service.deleteTable(tableId))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("TABLE_HAS_ORDERS"));
    }

    @Test
    void deleteTable_whenHasActiveReservation_throwsConflict() {
        UUID tableId = UUID.randomUUID();
        RestaurantTableEntity table = RestaurantTableEntity.builder()
                .id(tableId)
                .tableNumber("B03")
                .status(TableStatus.VACANT)
                .build();
        when(restaurantTableRepository.findById(tableId)).thenReturn(Optional.of(table));
        when(orderRepository.existsByTableId(tableId)).thenReturn(false);
        when(tableReservationRepository.existsByTable_IdAndStatusIn(eq(tableId), anyCollection())).thenReturn(true);

        assertThatThrownBy(() -> service.deleteTable(tableId))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("TABLE_HAS_ACTIVE_RESERVATIONS"));
    }

    @Test
    void batchUpdateLayout_updatesCoordinatesAndBroadcastsLayoutUpdated() {
        UUID zone1Id = UUID.randomUUID();
        UUID zone2Id = UUID.randomUUID();
        DiningZoneEntity zone1 = DiningZoneEntity.builder().id(zone1Id).name("Tầng 1").displayOrder(1).build();
        DiningZoneEntity zone2 = DiningZoneEntity.builder().id(zone2Id).name("Tầng 2").displayOrder(2).build();

        UUID t1Id = UUID.randomUUID();
        RestaurantTableEntity t1 = RestaurantTableEntity.builder()
                .id(t1Id)
                .tableNumber("A01")
                .capacity(4)
                .status(TableStatus.VACANT)
                .qrCodeToken("TBL-AAA")
                .zone(zone1)
                .build();

        when(restaurantTableRepository.findAllById(any())).thenReturn(List.of(t1));
        when(diningZoneRepository.findAllById(any())).thenReturn(List.of(zone2));
        when(restaurantTableRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        AdminFloorPlanDtos.BatchUpdateTableLayoutRequest req = new AdminFloorPlanDtos.BatchUpdateTableLayoutRequest(
                List.of(new AdminFloorPlanDtos.TableLayoutItem(
                        t1Id,
                        zone2Id,
                        new OrderDtos.TableLayoutCoordinates(300, 160, 120, 80, "ROUND_VIP", 90)
                ))
        );

        List<OrderDtos.TableResponse> updated = service.batchUpdateLayout(req);

        assertThat(updated).hasSize(1);
        assertThat(updated.get(0).zoneId()).isEqualTo(zone2Id);
        assertThat(updated.get(0).zoneName()).isEqualTo("Tầng 2");
        assertThat(updated.get(0).layoutCoordinates().x()).isEqualTo(300);
        assertThat(updated.get(0).layoutCoordinates().shape()).isEqualTo("ROUND_VIP");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messagingTemplate).convertAndSend(eq(TableService.POS_TABLES_TOPIC), payloadCaptor.capture());
        assertThat(payloadCaptor.getValue().get("eventType")).isEqualTo("LAYOUT_UPDATED");
    }

    @Test
    void batchUpdateLayout_invalidShape_throwsBadRequest() {
        UUID t1Id = UUID.randomUUID();
        DiningZoneEntity zone = DiningZoneEntity.builder().id(UUID.randomUUID()).name("Tầng 1").displayOrder(1).build();
        RestaurantTableEntity t1 = RestaurantTableEntity.builder()
                .id(t1Id)
                .tableNumber("A01")
                .capacity(4)
                .status(TableStatus.VACANT)
                .zone(zone)
                .build();
        when(restaurantTableRepository.findAllById(any())).thenReturn(List.of(t1));

        AdminFloorPlanDtos.BatchUpdateTableLayoutRequest req = new AdminFloorPlanDtos.BatchUpdateTableLayoutRequest(
                List.of(new AdminFloorPlanDtos.TableLayoutItem(
                        t1Id,
                        null,
                        new OrderDtos.TableLayoutCoordinates(100, 100, 80, 80, "HEXAGON", 0)
                ))
        );

        assertThatThrownBy(() -> service.batchUpdateLayout(req))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("INVALID_TABLE_SHAPE"));
    }

    @Test
    void updateTable_andRegenerateQr_andDeleteCleanTable_succeed() {
        UUID zoneId = UUID.randomUUID();
        UUID tableId = UUID.randomUUID();
        DiningZoneEntity zone = DiningZoneEntity.builder().id(zoneId).name("Tầng 1").displayOrder(1).build();
        RestaurantTableEntity table = RestaurantTableEntity.builder()
                .id(tableId)
                .tableNumber("A01")
                .capacity(4)
                .status(TableStatus.VACANT)
                .qrCodeToken("TBL-OLDTOKEN")
                .zone(zone)
                .build();

        when(restaurantTableRepository.findById(tableId)).thenReturn(Optional.of(table));
        when(restaurantTableRepository.existsByTableNumberIgnoreCaseAndIdNot("A01-VIP", tableId)).thenReturn(false);
        when(diningZoneRepository.findById(zoneId)).thenReturn(Optional.of(zone));
        when(restaurantTableRepository.existsByQrCodeToken(any())).thenReturn(false);
        when(restaurantTableRepository.save(any(RestaurantTableEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderRepository.existsByTableId(tableId)).thenReturn(false);
        when(tableReservationRepository.existsByTable_IdAndStatusIn(eq(tableId), anyCollection())).thenReturn(false);

        OrderDtos.TableResponse updated = service.updateTable(
                tableId,
                new AdminFloorPlanDtos.UpdateTableRequest("A01-VIP", zoneId, 8, null)
        );
        assertThat(updated.tableNumber()).isEqualTo("A01-VIP");
        assertThat(updated.capacity()).isEqualTo(8);

        OrderDtos.TableResponse rotated = service.regenerateQrToken(tableId);
        assertThat(rotated.qrCodeToken()).startsWith("TBL-").isNotEqualTo("TBL-OLDTOKEN");

        service.deleteTable(tableId);
        verify(restaurantTableRepository).delete(table);
        verify(restaurantTableRepository, org.mockito.Mockito.atLeastOnce()).flush();
    }

    @Test
    void batchUpdateLayout_duplicateTableId_throwsBadRequest() {
        UUID t1Id = UUID.randomUUID();
        OrderDtos.TableLayoutCoordinates c = OrderDtos.TableLayoutCoordinates.defaultCoordinates();
        AdminFloorPlanDtos.BatchUpdateTableLayoutRequest req = new AdminFloorPlanDtos.BatchUpdateTableLayoutRequest(
                List.of(
                        new AdminFloorPlanDtos.TableLayoutItem(t1Id, null, c),
                        new AdminFloorPlanDtos.TableLayoutItem(t1Id, null, c)
                )
        );

        assertThatThrownBy(() -> service.batchUpdateLayout(req))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo("DUPLICATE_TABLE_IN_LAYOUT"));
    }

    @Test
    void createZone_raceConditionConstraintViolation_throws409ZoneNameDuplicate() {
        when(diningZoneRepository.existsByNameIgnoreCase("Tầng 3")).thenReturn(false);
        when(diningZoneRepository.save(any(DiningZoneEntity.class)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate key"));

        assertThatThrownBy(() -> service.createZone(new AdminFloorPlanDtos.CreateZoneRequest("Tầng 3", 3)))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException be = (BusinessException) ex;
                    assertThat(be.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(be.getErrorCode()).isEqualTo("ZONE_NAME_DUPLICATE");
                });
    }

    @Test
    void createTable_raceConditionConstraintViolation_throws409TableNumberDuplicate() {
        UUID zoneId = UUID.randomUUID();
        DiningZoneEntity zone = DiningZoneEntity.builder().id(zoneId).name("Tầng 1").displayOrder(1).build();
        when(restaurantTableRepository.existsByTableNumberIgnoreCase("A99")).thenReturn(false);
        when(diningZoneRepository.findById(zoneId)).thenReturn(Optional.of(zone));
        when(restaurantTableRepository.existsByQrCodeToken(any())).thenReturn(false);
        when(restaurantTableRepository.save(any(RestaurantTableEntity.class)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate key"));

        assertThatThrownBy(() -> service.createTable(
                new AdminFloorPlanDtos.CreateTableRequest("A99", zoneId, 4, null)
        ))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException be = (BusinessException) ex;
                    assertThat(be.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(be.getErrorCode()).isEqualTo("TABLE_NUMBER_DUPLICATE");
                });
    }
}
