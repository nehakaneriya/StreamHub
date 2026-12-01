package com.neha.StreamHub.dtos.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class VideoDto {

    private String videoId;
    private String title;
    private String description;
    private String contentType;
    private String category;

    // Internal file path; excluded from API responses.
    @JsonIgnore
    private String filePath;

    // Total number of video views.
    private long viewCount;

    private Instant createdAt;
    private Instant updatedAt;

    // Video uploader details.
    private String userId;
    private String userName;
    private String userEmail;

    // ADMIN: Total comments on the video.
    private Long commentCount;
}