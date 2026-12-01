package com.neha.StreamHub.controllers;

import com.neha.StreamHub.dtos.response.AdminDashboardDto;
import com.neha.StreamHub.dtos.common.UserDto;
import com.neha.StreamHub.dtos.response.CommentDto;
import com.neha.StreamHub.dtos.response.VideoDto;
import com.neha.StreamHub.entities.User;
import com.neha.StreamHub.exception.ResourceNotFoundException;
import com.neha.StreamHub.repositories.UserRepository;
import com.neha.StreamHub.services.AdminService;
import com.neha.StreamHub.services.CommentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;
    private final UserRepository userRepository;
    private final CommentService commentService;

    // ADMIN: Retrieves dashboard statistics.
    @GetMapping("/dashboard")
    public ResponseEntity<AdminDashboardDto> getDashboardStats() {
        return ResponseEntity.ok(adminService.getDashboardStats());
    }

    // ADMIN: Retrieves all users.
    @GetMapping("/users")
    public ResponseEntity<List<UserDto>> getAllUsers() {
        return ResponseEntity.ok(adminService.getAllUsers());
    }

    // ADMIN: Retrieves a user by ID.
    @GetMapping("/users/{id}")
    public ResponseEntity<UserDto> getUserById(@PathVariable UUID id) {
        return ResponseEntity.ok(adminService.getUserById(id));
    }

    // ADMIN: Deletes a user, preventing self-deletion.
    @DeleteMapping("/users/{id}")
    public ResponseEntity<Map<String, String>> deleteUser(
            @PathVariable UUID id,
            Authentication authentication) {

        User currentAdmin = userRepository
                .findByEmail(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Admin not found"));

        if (currentAdmin.getId().equals(id)) {
            Map<String, String> response = new HashMap<>();
            response.put("message", "You cannot delete your own account");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        adminService.deleteUser(id);
        Map<String, String> response = new HashMap<>();
        response.put("message", "User deleted successfully");
        return ResponseEntity.ok(response);
    }

    // ADMIN: Retrieves all videos.
    @GetMapping("/videos")
    public ResponseEntity<List<VideoDto>> getAllVideos() {
        return ResponseEntity.ok(adminService.getAllVideos());
    }

    // ADMIN: Deletes a video by ID.
    @DeleteMapping("/videos/{id}")
    public ResponseEntity<Map<String, String>> deleteVideo(@PathVariable("id") String id) {
        adminService.deleteVideo(id);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Video deleted successfully with ID: " + id);
        return ResponseEntity.ok(response);
    }

    // ADMIN: Assigns the admin role to a user.
    @PostMapping("/users/{id}/assign-admin")
    public ResponseEntity<Map<String, String>> assignAdminRole(@PathVariable UUID id) {
        adminService.assignAdminRole(id);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Admin role assigned successfully to user ID: " + id);
        return ResponseEntity.ok(response);
    }

    // ADMIN: Removes the admin role, preventing self-demotion.
    @DeleteMapping("/users/{id}/remove-admin")
    public ResponseEntity<Map<String, String>> removeAdminRole(
            @PathVariable UUID id,
            Authentication authentication) {

        User currentAdmin = userRepository
                .findByEmail(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Admin not found"));

        if (currentAdmin.getId().equals(id)) {
            Map<String, String> response = new HashMap<>();
            response.put("message", "You cannot remove your own admin role");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        adminService.removeAdminRole(id);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Admin role removed successfully from user ID: " + id);
        return ResponseEntity.ok(response);
    }

    // ADMIN: Retrieves all comments for moderation.
    @GetMapping("/comments")
    public ResponseEntity<List<CommentDto>> getAllComments() {
        return ResponseEntity.ok(commentService.getAllComments());
    }

    // ADMIN: Deletes a comment.
    @DeleteMapping("/comments/{id}")
    public ResponseEntity<Map<String, String>> deleteComment(@PathVariable String id) {
        commentService.adminDeleteComment(id);
        Map<String, String> response = new HashMap<>();
        response.put("message", "Comment deleted successfully");
        return ResponseEntity.ok(response);
    }
}