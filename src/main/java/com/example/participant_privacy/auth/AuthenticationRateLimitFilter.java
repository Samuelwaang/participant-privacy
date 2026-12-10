package com.example.participant_privacy.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.springframework.web.filter.OncePerRequestFilter;

/** Single-server limit. Deployment behind a proxy or across servers needs a shared limiter. */
public class AuthenticationRateLimitFilter extends OncePerRequestFilter {
    private final Map<String, Window> windows = new HashMap<>();
    private final int limit;
    public AuthenticationRateLimitFilter(int limit) { this.limit = limit; }
    private record Window(long minute, int attempts) {}

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String path = request.getServletPath();
        if ("POST".equals(request.getMethod()) && ("/api/auth/login".equals(path) || "/api/auth/password".equals(path))) {
            if (!allow(request.getRemoteAddr() + ":" + path)) {
                response.setHeader("Retry-After", "60");
                response.setStatus(429);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private synchronized boolean allow(String key) {
        long minute = Instant.now().getEpochSecond() / 60;
        windows.entrySet().removeIf(entry -> entry.getValue().minute() != minute);
        Window old = windows.get(key);
        if (old == null && windows.size() >= 10_000) return false;
        int attempts = old == null ? 0 : old.attempts();
        if (attempts >= limit) return false;
        windows.put(key, new Window(minute, attempts + 1));
        return true;
    }
}
