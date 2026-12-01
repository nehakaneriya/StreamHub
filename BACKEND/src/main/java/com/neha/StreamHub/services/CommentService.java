package com.neha.StreamHub.services;

import com.neha.StreamHub.dtos.response.CommentDto;

import java.util.List;

public interface CommentService {

    // Adds a new comment or reply to a video.
    CommentDto addComment(String videoId, String text, String userEmail, String parentCommentId);

    // Retrieves video comments with their replies.
    List<CommentDto> getCommentsByVideo(String videoId);

    // Deletes a comment if the requester is its owner or an admin.
    boolean deleteComment(String commentId, String requesterEmail, boolean isAdmin);

    // ADMIN: Retrieves all platform comments for moderation.
    List<CommentDto> getAllComments();

    // ADMIN: Permanently deletes any comment.
    void adminDeleteComment(String commentId);

    // ADMIN: Hides a comment from public view.
    CommentDto hideComment(String commentId);

    // ADMIN: Restores a hidden comment to public view.
    CommentDto unhideComment(String commentId);
}