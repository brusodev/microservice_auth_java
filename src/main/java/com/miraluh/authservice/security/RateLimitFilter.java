package com.miraluh.authservice.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miraluh.authservice.exception.ApiError;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Set<String> LIMITED_PATHS = Set.of(
            "/api/auth/login",
            "/api/auth/register",
            "/api/auth/forgot-password"
    );

    // Decodes %-escapes and strips path params, so the limiter matches the same
    // path Spring MVC routes on. Prevents bypass via e.g. POST /api/auth/%6Cogin.
    private static final UrlPathHelper PATH_HELPER = UrlPathHelper.defaultInstance;

    private final ProxyManager<byte[]> proxyManager;
    private final ObjectMapper objectMapper;
    private final String keyPrefix;
    private final boolean trustForwardedFor;
    private final BucketConfiguration bucketConfiguration;

    public RateLimitFilter(
            ProxyManager<byte[]> proxyManager,
            ObjectMapper objectMapper,
            @Value("${app.rate-limit.key-prefix}") String keyPrefix,
            @Value("${app.rate-limit.capacity}") long capacity,
            @Value("${app.rate-limit.refill-period}") Duration refillPeriod,
            @Value("${app.rate-limit.trust-forwarded-for}") boolean trustForwardedFor
    ) {
        this.proxyManager = proxyManager;
        this.objectMapper = objectMapper;
        this.keyPrefix = keyPrefix;
        this.trustForwardedFor = trustForwardedFor;
        this.bucketConfiguration = BucketConfiguration.builder()
                .addLimit(limit -> limit.capacity(capacity).refillGreedy(capacity, refillPeriod))
                .build();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !("POST".equals(request.getMethod())
                && LIMITED_PATHS.contains(PATH_HELPER.getPathWithinApplication(request)));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = PATH_HELPER.getPathWithinApplication(request);
        String key = keyPrefix + ":" + path + ":" + clientIp(request);
        ConsumptionProbe probe = proxyManager
                .builder()
                .build(key.getBytes(StandardCharsets.UTF_8), () -> bucketConfiguration)
                .tryConsumeAndReturnRemaining(1);

        if (probe.isConsumed()) {
            filterChain.doFilter(request, response);
            return;
        }

        long retryAfterSeconds = Duration.ofNanos(probe.getNanosToWaitForRefill()).toSeconds() + 1;
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        ApiError error = ApiError.of(429, "Too Many Requests",
                "Rate limit exceeded. Try again in " + retryAfterSeconds + "s.", request.getRequestURI());
        objectMapper.writeValue(response.getWriter(), error);
    }

    private String clientIp(HttpServletRequest request) {
        // Only trust X-Forwarded-For when a known reverse proxy sets it. Otherwise any
        // client can forge the header and get a fresh bucket per request, defeating the limit.
        if (trustForwardedFor) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return forwarded.split(",")[0].trim();
            }
        }
        return request.getRemoteAddr();
    }
}
