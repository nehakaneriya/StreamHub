package com.neha.StreamHub.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neha.StreamHub.dtos.response.ApiError;
import com.neha.StreamHub.repositories.RoleRepository;
import com.neha.StreamHub.security.JwtAuthenticationFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
public class SecurityConfig {

    private final Logger logger = LoggerFactory.getLogger(SecurityConfig.class);

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final AuthenticationSuccessHandler successHandler;
    private final ObjectMapper objectMapper;

    @Value("${app.auth.frontend.failure-redirect}")
    private String frontEndFailureUrl;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter, AuthenticationSuccessHandler successHandler, ObjectMapper objectMapper) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.successHandler = successHandler;
        this.objectMapper = objectMapper;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {

        http.csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth

                        // Allows public authentication endpoints.
                        .requestMatchers(AppConstants.AUTH_PUBLIC_URLS).permitAll()

                        // Allows public health checks.
                        .requestMatchers(HttpMethod.GET, "/api/v1/health").permitAll()

                        // Allows development endpoints.
                        .requestMatchers("/api/v1/dev/**").permitAll()

                        // Allows public comment reads; restricts comment creation and deletion.
                        .requestMatchers(HttpMethod.GET, AppConstants.COMMENTS_GET_PATTERN).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/videos/*/comments")
                        .hasAnyRole(AppConstants.USER_ROLE, AppConstants.ADMIN_ROLE)
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/comments/*")
                        .hasAnyRole(AppConstants.USER_ROLE, AppConstants.ADMIN_ROLE)

                        // Requires authentication for the current-user endpoint.
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/me")
                        .hasAnyRole(AppConstants.USER_ROLE, AppConstants.ADMIN_ROLE)

                        // ADMIN: Restricts admin endpoints to administrators.
                        .requestMatchers(AppConstants.AUTH_ADMIN_URLS)
                        .hasRole(AppConstants.ADMIN_ROLE)

                        // Requires authentication to access the user's uploaded videos.
                        .requestMatchers(HttpMethod.GET, "/api/v1/videos/my-videos")
                        .hasAnyRole(AppConstants.USER_ROLE, AppConstants.ADMIN_ROLE)

                        // Requires authentication for video write operations.
                        .requestMatchers(HttpMethod.POST, "/api/v1/videos")
                        .hasAnyRole(AppConstants.USER_ROLE, AppConstants.ADMIN_ROLE)
                        .requestMatchers(HttpMethod.PUT, "/api/v1/videos/**")
                        .hasAnyRole(AppConstants.USER_ROLE, AppConstants.ADMIN_ROLE)
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/videos/**")
                        .hasAnyRole(AppConstants.USER_ROLE, AppConstants.ADMIN_ROLE)
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/videos/**")
                        .hasAnyRole(AppConstants.USER_ROLE, AppConstants.ADMIN_ROLE)

                        // Allows public view tracking with controller-level rate limiting.
                        .requestMatchers(HttpMethod.POST, "/api/v1/videos/*/view")
                        .permitAll()

                        // Allows public video and streaming requests.
                        .requestMatchers(HttpMethod.GET, "/api/v1/videos").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/videos/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/videos/user/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/videos/stream/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/videos/*/master.m3u8").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/videos/*/thumbnail.jpg").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/videos/*/*/playlist.m3u8").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/videos/*/*/*.ts").permitAll()

                        // Requires authentication for user email lookup.
                        .requestMatchers(HttpMethod.GET, "/api/v1/users/email/**")
                        .hasAnyRole(AppConstants.USER_ROLE, AppConstants.ADMIN_ROLE)

                        // ADMIN: Restricts user listing and ID lookup to administrators.
                        .requestMatchers(HttpMethod.GET, "/api/v1/users", "/api/v1/users/*")
                        .hasRole(AppConstants.ADMIN_ROLE)

                        // Requires authentication; the controller verifies profile ownership.
                        .requestMatchers(HttpMethod.PUT, "/api/v1/users/**")
                        .hasAnyRole(AppConstants.USER_ROLE, AppConstants.ADMIN_ROLE)

                        // Requires authentication; the controller verifies account ownership.
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/users/**")
                        .hasAnyRole(AppConstants.USER_ROLE, AppConstants.ADMIN_ROLE)

                        // Requires authentication to submit feedback.
                        .requestMatchers(HttpMethod.POST, "/api/v1/feedback")
                        .hasAnyRole(AppConstants.USER_ROLE, AppConstants.ADMIN_ROLE)

                        // Requires authentication for all remaining endpoints.
                        .anyRequest().authenticated()
                )

                .oauth2Login(oauth2 -> oauth2
                        .successHandler(successHandler)
                        .failureHandler((req, res, ex) -> {
                            logger.error("OAuth2 login failed: {}", ex.getMessage());
                            // Redirects failed OAuth2 logins to the frontend.
                            res.sendRedirect(frontEndFailureUrl + "?error=" + ex.getMessage());
                        })
                        .authorizationEndpoint(auth ->
                                auth.authorizationRequestRepository(
                                        new org.springframework.security.oauth2.client.web
                                                .HttpSessionOAuth2AuthorizationRequestRepository()
                                )
                        )
                )
                .logout(AbstractHttpConfigurer::disable)
                .exceptionHandling(ex -> ex.authenticationEntryPoint((request, response, e) -> {
                                    response.setStatus(401);
                                    response.setContentType("application/json");

                                    String message = "Unauthorized Access !" + e.getMessage();
                                    String error = (String) request.getAttribute("error");
                                    if (error != null) {
                                        message = error;
                                    }

                                    var apiError = ApiError.of(HttpStatus.UNAUTHORIZED.value(), "Unauthorized Access", message, request.getRequestURI(), true);
                                    response.setContentType("application/json;charset=UTF-8");
                                    response.getWriter().write(objectMapper.writeValueAsString(apiError));
                                })
                                .accessDeniedHandler((request, response, accessDeniedException) -> {

                                    response.setStatus(403);
                                    response.setContentType("application/json");
                                    String message = accessDeniedException.getMessage();
                                    String error = (String) request.getAttribute("error");
                                    if (error != null) {
                                        message = error;
                                    }

                                    var apiError = ApiError.of(
                                            HttpStatus.FORBIDDEN.value(),
                                            "Access Denied",
                                            accessDeniedException.getMessage(),
                                            request.getRequestURI(),
                                            true
                                    );
                                    response.setContentType("application/json;charset=UTF-8");
                                    response.getWriter().write(objectMapper.writeValueAsString(apiError));
                                })
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    // Configures BCrypt password hashing.
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    // Exposes the authentication manager.
    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    // Configures allowed CORS origins, methods, headers, and credentials.
    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.front-end-url}") String corsUrls
    ) {
        // Validates configured origins and rejects wildcard origins.
        List<String> origins = Arrays.stream(corsUrls.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .peek(origin -> {
                    if ("*".equals(origin)) {
                        throw new IllegalStateException(
                                "CORS origin '*' is not allowed when credentials are enabled. "
                                        + "Set app.cors.front-end-url to explicit origins.");
                    }
                    if (!origin.startsWith("http://") && !origin.startsWith("https://")) {
                        throw new IllegalStateException(
                                "Invalid CORS origin '" + origin + "' — must start with http:// or https://");
                    }
                })
                .toList();

        if (origins.isEmpty()) {
            throw new IllegalStateException(
                    "No CORS origins configured. Set app.cors.front-end-url (e.g. http://localhost:1304).");
        }

        var config = new CorsConfiguration();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "DELETE", "PUT", "OPTIONS", "PATCH", "HEAD"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Refresh-Token", "X-Requested-With"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}