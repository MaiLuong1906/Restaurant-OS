package com.restaurantos.security;

import com.restaurantos.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ManageLinkRateLimiterTest {

    @Test
    void writesAreThrottledPerClient() {
        ManageLinkRateLimiter limiter = new ManageLinkRateLimiter();
        for (int i = 0; i < ManageLinkRateLimiter.MAX_WRITES_PER_WINDOW; i++) {
            limiter.check("203.0.113.7", true);
        }
        BusinessException ex = assertThrows(BusinessException.class,
                () -> limiter.check("203.0.113.7", true));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, ex.getStatus());
        assertEquals("MANAGE_LINK_RATE_LIMITED", ex.getErrorCode());
        // Another client and the read budget are unaffected.
        limiter.check("203.0.113.8", true);
        limiter.check("203.0.113.7", false);
    }
}
