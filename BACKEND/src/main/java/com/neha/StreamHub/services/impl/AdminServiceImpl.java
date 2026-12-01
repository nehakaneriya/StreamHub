package com.neha.StreamHub.services.impl;

import com.neha.StreamHub.config.AppConstants;
import com.neha.StreamHub.cache.UserCacheService;
import com.neha.StreamHub.dtos.response.AdminDashboardDto;
import com.neha.StreamHub.dtos.common.UserDto;
import com.neha.StreamHub.dtos.response.CategoryStatsDto;
import com.neha.StreamHub.dtos.response.VideoDto;
import com.neha.StreamHub.entities.Category;
import com.neha.StreamHub.entities.Role;
import com.neha.StreamHub.entities.User;
import com.neha.StreamHub.entities.Video;
import com.neha.StreamHub.exception.ResourceNotFoundException;
import com.neha.StreamHub.repositories.CategoryRepository;
import com.neha.StreamHub.repositories.CommentRepository;
import com.neha.StreamHub.repositories.RefreshTokenRepository;
import com.neha.StreamHub.repositories.RoleRepository;
import com.neha.StreamHub.repositories.UserRepository;
import com.neha.StreamHub.repositories.VideoRepository;
import com.neha.StreamHub.services.AdminService;
import com.neha.StreamHub.services.VideoService;
import lombok.RequiredArgsConstructor;
import org.modelmapper.ModelMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AdminServiceImpl implements AdminService {

    // Maximum number of records returned in admin listings.
    private static final int MAX_ADMIN_LIST_SIZE = 1000;

    private final Logger logger = LoggerFactory.getLogger(AdminServiceImpl.class);
    private final UserRepository userRepository;
    private final VideoRepository videoRepository;
    private final RoleRepository roleRepository;
    private final ModelMapper modelMapper;
    private final VideoService videoService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final CommentRepository commentRepository;
    private final CategoryRepository categoryRepository;
    private final UserCacheService userCacheService;

    // ADMIN: Retrieves dashboard statistics using database count queries.
    @Override
    public AdminDashboardDto getDashboardStats() {

        long totalUsers = userRepository.count();
        long totalVideos = videoRepository.count();
        long activeUsers = userRepository.countByEnableTrue();
        long adminsCount = userRepository.countByRoles_Name("ROLE_" + AppConstants.ADMIN_ROLE);

        return AdminDashboardDto.builder()
                .totalUsers(totalUsers)
                .totalVideos(totalVideos)
                .activeUsers(activeUsers)
                .adminsCount(adminsCount)
                .timestamp(Instant.now())
                .build();
    }

    // ADMIN: Retrieves a limited list of users.
    @Override
    public List<UserDto> getAllUsers() {
        return userRepository.findAll(PageRequest.of(0, MAX_ADMIN_LIST_SIZE))
                .getContent()
                .stream()
                .map(user -> modelMapper.map(user, UserDto.class))
                .collect(Collectors.toList());
    }

    // ADMIN: Retrieves a user by their ID.
    @Override
    public UserDto getUserById(UUID userId) {

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("User not found")
                );

        return modelMapper.map(user, UserDto.class);
    }

    // ADMIN: Deletes a user and cleans up their videos, tokens, and cache.
    @Override
    @Transactional
    public void deleteUser(UUID userId) {

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("User not found")
                );

        // Deletes the user's video files and HLS files.
        List<Video> userVideos = user.getVideos();
        if (userVideos != null && !userVideos.isEmpty()) {
            for (Video video : userVideos) {
                try {
                    videoService.delete(video.getVideoId());
                } catch (Exception e) {
                    logger.warn("Could not delete video files for videoId: {} — {}", video.getVideoId(), e.getMessage());
                }
            }
        }

        // Removes all refresh tokens associated with the user.
        refreshTokenRepository.deleteByUser(user);

        // Invalidates cached user data to prevent stale authentication.
        userCacheService.evictUserCache(userId.toString());

        // Deletes the user and associated database records.
        userRepository.delete(user);
    }

    // ADMIN: Assigns the administrator role to a user.
    @Override
    @Transactional
    public void assignAdminRole(UUID userId) {

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("User not found")
                );

        Role adminRole = roleRepository
                .findByName("ROLE_" + AppConstants.ADMIN_ROLE)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Admin role not found")
                );

        if (!user.getRoles().contains(adminRole)) {
            user.getRoles().add(adminRole);
            userRepository.save(user);

            // Refreshes cached user data after the role change.
            userCacheService.evictUserCache(userId.toString());
        }
    }

    // ADMIN: Removes the administrator role from a user.
    @Override
    @Transactional
    public void removeAdminRole(UUID userId) {

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("User not found")
                );

        Role adminRole = roleRepository
                .findByName("ROLE_" + AppConstants.ADMIN_ROLE)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Admin role not found")
                );

        user.getRoles().remove(adminRole);
        userRepository.save(user);

        // Refreshes cached user data after the role change.
        userCacheService.evictUserCache(userId.toString());
    }

    // ADMIN: Retrieves videos with their associated comment counts.
    @Override
    public List<VideoDto> getAllVideos() {

        List<VideoDto> videos = videoRepository.findAll(PageRequest.of(0, MAX_ADMIN_LIST_SIZE))
                .getContent()
                .stream()
                .map(this::mapToVideoDto)
                .toList();

        // Fetches comment counts for all videos in a single query.
        Map<String, Long> commentCountMap = new HashMap<>();
        commentRepository.countGroupedByVideoId().forEach(row -> {
            commentCountMap.put((String) row[0], (Long) row[1]);
        });

        videos.forEach(video -> video.setCommentCount(commentCountMap.getOrDefault(video.getVideoId(), 0L)));
        return videos;
    }

    // ADMIN: Retrieves video counts grouped by category.
    @Override
    public List<CategoryStatsDto> getCategoryStats() {

        // Fetches video counts grouped by category slug.
        Map<String, Long> countBySlug = new HashMap<>();
        videoRepository.countGroupedByCategory().forEach(row -> {
            countBySlug.put((String) row[0], (Long) row[1]);
        });

        // Fetches category names for the corresponding slugs.
        Map<String, String> nameBySlug = categoryRepository.findAll()
                .stream()
                .collect(Collectors.toMap(Category::getSlug, Category::getName, (a, b) -> a));

        return countBySlug.entrySet().stream()
                .map(entry -> CategoryStatsDto.builder()
                        .slug(entry.getKey())
                        .name(nameBySlug.getOrDefault(entry.getKey(), entry.getKey()))
                        .videoCount(entry.getValue())
                        .build())
                .sorted((a, b) -> Long.compare(b.getVideoCount(), a.getVideoCount()))
                .toList();
    }

    // ADMIN: Deletes a video using the video service.
    @Override
    public void deleteVideo(String videoId) {
        videoService.delete(videoId);
    }

    // Converts a video entity into an admin response DTO.
    private VideoDto mapToVideoDto(Video video) {

        return VideoDto.builder()
                .videoId(video.getVideoId())
                .title(video.getTitle())
                .description(video.getDescription())
                .contentType(video.getContentType())
                .category(video.getCategory())
                .filePath(video.getFilePath())
                .viewCount(video.getViewCount())
                .createdAt(video.getCreatedAt())
                .userId(
                        video.getUser() != null
                                ? video.getUser().getId().toString()
                                : null
                )
                .userName(
                        video.getUser() != null
                                ? video.getUser().getName()
                                : null
                )
                .userEmail(
                        video.getUser() != null
                                ? video.getUser().getEmail()
                                : null
                )
                .build();
    }
}