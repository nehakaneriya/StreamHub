package com.neha.StreamHub.services.impl;

import com.neha.StreamHub.dtos.response.CommentDto;
import com.neha.StreamHub.entities.Comment;
import com.neha.StreamHub.entities.User;
import com.neha.StreamHub.entities.Video;
import com.neha.StreamHub.exception.ResourceNotFoundException;
import com.neha.StreamHub.repositories.CommentRepository;
import com.neha.StreamHub.repositories.UserRepository;
import com.neha.StreamHub.repositories.VideoRepository;
import com.neha.StreamHub.services.CommentService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CommentServiceImpl implements CommentService {

    // Maximum number of comments returned to admins.
    private static final int MAX_ADMIN_LIST_SIZE = 1000;

    private final CommentRepository commentRepository;
    private final UserRepository userRepository;
    private final VideoRepository videoRepository;

    // Adds a comment or reply after validating the video, user, and parent comment.
    @Override
    public CommentDto addComment(String videoId, String text, String userEmail, String parentCommentId) {

        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Comment text cannot be empty");
        }
        if (text.length() > 1000) {
            throw new IllegalArgumentException("Comment too long (max 1000 characters)");
        }

        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found"));

        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Comment parentComment = null;
        if (parentCommentId != null && !parentCommentId.isBlank()) {
            parentComment = commentRepository.findById(parentCommentId)
                    .orElseThrow(() -> new ResourceNotFoundException("Parent comment not found"));

            // Allows replies only to top-level comments.
            if (parentComment.getParentComment() != null) {
                throw new IllegalArgumentException("Cannot reply to a reply. Only one level of replies is allowed.");
            }

            // Ensures the parent comment belongs to the same video.
            if (!parentComment.getVideo().getVideoId().equals(videoId)) {
                throw new IllegalArgumentException("Parent comment does not belong to this video");
            }
        }

        Comment comment = Comment.builder()
                .text(text.trim())
                .user(user)
                .video(video)
                .parentComment(parentComment)
                .build();

        Comment saved = commentRepository.save(comment);
        return mapToDtoPublic(saved);
    }

    // Retrieves top-level comments and their replies for a video.
    @Override
    @Transactional(readOnly = true)
    public List<CommentDto> getCommentsByVideo(String videoId) {

        // Validates that the requested video exists.
        if (!videoRepository.existsById(videoId)) {
            throw new ResourceNotFoundException("Video not found");
        }

        // Includes hidden comments so the frontend can display their status.
        return commentRepository.findByVideo_VideoIdAndParentCommentIsNullOrderByCreatedAtDesc(videoId)
                .stream()
                .map(this::mapToDtoWithReplies)
                .collect(Collectors.toList());
    }

    // Deletes a comment if the requester owns it or is an admin.
    @Override
    public boolean deleteComment(String commentId, String requesterEmail, boolean isAdmin) {

        Comment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("Comment not found"));

        boolean isOwner = comment.getUser().getEmail().equals(requesterEmail);

        if (!isOwner && !isAdmin) {
            return false;
        }

        // Deletes associated replies through cascade settings.
        commentRepository.delete(comment);
        return true;
    }

    // ADMIN: Retrieves all comments with a maximum result limit.
    @Override
    public List<CommentDto> getAllComments() {
        return commentRepository
                .findAllByOrderByCreatedAtDesc(PageRequest.of(0, MAX_ADMIN_LIST_SIZE))
                .getContent()
                .stream()
                .map(this::mapToDto)
                .collect(Collectors.toList());
    }

    // ADMIN: Deletes a comment and its associated replies.
    @Override
    public void adminDeleteComment(String commentId) {
        Comment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("Comment not found"));
        commentRepository.delete(comment);
    }

    // ADMIN: Hides a comment from public display.
    @Override
    public CommentDto hideComment(String commentId) {
        Comment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("Comment not found"));
        comment.setHidden(true);
        return mapToDto(commentRepository.save(comment));
    }

    // ADMIN: Makes a hidden comment visible again.
    @Override
    public CommentDto unhideComment(String commentId) {
        Comment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("Comment not found"));
        comment.setHidden(false);
        return mapToDto(commentRepository.save(comment));
    }

    // ADMIN: Converts a comment entity into a DTO containing user email.
    private CommentDto mapToDto(Comment comment) {
        return CommentDto.builder()
                .id(comment.getId())
                .text(comment.getText())
                .createdAt(comment.getCreatedAt())
                .videoId(comment.getVideo() != null ? comment.getVideo().getVideoId() : null)
                .videoTitle(comment.getVideo() != null ? comment.getVideo().getTitle() : null)
                .userId(comment.getUser().getId() != null ? comment.getUser().getId().toString() : null)
                .userName(comment.getUser().getName())
                .userEmail(comment.getUser().getEmail())
                .parentCommentId(comment.getParentComment() != null ? comment.getParentComment().getId() : null)
                .hidden(comment.isHidden())
                .build();
    }

    // Converts a comment entity into a public DTO without exposing user email.
    private CommentDto mapToDtoPublic(Comment comment) {
        return CommentDto.builder()
                .id(comment.getId())
                .text(comment.getText())
                .createdAt(comment.getCreatedAt())
                .videoId(comment.getVideo() != null ? comment.getVideo().getVideoId() : null)
                .videoTitle(comment.getVideo() != null ? comment.getVideo().getTitle() : null)
                .userId(comment.getUser().getId() != null ? comment.getUser().getId().toString() : null)
                .userName(comment.getUser().getName())
                .parentCommentId(comment.getParentComment() != null ? comment.getParentComment().getId() : null)
                .hidden(comment.isHidden())
                .build();
    }

    // Maps a top-level comment along with its replies in chronological order.
    private CommentDto mapToDtoWithReplies(Comment comment) {
        CommentDto dto = mapToDtoPublic(comment);
        List<CommentDto> replyDtos = comment.getReplies().stream()
                .sorted((a, b) -> a.getCreatedAt().compareTo(b.getCreatedAt()))
                .map(this::mapToDtoPublic)
                .collect(Collectors.toList());
        dto.setReplies(replyDtos);
        return dto;
    }
}