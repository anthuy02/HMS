package com.team12.hms.infrastructure.security;

import com.team12.hms.application.port.out.UserPort;
import com.team12.hms.domain.common.ClockProvider;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@Component
public class TokenAuthFilter extends OncePerRequestFilter {
    private final UserPort userPort;
    private final ClockProvider clockProvider;

    public TokenAuthFilter(UserPort userPort, ClockProvider clockProvider) {
        this.userPort = userPort;
        this.clockProvider = clockProvider;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        UUID token = bearerToken(authorization);
        if (token != null) {
            userPort.findActiveByToken(token, clockProvider.now()).ifPresent(user -> {
                var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()));
                var authentication = UsernamePasswordAuthenticationToken.authenticated(user, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(authentication);
            });
        }
        chain.doFilter(request, response);
    }

    private static UUID bearerToken(String value) {
        if (value == null || !value.regionMatches(true, 0, "Bearer ", 0, 7)) return null;
        String candidate = value.substring(7).trim();
        try {
            UUID parsed = UUID.fromString(candidate);
            return parsed.toString().equalsIgnoreCase(candidate) ? parsed : null;
        } catch (IllegalArgumentException invalidToken) {
            return null;
        }
    }
}
