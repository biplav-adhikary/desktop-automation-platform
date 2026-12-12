package com.desktopautomation.orchestrator.platform.security;

import com.desktopautomation.orchestrator.platform.web.ApiErrorResponse;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

/**
 * Enforces loopback-only access, origin validation, and per-launch session token authentication on
 * local {@code /api/**} endpoints.
 */
@Component
public class LocalBoundaryFilter extends OncePerRequestFilter {

    public static final String SESSION_TOKEN_HEADER = "X-Session-Token";

    private final OrchestratorSecurityProperties properties;
    private final ObjectMapper objectMapper;

    public LocalBoundaryFilter(
            OrchestratorSecurityProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    void validateConfiguration() {
        if (properties.requireSessionToken()
                && (properties.sessionToken() == null || properties.sessionToken().isBlank())) {
            throw new IllegalStateException(
                    "orchestrator.security.session-token must be set when session token auth is"
                            + " required. Launch via the desktop host or set"
                            + " ORCHESTRATOR_SESSION_TOKEN.");
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path == null || !path.startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!isLoopbackAddress(request.getRemoteAddr())) {
            writeError(
                    response,
                    HttpStatus.FORBIDDEN,
                    "NON_LOOPBACK_REJECTED",
                    "Only loopback requests are permitted.");
            return;
        }

        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin != null && !origin.isBlank() && !isAllowedOrigin(origin)) {
            writeError(
                    response,
                    HttpStatus.FORBIDDEN,
                    "ORIGIN_REJECTED",
                    "Request origin is not permitted.");
            return;
        }

        if (properties.requireSessionToken() && !isValidSessionToken(request)) {
            writeError(
                    response,
                    HttpStatus.UNAUTHORIZED,
                    "UNAUTHORIZED",
                    "Missing or invalid local session token.");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean isAllowedOrigin(String origin) {
        return properties.allowedOrigins().stream()
                .anyMatch(allowed -> allowed.equalsIgnoreCase(origin));
    }

    private boolean isValidSessionToken(HttpServletRequest request) {
        String expected = properties.sessionToken();
        String provided = request.getHeader(SESSION_TOKEN_HEADER);
        if (expected == null || expected.isBlank() || provided == null || provided.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean isLoopbackAddress(String remoteAddr) {
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return false;
        }
        try {
            return InetAddress.getByName(remoteAddr).isLoopbackAddress();
        } catch (UnknownHostException ex) {
            return false;
        }
    }

    private void writeError(
            HttpServletResponse response, HttpStatus status, String code, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        ApiErrorResponse error = new ApiErrorResponse(code, message, Instant.now());
        response.getWriter().write(objectMapper.writeValueAsString(error));
    }
}
