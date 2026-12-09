package com.team12.hms.infrastructure.security;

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

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final TokenAuthFilter tokenAuthFilter;

    public SecurityConfig(TokenAuthFilter tokenAuthFilter) {
        this.tokenAuthFilter = tokenAuthFilter;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // Preflight OPTIONS requests
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()

                // Public auth endpoints
                .requestMatchers("/auth/login", "/auth/logout").permitAll()
                .requestMatchers("/api/auth/login", "/api/auth/logout").permitAll()

                // Admin-only management endpoints (F01, F07)
                .requestMatchers("/auth/users/**", "/api/auth/users/**").hasRole("ADMIN")
                .requestMatchers("/config/**", "/api/config/**").hasRole("ADMIN")

                // Manager & Admin executive reports (BR-124: RECEPTIONIST forbidden 403)
                .requestMatchers("/reports/revenue", "/api/reports/revenue").hasAnyRole("ADMIN", "MANAGER")

                .requestMatchers(HttpMethod.GET, "/cleaning-tasks", "/api/cleaning-tasks")
                    .hasAnyRole("HOUSEKEEPER", "ADMIN", "MANAGER", "RECEPTIONIST")
                .requestMatchers(HttpMethod.PATCH, "/cleaning-tasks/*/status", "/api/cleaning-tasks/*/status")
                    .hasRole("HOUSEKEEPER")
                .anyRequest().hasAnyRole("ADMIN", "MANAGER", "RECEPTIONIST")
            )
            .addFilterBefore(tokenAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(List.of("*"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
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
