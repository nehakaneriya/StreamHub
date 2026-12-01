package com.neha.StreamHub.dtos.request;

public record CommentRequest(
        String text,
        String parentCommentId
) {
}
