package com.restaurantos.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantos.common.dto.ApiResponse;
import com.restaurantos.repository.UserRepository;
import com.restaurantos.security.JwtAuthenticationFilter;
import com.restaurantos.security.JwtTokenProvider;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Cấu hình bảo mật tầng nền (RBAC + JWT Stateless Security).
 * Khóa các endpoint nhạy cảm, chỉ mở công khai Menu QR, Auth Login/KDS-PIN,
 * Health check và WebSocket handshake.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            ObjectProvider<JwtTokenProvider> jwtTokenProvider,
            ObjectProvider<UserRepository> userRepositoryProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) throws Exception {
        ObjectMapper objectMapper = objectMapperProvider.getIfAvailable(
                () -> new ObjectMapper().findAndRegisterModules());

        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.setCharacterEncoding("UTF-8");
                            objectMapper.writeValue(
                                    response.getWriter(),
                                    ApiResponse.error("UNAUTHORIZED", "Vui lòng đăng nhập để truy cập tài nguyên này.", null)
                            );
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.setCharacterEncoding("UTF-8");
                            objectMapper.writeValue(
                                    response.getWriter(),
                                    ApiResponse.error("FORBIDDEN", "Bạn không có quyền thực hiện thao tác này.", null)
                            );
                        })
                )
                .authorizeHttpRequests(auth -> auth
                        // 1. Hạ tầng kiểm tra trạng thái sống/chết (Health checks) & Xử lý lỗi (Error
                        // dispatch)
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/api/v1/health", "/actuator/health", "/actuator/info", "/error", "/error/**")
                        .permitAll()

                        // 2. Tài liệu Swagger / OpenAPI 3 UI
                        .requestMatchers("/swagger-ui/**", "/v3/api-docs/**", "/swagger-ui.html").permitAll()

                        // 3. Cổng kết nối WebSocket STOMP handshake
                        .requestMatchers("/ws/**").permitAll()

                        // 4. Menu công khai qua quét mã QR bàn (UC01, UC02) - Chỉ cho phép GET
                        .requestMatchers(HttpMethod.GET, "/api/v1/dishes/**").permitAll()

                        // Bếp & Quản lý cập nhật nhanh trạng thái còn/hết món (UC20)
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/dishes/*/availability")
                        .hasAuthority("MENU:AVAILABILITY:UPDATE")

                        // 5. Xác thực người dùng (Auth endpoints): Login & KDS-PIN công khai; /me &
                        // /verify-manager-pin yêu cầu đăng nhập
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/kds-pin").permitAll()
                        .requestMatchers("/api/v1/auth/**").authenticated()

                        // 6. KDS Bếp chính (non-local; profile local dùng KdsLocalSecurityConfig @Order(1))
                        .requestMatchers(HttpMethod.GET, "/api/v1/kds/**").hasAuthority("KDS:QUEUE:VIEW")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/kds/**").hasAuthority("KDS:COOKING_STATUS:UPDATE")
                        .requestMatchers(HttpMethod.POST, "/api/v1/kds/batches/complete").hasAuthority("KDS:COOKING_STATUS:UPDATE")
                        .requestMatchers(HttpMethod.POST, "/api/v1/kds/order-changes/**").hasAuthority("KDS:COOKING_STATUS:UPDATE")
                        .requestMatchers(HttpMethod.POST, "/api/v1/kds/prep-batches").hasAuthority("KDS:COOKING_STATUS:UPDATE")
                        .requestMatchers(HttpMethod.POST, "/api/v1/kds/stock-counts").hasAuthority("KDS:COOKING_STATUS:UPDATE")
                        .requestMatchers(HttpMethod.POST, "/api/v1/kds/ingredient-counts").hasAuthority("KDS:COOKING_STATUS:UPDATE")
                        .requestMatchers(HttpMethod.POST, "/api/v1/kds/wastages").hasAuthority("KDS:WASTAGE:CREATE")

                        // 7. Quản trị nhân sự, thực đơn & sơ đồ bàn (kết hợp @PreAuthorize chi tiết theo từng method)
                        .requestMatchers("/api/v1/admin/users", "/api/v1/admin/users/**").authenticated()
                        .requestMatchers("/api/v1/admin/dishes", "/api/v1/admin/dishes/**").authenticated()
                        .requestMatchers("/api/v1/admin/tables", "/api/v1/admin/tables/**").authenticated()
                        .requestMatchers("/api/v1/admin/zones", "/api/v1/admin/zones/**").authenticated()

                        // 8. Quản lý ca mở, Đơn xin nghỉ phép & Phiếu lương/Tip nhân viên (kết hợp @PreAuthorize & chống IDOR)
                        .requestMatchers("/api/v1/staff/schedule/**", "/api/v1/staff/leaves/**", "/api/v1/staff/payroll/**", "/api/v1/admin/leaves/**").authenticated()

                        // 9. Đặt bàn & Check-in POS: mở riêng kiểm tra bàn trống, tạo đặt bàn & hủy theo mã+SĐT cho khách (không đăng nhập)
                        .requestMatchers(HttpMethod.GET, "/api/v1/reservations/available-tables").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/reservations", "/api/v1/reservations/cancel-by-code", "/api/v1/reservations/lookup-by-code").permitAll()
                        // Manage-link token from the confirmation email (token itself is the credential,
                        // validated + expiry-checked in the service layer)
                        .requestMatchers(HttpMethod.GET, "/api/v1/reservations/manage/*", "/api/v1/reservations/manage/*/slots").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/reservations/manage/*/cancel", "/api/v1/reservations/manage/*/reschedule").permitAll()
                        .requestMatchers("/api/v1/reservations/**").authenticated()

                        // 10. Đơn hàng: /active & /items/*/serve bắt buộc đăng nhập đúng quyền; POST /orders & GET /orders/{id} hỗ trợ thêm Customer QR Token
                        .requestMatchers(HttpMethod.GET, "/api/v1/orders/active").hasAuthority("ORDER:ACTIVE:VIEW")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/orders/items/*/serve").hasAuthority("ORDER:ITEM_SERVE_EXPEDITE:UPDATE")
                        .requestMatchers(HttpMethod.POST, "/api/v1/orders").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/orders/*").permitAll()

                        // 10b. Customer Portal APIs (Xác thực qua X-Table-Token hoặc Table PIN) & Public Reviews (UC06)
                        .requestMatchers("/api/v1/customer/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/reviews/public").permitAll()

                        // 10c. Bank Webhook tự động xác nhận VietQR (SePay — xác thực bằng header Authorization: Apikey)
                        .requestMatchers(HttpMethod.POST, "/api/v1/webhooks/sepay").permitAll()

                        // 11. Danh sách bàn: GET /api/v1/tables & PATCH /api/v1/tables/*/status bắt buộc đăng nhập đúng quyền; GET /api/v1/tables/{id} mở cho QR bàn
                        .requestMatchers(HttpMethod.GET, "/api/v1/tables").hasAuthority("TABLE:FLOOR_PLAN:VIEW")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/tables/*/status").hasAuthority("TABLE:STATE:UPDATE")
                        .requestMatchers(HttpMethod.GET, "/api/v1/tables/*").permitAll()

                        // 12. Kho nguyên vật liệu: xem tồn kho & nhập kho
                        .requestMatchers(HttpMethod.GET, "/api/v1/inventory/**").hasAuthority("INVENTORY:STOCK:VIEW")
                        .requestMatchers(HttpMethod.POST, "/api/v1/inventory/stock-in").hasAuthority("INVENTORY:PO_INBOUND:APPROVE")
                        .requestMatchers(HttpMethod.POST, "/api/v1/inventory/purchase-orders/*/receive").hasAuthority("INVENTORY:PO_INBOUND:APPROVE")
                        .requestMatchers(HttpMethod.POST, "/api/v1/inventory/purchase-orders", "/api/v1/inventory/purchase-orders/*/order", "/api/v1/inventory/purchase-orders/*/cancel").hasAuthority("INVENTORY:PO:CREATE_APPROVE")

                        // 13. Nghiệp vụ Thu ngân POS (Gộp bàn / Tách bàn, Thanh toán & Ca thu ngân - kết hợp @PreAuthorize chi tiết theo từng method)
                        .requestMatchers("/api/v1/pos/**").authenticated()

                        // Mọi endpoint nghiệp vụ còn lại bắt buộc phải xác thực Token
                        .anyRequest().authenticated());

        JwtTokenProvider tokenProvider = jwtTokenProvider.getIfAvailable();
        UserRepository userRepo = userRepositoryProvider.getIfAvailable();
        if (tokenProvider != null && userRepo != null) {
            http.addFilterBefore(
                    new JwtAuthenticationFilter(tokenProvider, userRepo),
                    UsernamePasswordAuthenticationFilter.class);
        }

        return http.build();
    }
}
