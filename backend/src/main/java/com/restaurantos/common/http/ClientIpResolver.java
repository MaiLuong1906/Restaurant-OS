package com.restaurantos.common.http;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Lấy địa chỉ IP nguồn của request HTTP hiện tại (cùng cách {@code AuthController} dùng: getRemoteAddr()).
 * Dùng cho các service cần khóa brute-force theo IP (ví dụ xác thực PIN Quản lý) mà không phải đổi chữ ký hàm.
 * Trả về {@code null} khi không có request (unit test / tác vụ nền) để AuthService tự chuẩn hóa về "unknown".
 */
public final class ClientIpResolver {

    private ClientIpResolver() {}

    public static String current() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest().getRemoteAddr();
        }
        return null;
    }
}
