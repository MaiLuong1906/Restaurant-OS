package com.restaurantos.exception;

import com.restaurantos.common.dto.ApiResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void handleNotFound_shouldReturn404InsteadOf500ForNoResourceFoundException() {
        NoResourceFoundException ex = new NoResourceFoundException(HttpMethod.POST, "/api/v1/pos/non-existent");
        ResponseEntity<ApiResponse<Void>> response = handler.handleNotFound(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().success()).isFalse();
        assertThat(response.getBody().error()).isNotNull();
        assertThat(response.getBody().error().code()).isEqualTo("NOT_FOUND");
    }

    @Test
    void handleMethodNotSupported_shouldReturn405() {
        HttpRequestMethodNotSupportedException ex = new HttpRequestMethodNotSupportedException("DELETE");
        ResponseEntity<ApiResponse<Void>> response = handler.handleMethodNotSupported(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().error()).isNotNull();
        assertThat(response.getBody().error().code()).isEqualTo("METHOD_NOT_ALLOWED");
    }

    @Test
    void seedPasswordFixHash_shouldMatchAdmin123() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        String brokenV2Hash = "$2a$10$vI8aWBnW3fID.ZQ4/zo1G.q1boqviPaQZeWBkxv.H6Ff74sQv2Iwe";
        String fixedHash = "$2a$10$DEMWtWTgkzC0X8.dUWGS7uMegC3siPBlyTKb0pCsMbYBDnBDK7m1W";

        assertThat(encoder.matches("admin123", brokenV2Hash)).isFalse();
        assertThat(encoder.matches("admin123", fixedHash)).isTrue();
    }
}
