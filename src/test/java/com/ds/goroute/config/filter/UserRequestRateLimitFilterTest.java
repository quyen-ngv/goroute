package com.ds.goroute.config.filter;

import com.ds.goroute.config.ApiRequestLimitsProperties;
import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.constant.RequestKeyConstant;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UserRequestRateLimitFilterTest {

    private final ApiRequestLimitsProperties limits = new ApiRequestLimitsProperties();
    private final UserRequestRateLimitFilter filter = new UserRequestRateLimitFilter(limits, new ObjectMapper());
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        limits.setMaxRequestsPerMinutePerUser(2);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void refusesOnlyTheUserWhoPassedTheLimit() throws Exception {
        signIn("ROLE_USER");

        assertThat(call(userId).getStatus()).isEqualTo(200);
        assertThat(call(userId).getStatus()).isEqualTo(200);
        MockHttpServletResponse refused = call(userId);

        assertThat(refused.getStatus()).isEqualTo(429);
        assertThat(refused.getHeader("Retry-After")).isEqualTo("60");
        assertThat(refused.getContentAsString()).contains(String.valueOf(ErrorConstant.REQUEST_RATE_LIMITED));
        assertThat(call(UUID.randomUUID()).getStatus()).isEqualTo(200);
    }

    @Test
    void doesNotCountOperatorsGuestsOrAnOffSwitch() throws Exception {
        signIn("ROLE_ADMIN");
        for (int i = 0; i < 5; i++) {
            assertThat(call(userId).getStatus()).isEqualTo(200);
        }
        SecurityContextHolder.clearContext();
        for (int i = 0; i < 5; i++) {
            assertThat(call(null).getStatus()).isEqualTo(200);
        }
        limits.setMaxRequestsPerMinutePerUser(0);
        signIn("ROLE_USER");
        for (int i = 0; i < 5; i++) {
            assertThat(call(userId).getStatus()).isEqualTo(200);
        }
    }

    private void signIn(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                userId.toString(), null, List.of(new SimpleGrantedAuthority(role))));
    }

    private MockHttpServletResponse call(UUID caller) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/api/trips");
        if (caller != null) {
            request.setAttribute(RequestKeyConstant.USER_ID, caller);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
