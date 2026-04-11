package com.logmanager.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Security configuration.
 *
 * WHY: Without this, anyone on the network can download files, tail logs, or
 * deploy JARs to your 100 client servers. That's obviously unacceptable.
 *
 * WHAT WE DO: Simple HTTP Basic auth. Every API call must include an
 * Authorization header with username + password (configured in application.yml).
 * The browser login popup handles this automatically.
 *
 * FUTURE: When you need per-user roles (e.g. "ClientA team can only see ClientA"),
 * replace this with a JWT-based setup backed by a user database.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            // Require authentication for every request
            .authorizeHttpRequests(auth -> auth
                // Actuator health check is public so load balancers can poll it
                .requestMatchers("/actuator/health").permitAll()
                // Everything else requires a valid login
                .anyRequest().authenticated()
            )
            // Use HTTP Basic (browser shows a login popup; curl uses -u user:pass)
            .httpBasic(Customizer.withDefaults())
            // Disable CSRF because this is a REST API, not a browser form app.
            // CSRF tokens only matter for form submissions — REST clients send
            // credentials in the Authorization header instead.
            .csrf(csrf -> csrf.disable());

        return http.build();
    }
}
