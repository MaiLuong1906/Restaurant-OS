package com.restaurantos.security;

import com.restaurantos.common.enums.UserRole;
import com.restaurantos.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MockitoExtension.class)
class StompAuthChannelInterceptorTest {

    @Mock private JwtTokenProvider jwtTokenProvider;
    @Mock private UserRepository userRepository;
    @Mock private CustomerTableAuthService customerTableAuthService;
    @Mock private MessageChannel messageChannel;

    private StompAuthChannelInterceptor interceptor;

    @BeforeEach
    void setUp() {
        interceptor = new StompAuthChannelInterceptor(jwtTokenProvider, userRepository, customerTableAuthService);
    }

    private Message<byte[]> buildSubscribeMessage(UserRole role, String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        var authorities = role.getAllAuthorities().stream()
                .map(SimpleGrantedAuthority::new)
                .toList();
        accessor.setUser(new UsernamePasswordAuthenticationToken(role.name().toLowerCase(), null, authorities));
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    @Test
    @DisplayName("WAITER được phép subscribe /topic/kds/orders và /topic/waiter/alerts mà không bị ngắt kết nối STOMP")
    void waiterCanSubscribeKdsOrdersAndWaiterAlerts() {
        assertThatCode(() -> interceptor.preSend(
                buildSubscribeMessage(UserRole.WAITER, "/topic/kds/orders"), messageChannel))
                .doesNotThrowAnyException();

        assertThatCode(() -> interceptor.preSend(
                buildSubscribeMessage(UserRole.WAITER, "/topic/waiter/alerts"), messageChannel))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("WAITER vẫn bị chặn khi subscribe các kênh KDS nội bộ khác (/topic/kds/stock)")
    void waiterCannotSubscribeOtherKdsTopics() {
        assertThatThrownBy(() -> interceptor.preSend(
                buildSubscribeMessage(UserRole.WAITER, "/topic/kds/stock"), messageChannel))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("STAFF thường vẫn bị chặn khi subscribe /topic/kds/orders và /topic/waiter/alerts")
    void regularStaffCannotSubscribeKdsOrdersOrWaiterAlerts() {
        assertThatThrownBy(() -> interceptor.preSend(
                buildSubscribeMessage(UserRole.STAFF, "/topic/kds/orders"), messageChannel))
                .isInstanceOf(AccessDeniedException.class);

        assertThatThrownBy(() -> interceptor.preSend(
                buildSubscribeMessage(UserRole.STAFF, "/topic/waiter/alerts"), messageChannel))
                .isInstanceOf(AccessDeniedException.class);
    }
}
