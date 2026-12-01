package com.neha.StreamHub.entities;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "video_views", indexes = {
        // Speeds up repeat-view checks for user and video pairs.
        @Index(name = "idx_view_video_user", columnList = "video_id, user_id"),
        @Index(name = "idx_view_video_ip", columnList = "video_id, viewer_ip")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VideoView {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "video_id", nullable = false)
    private Video video;

    // Stores the logged-in user; remains null for guest viewers.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    // Stores the viewer's IP address for guest view tracking.
    @Column(length = 45)
    private String viewerIp;

    @Column(nullable = false, updatable = false)
    private Instant viewedAt;
}