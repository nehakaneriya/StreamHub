package com.neha.StreamHub.dtos.response;

import lombok.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CommentDto {

    private String id;
    private String text;
    private Instant createdAt;
    private Instant updatedAt;

    private String videoId;
    private String videoTitle;

    // Commenter's display details.
    private String userId;
    private String userName;
    private String userEmail;

    // ID of the parent comment; null for top-level comments.
    private String parentCommentId;

    // Replies associated with the top-level comment.
    @Builder.Default
    private List<CommentDto> replies = new ArrayList<>();

    // Indicates whether the comment is hidden by an admin.
    private boolean hidden;
}