package com.neha.StreamHub.services;

import com.neha.StreamHub.dtos.response.AdminDashboardDto;
import com.neha.StreamHub.dtos.common.UserDto;
import com.neha.StreamHub.dtos.response.CategoryStatsDto;
import com.neha.StreamHub.dtos.response.VideoDto;

import java.util.List;
import java.util.UUID;

public interface AdminService {

    // ADMIN: Retrieves dashboard statistics.
    AdminDashboardDto getDashboardStats();

    // ADMIN: Retrieves all registered users.
    List<UserDto> getAllUsers();

    // ADMIN: Retrieves user details by ID.
    UserDto getUserById(UUID userId);

    // ADMIN: Deletes a user account.
    void deleteUser(UUID userId);

    // ADMIN: Deletes a video from the platform.
    void deleteVideo(String videoId);

    // ADMIN: Retrieves all platform videos.
    List<VideoDto> getAllVideos();

    // ADMIN: Assigns admin role to a user.
    void assignAdminRole(UUID userId);

    // ADMIN: Removes admin role and restores USER role.
    void removeAdminRole(UUID userId);

    // ADMIN: Retrieves video statistics for each category.
    List<CategoryStatsDto> getCategoryStats();
}