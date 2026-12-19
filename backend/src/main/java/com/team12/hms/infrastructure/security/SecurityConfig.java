package com.team12.hms.infrastructure.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;
import java.util.Map;
import java.io.IOException;
import java.time.Instant;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final TokenAuthFilter tokenAuthFilter;
    private final ObjectMapper objectMapper;

    public SecurityConfig(TokenAuthFilter tokenAuthFilter, ObjectMapper objectMapper) {
        this.tokenAuthFilter = tokenAuthFilter;
        this.objectMapper = objectMapper;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .cors(org.springframework.security.config.Customizer.withDefaults())
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((req, res, ex) -> writeError(res, 401, "AUTH_UNAUTHORIZED", "Phiên đăng nhập không hợp lệ hoặc đã hết hạn."))
                .accessDeniedHandler((req, res, ex) -> writeError(res, 403, "FORBIDDEN_ACTION", "Bạn không có quyền thực hiện thao tác này.")))
            .authorizeHttpRequests(auth -> auth
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                .requestMatchers(HttpMethod.POST, "/auth/login").permitAll()
                .requestMatchers(HttpMethod.POST, "/auth/logout").authenticated()
                .requestMatchers(HttpMethod.GET, "/auth/me").authenticated()
                .requestMatchers("/auth/users/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET, "/config/**", "/holidays/**", "/service-catalog/**", "/vouchers/**", "/room-types/**")
                    .hasAnyRole("ADMIN", "MANAGER", "RECEPTIONIST")
                .requestMatchers("/config/**", "/holidays/**", "/service-catalog/**").hasRole("ADMIN")
                .requestMatchers("/vouchers/**", "/room-types/*/price").hasRole("MANAGER")
                .requestMatchers(HttpMethod.GET, "/rooms/**").authenticated()
                .requestMatchers(HttpMethod.POST, "/room-types").hasRole("MANAGER")
                .requestMatchers("/rooms/**", "/room-types/**").hasAnyRole("ADMIN", "MANAGER")
                .requestMatchers("/reservations/**", "/invoices/**").hasAnyRole("MANAGER", "RECEPTIONIST")
                .requestMatchers(HttpMethod.GET, "/cleaning-tasks").hasAnyRole("MANAGER", "RECEPTIONIST", "HOUSEKEEPER")
                .requestMatchers(HttpMethod.GET, "/cleaning-tasks/housekeepers").hasAnyRole("MANAGER", "RECEPTIONIST")
                .requestMatchers(HttpMethod.PATCH, "/cleaning-tasks/*/status").hasRole("HOUSEKEEPER")
                .requestMatchers(HttpMethod.PATCH, "/cleaning-tasks/*/assignee").hasAnyRole("MANAGER", "RECEPTIONIST")
                .requestMatchers(HttpMethod.GET, "/reports/room-status", "/reports/today-operations")
                    .hasAnyRole("ADMIN", "MANAGER", "RECEPTIONIST")
                .requestMatchers(HttpMethod.GET, "/reports/**").hasAnyRole("ADMIN", "MANAGER")
                .anyRequest().denyAll()
            )
            .addFilterBefore(tokenAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    private void writeError(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        objectMapper.writeValue(response.getOutputStream(), Map.of(
                "status", status, "error", status == 401 ? "Unauthorized" : "Forbidden",
                "code", code, "message", message, "timestamp", Instant.now().toString()
        ));
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @org.springframework.beans.factory.annotation.Value("${hms.cors.allowed-origins:http://localhost:5173,http://127.0.0.1:5173,http://localhost:4173}") List<String> allowedOrigins) {
        // allowCredentials(true) không được đi cùng origin "*": chỉ liệt kê đúng domain frontend dev/staging/production
        // qua HMS_CORS_ALLOWED_ORIGINS (hms.cors.allowed-origins), phân tách bằng dấu phẩy.
        List<String> origins = allowedOrigins.stream().map(String::trim).filter(o -> !o.isEmpty()).toList();
        if (origins.contains("*")) {
            throw new IllegalStateException("hms.cors.allowed-origins không được chứa \"*\" khi bật credentials");
        }
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "Accept"));
        config.setExposedHeaders(List.of("Idempotency-Replayed"));
        config.setMaxAge(3600L);
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }
}
