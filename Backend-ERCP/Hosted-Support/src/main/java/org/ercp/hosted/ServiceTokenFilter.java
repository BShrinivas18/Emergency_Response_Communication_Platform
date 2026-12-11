package org.ercp.hosted;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public final class ServiceTokenFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-ERCP-Service-Token";
    public static final String INTERACTIVE_HEADER = "X-ERCP-Interactive-Request";
    private final byte[] token;
    private final HostedActivityWindow activity;

    public ServiceTokenFilter(String token, HostedActivityWindow activity) {
        if (token == null || token.length() < 32) {
            throw new IllegalArgumentException("ERCP_INTERNAL_TOKEN must contain at least 32 characters");
        }
        this.token = token.getBytes(StandardCharsets.UTF_8);
        this.activity = activity;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                  FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if ("GET".equals(request.getMethod()) && "/actuator/health".equals(path)) {
            chain.doFilter(request, response);
            return;
        }
        String supplied = request.getHeader(HEADER);
        if (supplied == null || !MessageDigest.isEqual(token, supplied.getBytes(StandardCharsets.UTF_8))) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setHeader("Cache-Control", "no-store");
            return;
        }
        // Peer retries must not keep each other (and the database) awake indefinitely.
        if ("true".equals(request.getHeader(INTERACTIVE_HEADER))) activity.recordRequest();
        chain.doFilter(request, response);
    }
}
