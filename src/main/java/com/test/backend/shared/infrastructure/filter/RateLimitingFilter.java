package com.test.backend.shared.infrastructure.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.test.backend.shared.interfaces.rest.resources.ApiErrorResource;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.Refill;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
@Order(1)
public class RateLimitingFilter extends OncePerRequestFilter {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final long capacity;
    private final long refillPerMinute;

    public RateLimitingFilter() {
        this(120, 120);
    }

    @Autowired
    public RateLimitingFilter(
            @Value("${security.rate-limit.capacity:120}") long capacity,
            @Value("${security.rate-limit.refill-per-minute:120}") long refillPerMinute) {
        this.capacity = Math.max(capacity, 1);
        this.refillPerMinute = Math.max(refillPerMinute, 1);
    }

    private Bucket resolveBucket(String key, long bucketCapacity, long bucketRefill) {
        return buckets.computeIfAbsent(key, k -> {
            Bandwidth limit = Bandwidth.classic(bucketCapacity, Refill.greedy(bucketRefill, Duration.ofMinutes(1)));
            return Bucket.builder().addLimit(limit).build();
        });
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (path == null || isExcluded(path) || !path.startsWith("/api/")) {
            filterChain.doFilter(request, response);
            return;
        }

        Bucket bucket;
        if (path.equals("/api/v1/telemetry/ingestion") || path.endsWith("/api/v1/telemetry/ingestion")) {
            String apiKey = request.getHeader("X-Api-Key");
            String key = apiKey != null && !apiKey.isBlank() ? "ingest:" + apiKey : "ingest:ip:" + clientIp(request);
            bucket = resolveBucket(key, 60, 60);
        } else {
            bucket = resolveBucket("ip:" + clientIp(request), capacity, refillPerMinute);
        }

        if (bucket.tryConsume(1)) {
            filterChain.doFilter(request, response);
            return;
        }

        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        var error = new ApiErrorResource(
                HttpStatus.TOO_MANY_REQUESTS.value(),
                HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                "Rate limit exceeded",
                path,
                Instant.now()
        );
        response.getWriter().write(MAPPER.writeValueAsString(error));
    }

    private boolean isExcluded(String path) {
        return path.startsWith("/actuator/")
                || path.startsWith("/swagger/")
                || path.startsWith("/swagger-ui")
                || path.startsWith("/v3/api-docs");
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }
}
