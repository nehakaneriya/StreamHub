package com.neha.StreamHub.redis;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public class UserKeyGenerator {

    private static final String USER_CACHE_PREFIX = "user:details:";
    private static final String JWT_BLACKLIST_PREFIX = "jwt:blacklist:";

    // Generates a Redis key for user details.
    public static String getUserCacheKey(String username) {
        return USER_CACHE_PREFIX + username;
    }

    // Generates a Redis blacklist key using the token hash.
    public static String getJwtBlacklistKey(String token) {
        return JWT_BLACKLIST_PREFIX + sha256Hex(token);
    }

    // Generates a safe, one-way token fingerprint for logging.
    public static String tokenFingerprint(String token) {
        if (token == null) {
            return "null";
        }
        return sha256Hex(token).substring(0, 16);
    }

    // Converts a string into its SHA-256 hexadecimal hash.
    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            // Handles the unlikely case where SHA-256 is unavailable.
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}