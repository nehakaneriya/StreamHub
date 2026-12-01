package com.neha.StreamHub.repositories;

import com.neha.StreamHub.entities.VideoView;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public interface VideoViewRepository extends JpaRepository<VideoView, Long> {

    // Checks whether a user viewed a video within the specified time window.
    boolean existsByVideo_VideoIdAndUser_IdAndViewedAtAfter(String videoId, UUID userId, Instant after);

    // Checks guest views by IP within the specified time window.
    boolean existsByVideo_VideoIdAndViewerIpAndViewedAtAfter(String videoId, String viewerIp, Instant after);

    // ADMIN: Returns view counts grouped by video ID.
    @Query("SELECT vv.video.videoId, COUNT(vv) FROM VideoView vv GROUP BY vv.video.videoId")
    List<Object[]> countGroupedByVideoId();

    // Deletes all view records when a video is deleted.
    void deleteByVideo_VideoId(String videoId);
}