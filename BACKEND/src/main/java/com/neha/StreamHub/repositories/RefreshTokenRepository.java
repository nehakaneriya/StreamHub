package com.neha.StreamHub.repositories;

import com.neha.StreamHub.entities.RefreshToken;
import com.neha.StreamHub.entities.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    // Finds a refresh token by its unique token ID.
    Optional<RefreshToken> findByJti(String jti);

    // Retrieves all refresh tokens belonging to a user.
    List<RefreshToken> findByUser(User user);

    // Deletes all refresh tokens belonging to a user.
    void deleteByUser(User user);

    // Locks the token record to prevent concurrent updates during refresh.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT rt FROM RefreshToken rt WHERE rt.jti = :jti")
    Optional<RefreshToken> findByJtiForUpdate(@Param("jti") String jti);

    // Revokes all active refresh tokens belonging to a user.
    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE RefreshToken rt SET rt.revoked = true WHERE rt.user.id = :userId AND rt.revoked = false")
    int revokeAllForUser(@Param("userId") UUID userId);
}