package com.ds.goroute.config.filter;

import com.ds.goroute.config.ApiRequestLimitsProperties;
import com.ds.goroute.config.ApiSecurityErrorResponseWriter;
import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.constant.RequestKeyConstant;
import com.ds.goroute.utils.ErrorMessages;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Stops one signed-in user from taking the whole server: at most
 * {@link ApiRequestLimitsProperties#getMaxRequestsPerMinutePerUser()} requests in a minute that
 * starts with the first of them, counted in memory (the backend runs as one instance).
 *
 * <p>Runs after the security chain, which says who is calling, and after {@link AcceptLanguageFilter},
 * which says in what language to refuse. Operators (the console and its import
 * scripts), internal services and anonymous callers are not counted.
 */
@Component
@Order(3)
@RequiredArgsConstructor
@Slf4j
public class UserRequestRateLimitFilter extends OncePerRequestFilter {

    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final ApiRequestLimitsProperties limits;
    private final ObjectMapper objectMapper;

    private final Cache<UUID, AtomicInteger> requestsInWindow = Caffeine.newBuilder()
            .expireAfterWrite(WINDOW)
            .maximumSize(100_000)
            .build();

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {
        int limit = limits.getMaxRequestsPerMinutePerUser();
        if (limit > 0
                && request.getAttribute(RequestKeyConstant.USER_ID) instanceof UUID userId
                && !isOperator()) {
            int count = requestsInWindow.get(userId, ignored -> new AtomicInteger()).incrementAndGet();
            if (count > limit) {
                if (count == limit + 1) {
                    log.warn("User {} passed {} requests in a minute; last: {} {}",
                            userId, limit, request.getMethod(), request.getRequestURI());
                }
                response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(WINDOW.toSeconds()));
                ApiSecurityErrorResponseWriter.write(objectMapper, request, response,
                        HttpStatus.TOO_MANY_REQUESTS.value(), ErrorConstant.REQUEST_RATE_LIMITED,
                        ErrorMessages.of(ErrorConstant.REQUEST_RATE_LIMITED));
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private static boolean isOperator() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }
}
