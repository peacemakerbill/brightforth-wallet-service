package com.brightforth.wallet.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RateLimiterInterceptorTest {

    private static MockHttpServletRequest from(String address) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(address);
        return request;
    }

    @Test
    void aCallerIsStoppedAfterItsAllowance() throws Exception {
        RateLimiterInterceptor limiter = new RateLimiterInterceptor(3);
        for (int i = 0; i < 3; i++) {
            assertTrue(limiter.preHandle(from("10.0.0.1"), new MockHttpServletResponse(), new Object()));
        }
        MockHttpServletResponse refused = new MockHttpServletResponse();
        assertFalse(limiter.preHandle(from("10.0.0.1"), refused, new Object()));
        assertEquals(429, refused.getStatus());
    }

    @Test
    void oneNoisyCallerDoesNotUseUpAnothersAllowance() throws Exception {
        RateLimiterInterceptor limiter = new RateLimiterInterceptor(1);
        assertTrue(limiter.preHandle(from("10.0.0.1"), new MockHttpServletResponse(), new Object()));
        assertFalse(limiter.preHandle(from("10.0.0.1"), new MockHttpServletResponse(), new Object()));
        assertTrue(limiter.preHandle(from("10.0.0.2"), new MockHttpServletResponse(), new Object()));
    }
}
