package ai.traceguard.spring;

import ai.traceguard.core.CoreConfig;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** The sidecar's calls carry an Ed25519 signature instead, so they are let through here. */
@Component
@Profile("core")
public class AdminTokenFilter extends OncePerRequestFilter {
    private static final Set<String> SIGNED_CALLS = Set.of("/api/v1/batches", "/api/v1/commits", "/api/v1/pulls/evaluate");

    private final byte[] expected;

    public AdminTokenFilter(CoreConfig config) {
        this.expected = ("Bearer " + config.adminToken()).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        boolean allowed = SIGNED_CALLS.contains(request.getRequestURI())
                || header != null && MessageDigest.isEqual(expected, header.getBytes(StandardCharsets.UTF_8));
        if (allowed) {
            chain.doFilter(request, response);
        } else {
            response.setStatus(401);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":\"Missing or wrong admin token\"}");
        }
    }
}
