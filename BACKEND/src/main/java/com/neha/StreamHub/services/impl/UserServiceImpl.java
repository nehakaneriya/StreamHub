package com.neha.StreamHub.services.impl;

import com.neha.StreamHub.cache.UserCacheService;
import com.neha.StreamHub.config.AppConstants;
import com.neha.StreamHub.dtos.common.UserDto;
import com.neha.StreamHub.entities.Provider;
import com.neha.StreamHub.entities.Role;
import com.neha.StreamHub.entities.User;
import com.neha.StreamHub.entities.Video;
import com.neha.StreamHub.exception.ResourceNotFoundException;
import com.neha.StreamHub.helper.UserHelper;
import com.neha.StreamHub.repositories.RefreshTokenRepository;
import com.neha.StreamHub.repositories.RoleRepository;
import com.neha.StreamHub.repositories.UserRepository;
import com.neha.StreamHub.services.UserService;
import com.neha.StreamHub.services.VideoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserServiceImpl implements UserService {

    // The Maximum number of users returned in a single listing.
    private static final int MAX_USER_LIST_SIZE = 1000;

    private final UserRepository userRepository;
    private final ModelMapper modelMapper;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserCacheService userCacheService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final VideoService videoService;

    // Enforces the password policy during registration and password changes.
    private void validatePassword(String password) {
        if (password.length() < 6) {
            throw new IllegalArgumentException("Password must be at least 6 characters long");
        }
        if (!password.matches(".*[A-Za-z].*")) {
            throw new IllegalArgumentException("Password must contain at least one letter");
        }
        if (!password.matches(".*\\d.*")) {
            throw new IllegalArgumentException("Password must contain at least one number");
        }
        if (!password.matches(".*[^A-Za-z0-9].*")) {
            throw new IllegalArgumentException("Password must contain at least one special character");
        }
    }

    @Override
    public UserDto createUser(UserDto userDto) {
        return createUserInternal(userDto, true);
    }

    @Override
    public UserDto createPendingUser(UserDto userDto) {
        return createUserInternal(userDto, false);
    }

    private UserDto createUserInternal(UserDto userDto, boolean enable) {
        if (userDto.getEmail() == null || userDto.getEmail().isBlank()) {
            throw new IllegalArgumentException("Email is Required");
        }
        if (userDto.getPassword() == null || userDto.getPassword().isBlank()) {
            throw new IllegalArgumentException("Password is Required");
        }

        // Validate the password before creating the account.
        validatePassword(userDto.getPassword());

        // Normalize email addresses to prevent duplicate accounts with different casing.
        String cleanEmail = userDto.getEmail().trim().toLowerCase();
        Optional<User> existingUserOpt = userRepository.findByEmailIgnoreCase(cleanEmail);

        if (existingUserOpt.isPresent()) {
            User existingUser = existingUserOpt.get();

            if (existingUser.isEnable()) {
                throw new IllegalArgumentException("Email already exists");
            }

            // Update an existing account that is pending verification.
            existingUser.setName(userDto.getName());
            existingUser.setPassword(passwordEncoder.encode(userDto.getPassword()));
            existingUser.setProvider(userDto.getProvider() != null ? userDto.getProvider() : Provider.LOCAL);
            existingUser.setEnable(enable);

            User savedUser = userRepository.save(existingUser);
            return modelMapper.map(savedUser, UserDto.class);
        }

        User user = modelMapper.map(userDto, User.class);
        user.setEmail(cleanEmail);
        user.setProvider(userDto.getProvider() != null ? userDto.getProvider() : Provider.LOCAL);

        user.setPassword(
                passwordEncoder.encode(userDto.getPassword())
        );

        // Keep the account disabled until email verification is completed.
        user.setEnable(enable);

        // Assign the default user role.
        Role role = roleRepository
                .findByName("ROLE_" + AppConstants.USER_ROLE)
                .orElseThrow(() -> new RuntimeException("Default role not found"));

        user.getRoles().add(role);
        User savedUser = userRepository.save(user);

        return modelMapper.map(savedUser, UserDto.class);
    }

    @Override
    @Transactional(readOnly = true)
    public Iterable<UserDto> getAllUsers() {

        // Limit the result size to prevent excessive memory usage.
        return userRepository.findAll(PageRequest.of(0, MAX_USER_LIST_SIZE))
                .getContent()
                .stream()
                .map(user -> modelMapper.map(user, UserDto.class))
                .toList();
    }

    @Override
    public UserDto getUserByEmail(String email) {

        User user = userRepository
                .findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with given email id"));

        return modelMapper.map(user, UserDto.class);
    }

    @Override
    public UserDto getUserById(String userId) {
        User user = userRepository.findById(UserHelper.parseUUID(userId))
                .orElseThrow(() -> new ResourceNotFoundException("User not found with the given id"));

        return modelMapper.map(user, UserDto.class);
    }

    @Override
    public UserDto updateUser(UserDto userDto, String userId) {
        UUID uId = UserHelper.parseUUID(userId);

        User existingUser = userRepository
                .findById(uId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with the given id"));

        // Update the name when a new value is provided.
        if (userDto.getName() != null && !userDto.getName().isBlank()) {
            existingUser.setName(userDto.getName().trim());
        }

        if (userDto.getPassword() != null && !userDto.getPassword().isBlank()) {

            // Require the current password before allowing a password change.
            if (userDto.getCurrentPassword() == null || userDto.getCurrentPassword().isBlank()) {
                throw new IllegalArgumentException("Current password is required to change the password");
            }

            if (!passwordEncoder.matches(userDto.getCurrentPassword(), existingUser.getPassword())) {
                throw new IllegalArgumentException("Current password is incorrect");
            }

            // Apply the same password policy used during registration.
            validatePassword(userDto.getPassword());

            if (passwordEncoder.matches(userDto.getPassword(), existingUser.getPassword())) {
                throw new IllegalArgumentException("New password must be different from the current password");
            }

            existingUser.setPassword(passwordEncoder.encode(userDto.getPassword()));

            // Revoke all refresh tokens to sign out other active sessions.
            refreshTokenRepository.deleteByUser(existingUser);
        }

        existingUser.setUpdatedAt(Instant.now());
        User updatedUser = userRepository.save(existingUser);

        userCacheService.evictUserCache(updatedUser.getId().toString());

        return modelMapper.map(updatedUser, UserDto.class);
    }

    @Override
    @Transactional
    public void deleteUser(String userId) {

        UUID uId = UserHelper.parseUUID(userId);
        User user = userRepository.findById(uId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with the given id"));

        // Revoke refresh tokens to prevent further token generation.
        refreshTokenRepository.deleteByUser(user);

        // Remove cached user data to prevent stale authentication.
        userCacheService.evictUserCache(userId);

        // Delete the user's video files along with their database records.
        if (user.getVideos() != null) {
            for (Video video : new ArrayList<>(user.getVideos())) {
                try {
                    videoService.delete(video.getVideoId());
                } catch (Exception e) {
                    log.warn("Could not delete video files for videoId: {} — {}", video.getVideoId(), e.getMessage());
                }
            }
        }

        userRepository.delete(user);
    }
}