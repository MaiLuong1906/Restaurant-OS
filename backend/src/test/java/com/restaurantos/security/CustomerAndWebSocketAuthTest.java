package com.restaurantos.security;

import com.restaurantos.common.enums.UserRole;
import com.restaurantos.entity.TableEntity;
import com.restaurantos.repository.TableRepository;
import com.restaurantos.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerAndWebSocketAuthTest {

    @Mock
    private TableRepository tableRepository;

    @Mock
    private UserRepository userRepository;

    private CustomerTableAuthService customerTableAuthService;
    private StompAuthChannelInterceptor stompInterceptor;

    @BeforeEach
    void setUp() {
        customerTableAuthService = new CustomerTableAuthService(tableRepository);
        JwtTokenProvider jwtTokenProvider = new JwtTokenProvider(
                "Test-Secret-Key-For-Restaurant-OS-WebSocket-Tests-At-Least-256b!",
                3600, 7200, 60);
        stompInterceptor = new StompAuthChannelInterceptor(jwtTokenProvider, userRepository, customerTableAuthService);
    }

    @Test
    @DisplayName("Customer tạo đơn với X-Table-Token chỉ được phép khi bàn SERVING; chặn 403 với VACANT/RESERVED/CLEANING/BILLING, 401 khi thiếu token; nhân viên vẫn mở bàn được")
    void customerCreateOrder_validatesTokenAndTableStatus() {
        UUID tableId = UUID.randomUUID();
        TableEntity table = TableEntity.builder()
                .id(tableId)
                .tableNumber("Bàn 01")
                .qrCodeToken("token-table-01")
                .status("SERVING")
                .build();
        when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));

        // 1. SERVING + đúng token -> OK
        assertThatCode(() -> customerTableAuthService.verifyCanCreateOrder(tableId.toString(), "token-table-01", null))
                .doesNotThrowAnyException();

        // 2. Thiếu token -> 401 UNAUTHORIZED
        assertThatThrownBy(() -> customerTableAuthService.verifyCanCreateOrder(tableId.toString(), null, null))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        // 3. Sai token -> 403 FORBIDDEN
        assertThatThrownBy(() -> customerTableAuthService.verifyCanCreateOrder(tableId.toString(), "wrong-token", null))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // 4. Các trạng thái nhạy cảm bị chặn 403: VACANT, RESERVED, CLEANING, BILLING
        for (String blockedStatus : List.of("VACANT", "RESERVED", "CLEANING", "BILLING")) {
            table.setStatus(blockedStatus);
            assertThatThrownBy(() -> customerTableAuthService.verifyCanCreateOrder(tableId.toString(), "token-table-01", null))
                    .as("Status %s phải bị chặn 403 khi khách đặt món", blockedStatus)
                    .isInstanceOf(ResponseStatusException.class)
                    .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                    .isEqualTo(HttpStatus.FORBIDDEN);
        }

        // 5. Nhân viên có quyền ORDER:CREATE_APPEND:EXECUTE vẫn gọi món mở bàn VACANT bình thường
        table.setStatus("VACANT");
        var waiterAuth = new UsernamePasswordAuthenticationToken(
                "waiter1", null,
                UserRole.WAITER.getAllAuthorities().stream().map(SimpleGrantedAuthority::new).toList()
        );
        assertThatCode(() -> customerTableAuthService.verifyCanCreateOrder(tableId.toString(), null, waiterAuth))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("verifyTableOpenForAssistance: Cho phép SERVING và BILLING; chặn 403 với VACANT, RESERVED, CLEANING")
    void verifyTableOpenForAssistance_enforcesOpenStatuses() {
        UUID tableId = UUID.randomUUID();
        TableEntity table = TableEntity.builder()
                .id(tableId)
                .tableNumber("Bàn 05")
                .qrCodeToken("token-table-05")
                .status("SERVING")
                .build();

        assertThatCode(() -> customerTableAuthService.verifyTableOpenForAssistance(table))
                .doesNotThrowAnyException();

        table.setStatus("BILLING");
        assertThatCode(() -> customerTableAuthService.verifyTableOpenForAssistance(table))
                .doesNotThrowAnyException();

        for (String blockedStatus : List.of("VACANT", "RESERVED", "CLEANING")) {
            table.setStatus(blockedStatus);
            assertThatThrownBy(() -> customerTableAuthService.verifyTableOpenForAssistance(table))
                    .as("Status %s phải bị chặn 403 khi gọi nhân viên", blockedStatus)
                    .isInstanceOf(ResponseStatusException.class)
                    .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                    .isEqualTo(HttpStatus.FORBIDDEN);
        }
    }

    @Test
    @DisplayName("STOMP SEND giỏ hàng nhóm: Chỉ cho phép khi bàn SERVING + đúng token; chặn VACANT/RESERVED/CLEANING/BILLING và token sai")
    void stompSendTableCart_enforcesServingStatusAndValidToken() {
        UUID tableId = UUID.randomUUID();
        TableEntity table = TableEntity.builder()
                .id(tableId)
                .tableNumber("Bàn 09")
                .qrCodeToken("token-table-09")
                .status("SERVING")
                .build();
        when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));

        // 1. SERVING + đúng token -> cho phép SEND tới /app/table/{id}/cart/action và /topic/table/{id}/cart
        for (String dest : List.of("/app/table/" + tableId + "/cart/action", "/topic/table/" + tableId + "/cart")) {
            StompHeaderAccessor okAccessor = StompHeaderAccessor.create(StompCommand.SEND);
            okAccessor.setDestination(dest);
            okAccessor.setNativeHeader("X-Table-Token", "token-table-09");
            Message<byte[]> okMsg = MessageBuilder.createMessage(new byte[0], okAccessor.getMessageHeaders());
            assertThatCode(() -> stompInterceptor.preSend(okMsg, null)).doesNotThrowAnyException();
        }

        // 2. Sai token khi SERVING -> AccessDeniedException
        StompHeaderAccessor wrongTokenAccessor = StompHeaderAccessor.create(StompCommand.SEND);
        wrongTokenAccessor.setDestination("/app/table/" + tableId + "/cart/action");
        wrongTokenAccessor.setNativeHeader("X-Table-Token", "wrong-token");
        Message<byte[]> wrongTokenMsg = MessageBuilder.createMessage(new byte[0], wrongTokenAccessor.getMessageHeaders());
        assertThatThrownBy(() -> stompInterceptor.preSend(wrongTokenMsg, null))
                .isInstanceOf(AccessDeniedException.class);

        // 3. Đúng token nhưng bàn ở trạng thái VACANT, RESERVED, CLEANING, BILLING -> AccessDeniedException
        for (String blockedStatus : List.of("VACANT", "RESERVED", "CLEANING", "BILLING")) {
            table.setStatus(blockedStatus);
            StompHeaderAccessor blockedAccessor = StompHeaderAccessor.create(StompCommand.SEND);
            blockedAccessor.setDestination("/app/table/" + tableId + "/cart/action");
            blockedAccessor.setNativeHeader("X-Table-Token", "token-table-09");
            Message<byte[]> blockedMsg = MessageBuilder.createMessage(new byte[0], blockedAccessor.getMessageHeaders());

            assertThatThrownBy(() -> stompInterceptor.preSend(blockedMsg, null))
                    .as("STOMP SEND giỏ hàng phải bị chặn khi bàn ở trạng thái %s", blockedStatus)
                    .isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    @DisplayName("STOMP SUBSCRIBE: Chặn Anonymous vào /topic/kds và /topic/manager; cho phép CHEF vào /topic/kds")
    void stompSubscribe_enforcesTopicAuthorization() {
        // 1. Anonymous subscribe /topic/kds/main -> AccessDeniedException
        StompHeaderAccessor anonAccessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        anonAccessor.setDestination("/topic/kds/main");
        Message<byte[]> anonMsg = MessageBuilder.createMessage(new byte[0], anonAccessor.getMessageHeaders());

        assertThatThrownBy(() -> stompInterceptor.preSend(anonMsg, null))
                .isInstanceOf(AccessDeniedException.class);

        // 2. CHEF subscribe /topic/kds/main -> OK
        var chefAuth = new UsernamePasswordAuthenticationToken(
                "chef", null,
                UserRole.CHEF.getAllAuthorities().stream().map(SimpleGrantedAuthority::new).toList()
        );
        StompHeaderAccessor chefAccessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        chefAccessor.setDestination("/topic/kds/main");
        chefAccessor.setUser(chefAuth);
        Message<byte[]> chefMsg = MessageBuilder.createMessage(new byte[0], chefAccessor.getMessageHeaders());

        assertThatCode(() -> stompInterceptor.preSend(chefMsg, null))
                .doesNotThrowAnyException();

        // 3. CHEF subscribe /topic/manager/alerts -> AccessDeniedException
        StompHeaderAccessor chefMgrAccessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        chefMgrAccessor.setDestination("/topic/manager/alerts");
        chefMgrAccessor.setUser(chefAuth);
        Message<byte[]> chefMgrMsg = MessageBuilder.createMessage(new byte[0], chefMgrAccessor.getMessageHeaders());

        assertThatThrownBy(() -> stompInterceptor.preSend(chefMgrMsg, null))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("STOMP SEND & /topic/tables/**: Chặn SEND giả mạo vào /topic/kds và chặn STAFF thường vào /topic/tables/{id}/cart")
    void stompSendAndPluralTablesTopic_enforcesAuthorization() {
        // 1. Chặn Anonymous/Client gửi STOMP SEND trực tiếp vào /topic/kds/main
        StompHeaderAccessor sendKdsAccessor = StompHeaderAccessor.create(StompCommand.SEND);
        sendKdsAccessor.setDestination("/topic/kds/main");
        Message<byte[]> sendKdsMsg = MessageBuilder.createMessage(new byte[0], sendKdsAccessor.getMessageHeaders());

        assertThatThrownBy(() -> stompInterceptor.preSend(sendKdsMsg, null))
                .isInstanceOf(AccessDeniedException.class);

        // 2. Chặn STAFF thường subscribe /topic/tables/{id}/cart (số nhiều)
        UUID tableId = UUID.randomUUID();
        var staffAuth = new UsernamePasswordAuthenticationToken(
                "staff", null,
                UserRole.STAFF.getAllAuthorities().stream().map(SimpleGrantedAuthority::new).toList()
        );
        StompHeaderAccessor staffTableAccessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        staffTableAccessor.setDestination("/topic/tables/" + tableId + "/cart");
        staffTableAccessor.setUser(staffAuth);
        Message<byte[]> staffTableMsg = MessageBuilder.createMessage(new byte[0], staffTableAccessor.getMessageHeaders());

        assertThatThrownBy(() -> stompInterceptor.preSend(staffTableMsg, null))
                .isInstanceOf(AccessDeniedException.class);

        // 3. Cho phép Customer có X-Table-Token hợp lệ subscribe /topic/tables/{id}/cart
        TableEntity table = TableEntity.builder()
                .id(tableId)
                .tableNumber("Bàn 02")
                .qrCodeToken("token-table-02")
                .status("SERVING")
                .build();
        when(tableRepository.findById(tableId)).thenReturn(Optional.of(table));

        StompHeaderAccessor custAccessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        custAccessor.setDestination("/topic/tables/" + tableId + "/cart");
        custAccessor.setNativeHeader("X-Table-Token", "token-table-02");
        Message<byte[]> custMsg = MessageBuilder.createMessage(new byte[0], custAccessor.getMessageHeaders());

        assertThatCode(() -> stompInterceptor.preSend(custMsg, null))
                .doesNotThrowAnyException();
    }
}
