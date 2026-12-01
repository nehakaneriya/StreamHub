package com.neha.StreamHub.repositories;

import com.neha.StreamHub.entities.Comment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CommentRepository extends JpaRepository<Comment, String> {

    // Retrieves top-level comments for a video, newest first.
    List<Comment> findByVideo_VideoIdAndParentCommentIsNullOrderByCreatedAtDesc(String videoId);

    // ADMIN: Retrieves all platform comments, newest first.
    List<Comment> findAllByOrderByCreatedAtDesc();

    // ADMIN: Retrieves all comments with pagination.
    Page<Comment> findAllByOrderByCreatedAtDesc(Pageable pageable);

    // Counts all comments for a specific video.
    long countByVideo_VideoId(String videoId);

    // Retrieves comment counts for all videos in a single query.
    @Query("SELECT c.video.videoId, COUNT(c) FROM Comment c GROUP BY c.video.videoId")
    List<Object[]> countGroupedByVideoId();

    // Deletes replies before deleting their parent comments.
    void deleteByVideo_VideoIdAndParentCommentIsNotNull(String videoId);

    // Deletes all comments associated with a video.
    void deleteByVideo_VideoId(String videoId);
}