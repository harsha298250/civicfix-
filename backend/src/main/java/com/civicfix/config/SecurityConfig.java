package com.civicfix.config;

import com.civicfix.auth.firebase.FirebaseAuthenticationFilter;
import com.civicfix.security.CustomUserDetailsService;
import com.civicfix.security.RestAccessDeniedHandler;
import com.civicfix.security.RestAuthenticationEntryPoint;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final CustomUserDetailsService userDetailsService;
    private final RestAuthenticationEntryPoint authenticationEntryPoint;
    private final RestAccessDeniedHandler accessDeniedHandler;
    private final FirebaseAuthenticationFilter firebaseAuthenticationFilter;

    @Value("${civicfix.cors.allowed-origins:http://localhost:5173}")
    private String allowedOrigins;

    public SecurityConfig(CustomUserDetailsService userDetailsService,
                          RestAuthenticationEntryPoint authenticationEntryPoint,
                          RestAccessDeniedHandler accessDeniedHandler,
                          FirebaseAuthenticationFilter firebaseAuthenticationFilter) {
        this.userDetailsService = userDetailsService;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
        this.firebaseAuthenticationFilter = firebaseAuthenticationFilter;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    @Bean
    public DaoAuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider();
        authProvider.setUserDetailsService(userDetailsService);
        authProvider.setPasswordEncoder(passwordEncoder());
        return authProvider;
    }

    @Bean
    public SessionRegistry sessionRegistry() {
        return new SessionRegistryImpl();
    }

    @Bean
    public HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        CsrfTokenRequestAttributeHandler requestHandler = new CsrfTokenRequestAttributeHandler();
        requestHandler.setCsrfRequestAttributeName(null);

        http
            .headers(headers -> {
                headers.referrerPolicy(referrer -> referrer
                    .policy(org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)
                );
                headers.frameOptions(frame -> frame.deny());
                headers.contentTypeOptions(org.springframework.security.config.Customizer.withDefaults());
                headers.httpStrictTransportSecurity(hsts -> hsts
                    .includeSubDomains(true)
                    .maxAgeInSeconds(31536000)
                );
                headers.permissionsPolicy(permissions -> permissions
                    .policy("camera=(self), microphone=(), geolocation=(self)")
                );
                headers.contentSecurityPolicy(csp -> csp
                    .policyDirectives("default-src 'self'; " +
                        "script-src 'self'; " +
                        "style-src 'self' 'unsafe-inline'; " +
                        "img-src 'self' data: blob: https://*.tile.openstreetmap.org https://images.unsplash.com; " +
                        "connect-src 'self' https://*.tile.openstreetmap.org https://identitytoolkit.googleapis.com https://securetoken.googleapis.com; " +
                        "font-src 'self' data:; " +
                        "frame-ancestors 'none'; " +
                        "object-src 'none'; " +
                        "base-uri 'self';")
                );
            })
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            // Cookie-based CSRF protection with readable XSRF-TOKEN for cookie-session SPA;
            // requests carrying a verified stateless Authorization: Bearer <token> header are exempt per OWASP JWT guidance
            .csrf(csrf -> csrf
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .csrfTokenRequestHandler(requestHandler)
                .ignoringRequestMatchers("/api/auth/login", "/api/auth/google", "/api/auth/register", "/api/auth/verify-email", "/api/auth/resend-verification", "/api/auth/forgot-password", "/api/auth/reset-password", "/api/auth/staff-activation/**", "/api/auth/firebase/session", "/api/webhooks/**", "/api/health", "/actuator/**")
                .ignoringRequestMatchers(request -> {
                    if (Boolean.TRUE.equals(request.getAttribute(FirebaseAuthenticationFilter.BEARER_AUTH_SUCCESS_ATTR))) {
                        return true;
                    }
                    String authHeader = request.getHeader("Authorization");
                    return authHeader != null && authHeader.startsWith("Bearer ")
                            && request.getSession(false) == null
                            && org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication() != null;
                })
            )
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(authenticationEntryPoint)
                .accessDeniedHandler(accessDeniedHandler)
            )
            .sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                .maximumSessions(2)
                .sessionRegistry(sessionRegistry())
            )
            .authorizeHttpRequests(auth -> auth
                // Public Health & Pre-flight
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                .requestMatchers("/api/health", "/actuator/health", "/actuator/info").permitAll()

                // Public Webhooks
                .requestMatchers(HttpMethod.POST, "/api/webhooks/**").permitAll()

                // Public Authentication & Password Recovery & Staff Activation & Firebase Auth & Google Auth & CSRF Token
                .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/google", "/api/auth/register", "/api/auth/verify-email", "/api/auth/resend-verification", "/api/auth/forgot-password", "/api/auth/reset-password", "/api/auth/firebase/session").permitAll()
                .requestMatchers("/api/auth/staff-activation/**").permitAll()

                // Authenticated User Session operations
                .requestMatchers("/api/auth/me", "/api/auth/logout").authenticated()

                // Role-Specific Workspaces
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .requestMatchers("/api/officer/workers", "/api/officer/analytics/**").hasAnyRole("OFFICER", "SUPERVISOR", "ADMIN")
                .requestMatchers("/api/officer/**").hasAnyRole("OFFICER", "ADMIN")
                .requestMatchers("/api/supervisor/**").hasAnyRole("SUPERVISOR", "ADMIN")
                // Public Sanitized Complaint GIS Map Feed & GIS Services & Public Transparency Trust Scores & Features
                .requestMatchers(HttpMethod.GET, "/api/complaints/public/map").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/complaints/public/nearby").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/complaints/public/trust").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/complaints/*/receipt/verify").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/gis/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/public/**").permitAll()

                // Complaints: accessible by authenticated users with fine-grained service-layer ownership checks
                .requestMatchers("/api/complaints/**").authenticated()

                // In-App Notifications: strictly accessible by authenticated users with tenant-isolated ownership
                .requestMatchers("/api/notifications/**").authenticated()

                .anyRequest().authenticated()
            );

        http.authenticationProvider(authenticationProvider());
        http.addFilterBefore(firebaseAuthenticationFilter, org.springframework.security.web.csrf.CsrfFilter.class);
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-XSRF-TOKEN", "X-Requested-With", "Accept"));
        config.setExposedHeaders(List.of("X-XSRF-TOKEN", "Set-Cookie", "Retry-After"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
