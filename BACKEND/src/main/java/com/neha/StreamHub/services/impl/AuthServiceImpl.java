package com.neha.StreamHub.services.impl;

import com.neha.StreamHub.cache.UserCacheService;
import com.neha.StreamHub.dtos.common.UserDto;
import com.neha.StreamHub.entities.User;
import com.neha.StreamHub.exception.BadRequestException;
import com.neha.StreamHub.repositories.UserRepository;
import com.neha.StreamHub.services.AuthService;
import com.neha.StreamHub.services.MailService;
import com.neha.StreamHub.services.OtpService;
import com.neha.StreamHub.services.UserService;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@AllArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserService userService;
    private final OtpService otpService;
    private final MailService mailService;
    private final UserRepository userRepository;
    private final UserCacheService userCacheService;

    // Registers a pending user and sends an email verification OTP.
    @Override
    public UserDto registerUser(UserDto userDto) {

        // Creates the account in a disabled state until email verification.
        UserDto created = userService.createPendingUser(userDto);

        // Generates and stores the OTP before sending the verification email.
        String otp = otpService.generateAndStore(created.getEmail());
        try {
            mailService.sendOtpEmail(created.getEmail(), created.getName(), otp);
        } catch (Exception e) {
            // Clears the stored OTP if email delivery fails.
            otpService.clear(created.getEmail());
            throw e;
        }

        return created;
    }

    // Cancels an unverified registration after validating the email OTP.
    @Override
    public void cancelRegistration(String email, String otp) {
        if (email == null || email.isBlank()) {
            throw new BadRequestException("Email is required");
        }
        if (otp == null || otp.isBlank()) {
            throw new BadRequestException("OTP is required");
        }

        String cleanEmail = email.trim();

        // Verifies email ownership before allowing account deletion.
        if (!otpService.verify(cleanEmail, otp)) {
            throw new BadRequestException("Invalid or expired OTP. Please try again.");
        }

        userRepository.findByEmailIgnoreCase(cleanEmail)
                .ifPresent(user -> {
                    if (user.isEnable()) {
                        throw new BadRequestException("Cannot cancel registration for an already verified user");
                    }
                    userRepository.delete(user);
                    if (user.getId() != null) {
                        userCacheService.evictUserCache(user.getId().toString());
                    }
                });
    }
}