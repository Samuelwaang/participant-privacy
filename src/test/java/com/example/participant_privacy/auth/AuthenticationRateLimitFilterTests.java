package com.example.participant_privacy.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import static org.junit.jupiter.api.Assertions.*;

class AuthenticationRateLimitFilterTests {
    @Test void limitsAuthenticationAttemptsWithoutBlockingComparisonReads() throws Exception {
        var filter = new AuthenticationRateLimitFilter(0);
        var request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setServletPath("/api/auth/login");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> fail("Login must be limited"));
        assertEquals(429, response.getStatus());
        assertEquals("60", response.getHeader("Retry-After"));
        request = new MockHttpServletRequest("GET", "/api/comparison/me");
        request.setServletPath("/api/comparison/me");
        response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> ((MockHttpServletResponse) res).setStatus(204));
        assertEquals(204, response.getStatus());
    }
}
