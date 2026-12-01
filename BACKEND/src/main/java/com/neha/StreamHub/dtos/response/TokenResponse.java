package com.neha.StreamHub.dtos.response;

import com.neha.StreamHub.dtos.common.UserDto;

// Holds authentication tokens and user details.
public record TokenResponse(
        String accessToken,
        String refreshToken,
        long expiresIn,
        String tokenType,
        UserDto user
) {

    // Creates a token response with the Bearer token type.
    public static TokenResponse of(String accessToken, String refreshToken, long expiresIn, UserDto user) {
        return new TokenResponse(accessToken, refreshToken, expiresIn, "Bearer", user);
    }
}