package com.neha.StreamHub.security;

import com.neha.StreamHub.entities.Provider;
import com.neha.StreamHub.entities.RefreshToken;
import com.neha.StreamHub.entities.Role;
import com.neha.StreamHub.entities.User;
import com.neha.StreamHub.repositories.RefreshTokenRepository;
import com.neha.StreamHub.repositories.RoleRepository;
import com.neha.StreamHub.repositories.UserRepository;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class OAuth2SuccessHandler implements AuthenticationSuccessHandler {

    private final Logger logger = LoggerFactory.getLogger(this.getClass());
    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final CookieService cookieService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final RoleRepository roleRepository;

    @Value("${app.auth.frontend.success-redirect}")
    private String frontEndSuccessUrl;

    // Handles successful OAuth2 login and creates authentication tokens.
    @Override
    @Transactional
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {

        OAuth2User oAuth2User = (OAuth2User) authentication.getPrincipal();

        String registrationId = "unknown";
        if (authentication instanceof OAuth2AuthenticationToken token) {
            registrationId = token.getAuthorizedClientRegistrationId();
        }
        logger.info("OAuth2 login via: {}", registrationId);

        User user;

        switch (registrationId) {
            case "google" -> {
                String googleId = oAuth2User.getAttributes().getOrDefault("sub", "").toString();
                String name = oAuth2User.getAttributes().getOrDefault("name", "").toString();
                Object rawEmail = oAuth2User.getAttributes().get("email");
                String email = (rawEmail != null) ? rawEmail.toString().trim().toLowerCase() : "";

                // Rejects Google login when the email or provider ID is missing.
                if (email.isBlank()) {
                    logger.warn("Google login: email not provided.");
                    response.sendRedirect(frontEndSuccessUrl + "?error=email_not_provided");
                    return;
                }

                if (googleId.isBlank()) {
                    logger.warn("Google login: provider ID not provided.");
                    response.sendRedirect(frontEndSuccessUrl + "?error=provider_id_missing");
                    return;
                }

                user = linkOrCreateOAuthUser(email, name, googleId, Provider.GOOGLE);
            }
            case "github" -> {
                String name = oAuth2User.getAttributes().getOrDefault("login", "").toString();
                String githubId = oAuth2User.getAttributes().getOrDefault("id", "").toString();
                Object rawEmail = oAuth2User.getAttributes().get("email");
                String email = (rawEmail != null) ? rawEmail.toString().trim().toLowerCase() : "";

                // Rejects GitHub login when the email or provider ID is missing.
                if (email.isBlank()) {
                    logger.warn("GitHub login: email not provided.");
                    response.sendRedirect(frontEndSuccessUrl + "?error=email_not_provided");
                    return;
                }

                if (githubId.isBlank()) {
                    logger.warn("GitHub login: provider ID not provided.");
                    response.sendRedirect(frontEndSuccessUrl + "?error=provider_id_missing");
                    return;
                }

                user = linkOrCreateOAuthUser(email, name, githubId, Provider.GITHUB);
            }
            default -> {
                throw new RuntimeException("Invalid Registration id");
            }
        }

        // Creates and stores the refresh token.
        String jti = UUID.randomUUID().toString();
        RefreshToken refreshTokenOb = RefreshToken.builder()
                .jti(jti)
                .user(user)
                .revoked(false)
                .expiresAt(Instant.now().plusSeconds(jwtService.getRefreshTtlSeconds()))
                .build();

        refreshTokenRepository.save(refreshTokenOb);

        // Generates access and refresh tokens and attaches the refresh cookie.
        String accessToken = jwtService.generateAccessToken(user);
        String refreshToken = jwtService.generateRefreshToken(user, refreshTokenOb.getJti());
        cookieService.attachRefreshCookie(response, refreshToken, (int) jwtService.getRefreshTtlSeconds());

        // Redirects to the frontend without exposing the access token in the URL.
        response.sendRedirect(frontEndSuccessUrl);
    }

    // Links a verified OAuth identity or creates a separate user account.
    private User linkOrCreateOAuthUser(String email, String name, String providerId, Provider provider) {

        Role role = roleRepository
                .findByName("ROLE_USER")
                .orElseThrow(() -> new RuntimeException("ROLE_USER not found"));

        User existing = userRepository.findByEmailIgnoreCase(email).orElse(null);

        if (existing != null) {
            boolean sameProvider = existing.getProvider() == provider;
            boolean sameProviderId = providerId.equals(existing.getProviderId());

            if (sameProvider && sameProviderId) {
                // Updates the existing account for the same OAuth identity.
                existing.setName(name);
                return userRepository.save(existing);
            }

            if (sameProvider && !sameProviderId) {
                // Prevents linking a different OAuth identity with the same email.
                logger.warn("OAuth login: email {} already linked to a different {} account (providerId mismatch) — "
                        + "creating a separate account", email, provider);
            } else {
                // Prevents linking OAuth identities to local or other-provider accounts.
                logger.warn("OAuth login: email {} already exists with provider {} — not linking, "
                        + "creating a separate account", email, existing.getProvider());
            }
        }

        // Creates a new user with the default user role.
        User newUser = User.builder()
                .email(email)
                .name(name)
                .enable(true)
                .provider(provider)
                .providerId(providerId)
                .build();

        newUser.getRoles().add(role);
        return userRepository.save(newUser);
    }
}