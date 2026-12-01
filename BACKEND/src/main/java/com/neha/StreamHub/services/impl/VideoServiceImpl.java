package com.neha.StreamHub.services.impl;

import com.neha.StreamHub.cache.VideoCacheService;
import com.neha.StreamHub.dtos.response.ScrollResponse;
import com.neha.StreamHub.dtos.response.VideoDto;
import com.neha.StreamHub.entities.User;
import com.neha.StreamHub.entities.Video;
import com.neha.StreamHub.entities.VideoView;
import com.neha.StreamHub.exception.BadRequestException;
import com.neha.StreamHub.exception.ResourceNotFoundException;
import com.neha.StreamHub.exception.VideoProcessingException;
import com.neha.StreamHub.helper.ScrollPositionCodec;
import com.neha.StreamHub.repositories.CommentRepository;
import com.neha.StreamHub.repositories.UserRepository;
import com.neha.StreamHub.repositories.VideoRepository;
import com.neha.StreamHub.repositories.VideoViewRepository;
import com.neha.StreamHub.services.VideoService;
import com.neha.StreamHub.specifications.VideoSpecification;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import com.neha.StreamHub.dtos.response.VideoDto;

@Service
@RequiredArgsConstructor
@Slf4j
public class VideoServiceImpl implements VideoService {

    @Value("${files.video}")
    private String DIR;

    @Value("${file.video.hls}")
    private String HLS_DIR;

    @Value("${app.upload.max-size-bytes:104857600}")
    private long maxUploadSizeBytes;

    @Value("${app.upload.allowed-extensions:mp4,mov,avi,mkv,webm,m4v,flv,wmv,mpeg,mpg,3gp,ogv}")
    private String allowedExtensionsRaw;

    @Value("${app.upload.target-resolutions:1080p,720p,480p,240p}")
    private String targetResolutionsRaw;

    private Set<String> allowedExtensions;

    private final VideoRepository videoRepository;
    private final CommentRepository commentRepository;
    private final VideoViewRepository videoViewRepository;
    private final UserRepository userRepository;
    private final ModelMapper modelMapper;
    private final VideoCacheService videoCacheService;
    private final com.neha.StreamHub.repositories.CategoryRepository categoryRepository;

    // Stores the configuration for each adaptive streaming resolution.
    private record Resolution(String label, int height, String videoBitrate, String maxrate, String bufsize, String audioBitrate) {}

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;
    private static final long PROCESS_TIMEOUT_MINUTES = 10;
    private static final int MAX_USER_VIDEO_LIST_SIZE = 500;

    // Thumbnail ka file name (HLS output folder me)
    public static final String THUMBNAIL_FILE_NAME = "thumbnail.jpg";

    private static final List<Resolution> ALL_RESOLUTIONS = List.of(
            new Resolution("1080p", 1080, "5000k", "5350k", "7500k", "192k"),
            new Resolution("720p", 720, "2800k", "2996k", "4200k", "128k"),
            new Resolution("480p", 480, "1400k", "1498k", "2100k", "128k"),
            new Resolution("240p", 240, "600k", "642k", "900k", "96k")
    );

    private List<Resolution> targetResolutions;

    @PostConstruct
    public void init() {
        try {
            Files.createDirectories(Paths.get(DIR));
            Files.createDirectories(Paths.get(HLS_DIR));
        } catch (IOException e) {
            throw new VideoProcessingException("Could not create video directories", e);
        }
        allowedExtensions = Arrays.stream(allowedExtensionsRaw.split(","))
                .map(String::trim)
                .map(s -> s.toLowerCase())
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());

        List<String> requested = Arrays.stream(targetResolutionsRaw.split(","))
                .map(String::trim)
                .map(s -> s.toLowerCase())
                .filter(s -> !s.isEmpty())
                .toList();

        if (requested.isEmpty()) {
            targetResolutions = ALL_RESOLUTIONS;
        } else {
            targetResolutions = ALL_RESOLUTIONS.stream()
                    .filter(r -> requested.contains(r.label()))
                    .toList();
            if (targetResolutions.isEmpty()) {
                log.warn("[UPLOAD] app.upload.target-resolutions me koi valid resolution nahi mila — sabhi default use honge");
                targetResolutions = ALL_RESOLUTIONS;
            } else {
                log.info("[UPLOAD] Transcode resolutions: {}", targetResolutions.stream()
                        .map(Resolution::label).toList());
            }
        }
    }

    @Override
    public VideoDto save(Video video, MultipartFile file) {

        // 1. Empty file check
        if (file.isEmpty()) {
            throw new BadRequestException("Uploaded file is empty");
        }

        // 2. Size check
        if (file.getSize() > maxUploadSizeBytes) {
            throw new BadRequestException("File is too large. Maximum allowed size is "
                    + (maxUploadSizeBytes / (1024 * 1024)) + " MB");
        }

        // 3. Filename sanitize
        String raw = file.getOriginalFilename();
        if (raw == null || raw.isBlank()) {
            throw new BadRequestException("Invalid file name");
        }
        String originalFilename = sanitizeFileName(raw);

        // 4. Extension allow-list check
        String extension = extensionOf(originalFilename);
        if (!allowedExtensions.contains(extension)) {
            throw new BadRequestException("Unsupported file type. Allowed extensions: "
                    + String.join(", ", allowedExtensions));
        }

        // 5. Generate unique filename (overwrite problem solved)
        String uniqueFileName = UUID.randomUUID() + "_" + originalFilename;

        // 6. Final path where video will be saved + containment check
        Path baseDir = Paths.get(DIR).toAbsolutePath().normalize();
        Path filePath = baseDir.resolve(uniqueFileName).normalize();
        if (!filePath.startsWith(baseDir)) {
            throw new BadRequestException("Invalid file path");
        }

        Video savedVideo = null;
        Path hlsDir = Paths.get(HLS_DIR).toAbsolutePath().normalize().resolve(video.getVideoId() != null ? video.getVideoId() : "tmp");

        try {
            // 7. Save file to disk (try-with-resources → no memory leak)
            try (InputStream inputStream = file.getInputStream()) {
                Files.copy(inputStream, filePath, StandardCopyOption.REPLACE_EXISTING);
            }

            // 8. Save metadata in a database
            video.setFilePath(filePath.toString());
            video.setContentType(contentTypeFor(extension));
            if (video.getCategory() == null || video.getCategory().isBlank()) {
                video.setCategory(CategoryServiceImpl.DEFAULT_CATEGORY_SLUG);
            } else {
                video.setCategory(validateCategory(video.getCategory()));
            }
            savedVideo = videoRepository.save(video);

            // 9. Start video processing (HLS conversion)
            processVideo(savedVideo.getVideoId());

            evictScrollCacheAfterCommit();

            // 11. Return saved video info
            return mapToDto(savedVideo);

        } catch (IOException e) {
            cleanupFailedUpload(filePath, savedVideo);
            throw new VideoProcessingException("Video upload failed", e);
        } catch (RuntimeException e) {
            cleanupFailedUpload(filePath, savedVideo);
            throw e;
        }
    }

    private void cleanupFailedUpload(Path filePath, Video savedVideo) {
        try {
            Files.deleteIfExists(filePath);
        } catch (IOException ignored) {
            log.warn("Could not delete failed upload file: {}", filePath);
        }
        if (savedVideo != null && savedVideo.getVideoId() != null) {
            try {
                deleteHlsDirectory(savedVideo.getVideoId());
            } catch (Exception ignored) {
                log.warn("Could not delete HLS directory for failed upload: {}", savedVideo.getVideoId());
            }
            try {
                videoRepository.delete(savedVideo);
            } catch (Exception ignored) {
                log.warn("Could not delete DB row for failed upload: {}", savedVideo.getVideoId());
            }
        }
    }
    private String sanitizeFileName(String raw) {
        String cleaned = StringUtils.cleanPath(raw);

        int lastSlash = Math.max(cleaned.lastIndexOf('/'), cleaned.lastIndexOf('\\'));
        if (lastSlash >= 0) {
            cleaned = cleaned.substring(lastSlash + 1);
        }

        cleaned = cleaned.replaceAll("[^A-Za-z0-9._-]", "_");

        while (cleaned.contains("..")) {
            cleaned = cleaned.replace("..", ".");
        }
        cleaned = cleaned.replaceAll("^\\.+", "");
        if (cleaned.isBlank()) {
            throw new BadRequestException("Invalid file name");
        }

        if (cleaned.length() > 120) {
            String ext = extensionOf(cleaned);
            cleaned = cleaned.substring(0, 120 - (ext.isEmpty() ? 0 : ext.length() + 1));
            if (!ext.isEmpty()) {
                cleaned = cleaned + "." + ext;
            }
        }
        return cleaned;
    }

    private String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase();
    }

    // Extension se content-type derive karo — client ka content-type kabhi trust nahi karte
    private String contentTypeFor(String extension) {
        return switch (extension) {
            case "mp4", "m4v" -> "video/mp4";
            case "mov" -> "video/quicktime";
            case "avi" -> "video/x-msvideo";
            case "mkv" -> "video/x-matroska";
            case "webm" -> "video/webm";
            case "flv" -> "video/x-flv";
            case "wmv" -> "video/x-ms-wmv";
            case "mpeg", "mpg" -> "video/mpeg";
            case "3gp" -> "video/3gpp";
            case "ogv" -> "video/ogg";
            default -> "video/mp4";
        };
    }

    @Override
    public VideoDto get(String videoId) {
        Video video = videoRepository.findById(videoId).orElseThrow(() -> new ResourceNotFoundException("Video not found"));
        return mapToDto(video);
    }

    @Override
    public VideoDto getByTitle(String title) {
        return videoRepository.findByTitle(title)
                .map(this::mapToDto)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found"));
    }

    @Override
    public ScrollResponse<VideoDto> getAll(String search,
                                           UUID userId,
                                           Instant createdAfter,
                                           Instant createdBefore,
                                           String contentType,
                                           String category,
                                           String scrollId,
                                           int pageSize,
                                           String sortBy,
                                           Sort.Direction sortDirection) {

        log.debug("Checking cache for search={} userId={} createdAfter={} createdBefore={} contentType={} category={} scrollId={} pageSize={} sortBy={} sortDirection={}",search,userId,createdAfter,createdBefore,contentType,category,scrollId,pageSize,sortBy,sortDirection);
        int effectivePageSize = clampPageSize(pageSize);
        ScrollResponse<VideoDto> cachedScrollResponse = videoCacheService.getCachedScrollResponse(search, userId, createdAfter, createdBefore, contentType, category, scrollId, effectivePageSize, sortBy, sortDirection);

        if (cachedScrollResponse != null) {
            log.debug("Cache hit for search={} userId={} createdAfter={} createdBefore={} contentType={} category={} scrollId={} pageSize={} sortBy={} sortDirection={}",search,userId,createdAfter,createdBefore,contentType,category,scrollId,pageSize,sortBy,sortDirection);
            return cachedScrollResponse;
        }

        log.debug("Cache miss,querying database");
        ScrollPosition scrollPosition;
        try {
            scrollPosition = ScrollPositionCodec.decode(scrollId);
        } catch (IllegalArgumentException e) {
            // Corrupt/expired scrollId — 400 return karo. Pehle yahan silently
            // page 1 return hota tha jisse client "load more" loop me atak jata tha.
            throw new BadRequestException("Invalid scrollId. Please restart pagination.");
        }

        Specification<Video> specification = VideoSpecification.build(
                search,
                userId,
                createdAfter,
                createdBefore,
                contentType,
                category
        );

        Sort.Direction direction=(sortDirection == null || sortDirection == Sort.Direction.ASC)
                ? Sort.Direction.ASC
                : Sort.Direction.DESC;

        String validatedSortBy = validateAndMapSortField(sortBy);

        Sort sort;
        if (validatedSortBy.equals("createdAt")) {
            sort = Sort.by(direction, validatedSortBy);
        } else {
            sort = Sort.by(direction, validatedSortBy).and(Sort.by(direction,"createdAt"));
        }

        Window<Video> window = videoRepository.findBy(
                specification,
                query -> query.limit(effectivePageSize)
                        .sortBy(sort)
                        .scroll(scrollPosition));

        List<Video> videoEntities = window.getContent();
        Map<UUID, User> userMap = loadUsers(videoEntities);

        List<VideoDto> videos = videoEntities
                .stream()
                .map(v -> mapToDto(v, userMap))
                .toList();

        String nextScrollId = null;
        if (!window.isEmpty() && window.hasNext()) {
            ScrollPosition nextPosition = window.positionAt(window.size() - 1);
            nextScrollId = ScrollPositionCodec.encode(nextPosition);
        }

        ScrollResponse<VideoDto> responseToReturn = ScrollResponse.<VideoDto>builder()
                .content(videos)
                .scrollId(nextScrollId)
                .hasNext(window.hasNext())
                .pageSize(effectivePageSize)
                .build();
        log.debug("Caching ScrollResponse for Future requests");
        videoCacheService.cacheScrollResponse(responseToReturn, search, userId, createdAfter, createdBefore, contentType, category, scrollId, effectivePageSize, sortBy, sortDirection);
        return responseToReturn;
    }

    private int clampPageSize(int pageSize) {
        if (pageSize < 1) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(pageSize, MAX_PAGE_SIZE);
    }

    private String validateCategory(String category) {
        String slug = category.trim().toLowerCase();

        if (slug.length() > 50) {
            throw new BadRequestException("Category name is too long (max 50 characters)");
        }
        if (!slug.matches("^[a-z0-9-]+$")) {
            throw new BadRequestException("Invalid category");
        }
        if (CategoryServiceImpl.DEFAULT_CATEGORY_SLUG.equals(slug)) {
            return slug;
        }
        if (!categoryRepository.existsBySlug(slug)) {
            throw new BadRequestException("Unknown category: " + slug);
        }
        return slug;
    }

    private String validateAndMapSortField(String sortBy) {

        if (sortBy == null || sortBy.isBlank()) {
            return "createdAt";
        }
        return switch (sortBy.toLowerCase()) {

            case "videoid", "id" -> "videoId";
            case "title", "name" -> "title";
            case "description", "desc" -> "description";
            case "contenttype", "type", "format" -> "contentType";
            case "filepath", "path" -> "filePath";
            case "created", "createdat", "createat" -> "createdAt";
            case "updated", "updatedat", "updateat" -> "updatedAt";
            default -> "createdAt";
        };
    }

    @Override
    public String processVideo(String videoId) {
        Video video = videoRepository.findById(videoId).orElseThrow(() -> new ResourceNotFoundException("Video not found"));

        Path baseVideoDir = Paths.get(DIR).toAbsolutePath().normalize();
        Path hlsBaseDir = Paths.get(HLS_DIR).toAbsolutePath().normalize();
        Path videoPath = Paths.get(video.getFilePath()).toAbsolutePath().normalize();
        if (!videoPath.startsWith(baseVideoDir)) {
            throw new VideoProcessingException("Video file is outside the storage directory");
        }
        Path outputBase = hlsBaseDir.resolve(videoId).normalize();
        if (!outputBase.startsWith(hlsBaseDir)) {
            throw new VideoProcessingException("Invalid HLS output directory");
        }

        try {
            Files.createDirectories(outputBase);

            int[] dimensions = getVideoDimensions(videoPath);
            int originalWidth = dimensions[0];
            int originalHeight = dimensions[1];
            double aspectRatio = (double) originalWidth / originalHeight;

            List<Resolution> eligible = targetResolutions.stream()
                    .filter(r -> r.height() <= originalHeight)
                    .toList();

            if (eligible.isEmpty()) {
                eligible = List.of(targetResolutions.get(targetResolutions.size() - 1));
            }

            List<Resolution> generated = new ArrayList<>();
            for (Resolution res : eligible) {
                boolean success = transcodeToResolution(videoPath, outputBase, res);
                if (success) {
                    generated.add(res);
                }
            }
            if (generated.isEmpty()) {
                throw new VideoProcessingException("Video Processing Fail !! No resolution could be generated");
            }
            generateMasterPlaylist(outputBase, generated, aspectRatio);
            generateThumbnail(videoPath, outputBase);
            return videoId;
        } catch (IOException ex) {
            throw new VideoProcessingException("Video Processing fail !!", ex);
        }
    }

    private int[] getVideoDimensions(Path videoPath) {
        try {
            List<String> cmd = List.of(
                    "ffprobe", "-v", "error",
                    "-select_streams", "v:0",
                    "-show_entries", "stream=width,height",
                    "-of", "csv=p=0",
                    videoPath.toString()
            );

            ProcessBuilder processBuilder = buildProcess(cmd);
            Process process = processBuilder.start();

            String output;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                output = reader.readLine();
            }

            boolean finished = process.waitFor(PROCESS_TIMEOUT_MINUTES, TimeUnit.MINUTES);
            if (!finished) {
                process.destroyForcibly();
                throw new VideoProcessingException("ffprobe timed out");
            }
            int exit = process.exitValue();
            if (exit != 0 || output == null || output.isBlank()) {
                throw new VideoProcessingException("Could not detect video resolution (ffprobe failed)");
            }

            String[] parts = output.trim().split(",");
            if (parts.length < 2) {
                throw new VideoProcessingException("Could not parse video dimensions (unexpected ffprobe output)");
            }
            int width;
            int height;
            try {
                width = Integer.parseInt(parts[0].trim());
                height = Integer.parseInt(parts[1].trim());
            } catch (NumberFormatException e) {
                throw new VideoProcessingException("Could not parse video dimensions");
            }
            if (width <= 0 || height <= 0) {
                throw new VideoProcessingException("Could not detect video resolution (invalid dimensions)");
            }
            return new int[]{width, height};

        } catch (IOException e) {
            throw new VideoProcessingException("ffprobe execution failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VideoProcessingException("ffprobe interrupted", e);
        }
    }

    private boolean transcodeToResolution(Path inputPath, Path outputBase, Resolution res) {
        try {
            Path resDir = outputBase.resolve(res.label());
            Files.createDirectories(resDir);

            List<String> ffmpegCmd = List.of(
                    "ffmpeg", "-y", "-i", inputPath.toString(),
                    "-vf", "scale=-2:" + res.height(),
                    "-c:v", "libx264", "-preset", "veryfast",
                    "-b:v", res.videoBitrate(), "-maxrate", res.maxrate(), "-bufsize", res.bufsize(),
                    "-c:a", "aac", "-b:a", res.audioBitrate(),
                    "-hls_time", "10", "-hls_list_size", "0",
                    "-hls_segment_filename", resDir + "/segment_%3d.ts",
                    resDir + "/playlist.m3u8"
            );

            ProcessBuilder processBuilder = buildProcess(ffmpegCmd);
            processBuilder.inheritIO();
            Process process = processBuilder.start();
            boolean finished = process.waitFor(PROCESS_TIMEOUT_MINUTES, TimeUnit.MINUTES);
            if (!finished) {
                process.destroyForcibly();
                log.warn("ffmpeg timed out for resolution {}", res.label());
                return false;
            }
            return process.exitValue() == 0;
        } catch (IOException e) {
            throw new VideoProcessingException("Video Processing fail for resolution: " + res.label(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VideoProcessingException("Video processing interrupted for resolution: " + res.label(), e);
        }
    }

    private void generateThumbnail(Path inputPath, Path outputBase) {
        Path thumbnail = outputBase.resolve(THUMBNAIL_FILE_NAME);
        try {
            List<String> cmd = List.of(
                    "ffmpeg", "-y",
                    "-ss", "2",
                    "-i", inputPath.toString(),
                    "-frames:v", "1",
                    "-q:v", "3",
                    thumbnail.toString()
            );

            ProcessBuilder processBuilder = buildProcess(cmd);
            processBuilder.redirectErrorStream(true);
            Process process = processBuilder.start();

            try (InputStream ignored = process.getInputStream()) {
                // no-op
            }
            boolean finished = process.waitFor(2, TimeUnit.MINUTES);
            if (!finished) {
                process.destroyForcibly();
                log.warn("Thumbnail generation timed out");
                return;
            }
            if (process.exitValue() != 0 || !Files.exists(thumbnail)) {
                log.warn("Thumbnail generation failed for {}", inputPath.getFileName());
            }
        } catch (IOException e) {
            log.warn("Could not generate thumbnail: {}", e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Thumbnail generation interrupted");
        }
    }

    private void generateMasterPlaylist(Path outputBase, List<Resolution> generated, double aspectRatio) throws IOException {        StringBuilder sb = new StringBuilder();
        sb.append("#EXTM3U\n");
        for (Resolution res : generated) {
            int bandwidth = parseBitrateToBps(res.videoBitrate()) + parseBitrateToBps(res.audioBitrate());
            int width = calculateWidth(res.height(), aspectRatio);
            sb.append("#EXT-X-STREAM-INF:BANDWIDTH=").append(bandwidth)
                    .append(",RESOLUTION=").append(width).append("x").append(res.height()).append("\n");
            sb.append(res.label()).append("/playlist.m3u8\n");
        }
        Files.writeString(outputBase.resolve("master.m3u8"), sb.toString());
    }

    private int parseBitrateToBps(String bitrate) {
        String cleaned = bitrate.toLowerCase().replace("k", "");
        return Integer.parseInt(cleaned) * 1000;
    }

    private int calculateWidth(int height, double aspectRatio) {
        int width = (int) Math.round(height * aspectRatio);
        if (width % 2 != 0) width += 1;
        return width;
    }

    private ProcessBuilder buildProcess(List<String> cmd) {
        return new ProcessBuilder(cmd);
    }

    @Override
    @Transactional
    public VideoDto update(String videoId, String title, String description, String category) {
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found"));

        if (title != null && !title.isBlank()) {
            video.setTitle(title);
        }
        if (description != null) {
            video.setDescription(description);
        }

        if (category != null && !category.isBlank()) {
            video.setCategory(validateCategory(category));
        }
        Video updatedVideo = videoRepository.save(video);
        evictScrollCacheAfterCommit();
        return mapToDto(updatedVideo);
    }

    @Override
    @Transactional
    public void delete(String videoId) {

        //DB se video lao
        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found"));

        commentRepository.deleteByVideo_VideoIdAndParentCommentIsNotNull(videoId);
        commentRepository.deleteByVideo_VideoId(videoId);
        videoViewRepository.deleteByVideo_VideoId(videoId);

        Path originalFile = Paths.get(video.getFilePath());

        videoRepository.delete(video);

        deleteFileQuietly(originalFile);
        deleteHlsDirectory(videoId);

        evictScrollCacheAfterCommit();
    }

    private void deleteFileQuietly(Path path) {
        try {
            if (path != null && Files.exists(path)) {
                Files.deleteIfExists(path);
            }
        } catch (IOException e) {
            log.warn("Could not delete video file {}: {}", path, e.getMessage());
        }
    }

    private void deleteHlsDirectory(String videoId) {
        try {
            Path base = Paths.get(HLS_DIR).toAbsolutePath().normalize();
            Path dir = base.resolve(videoId).normalize();
            // containment check — HLS dir ke bahar jaane na do
            if (!dir.startsWith(base)) {
                log.warn("Refusing to delete HLS directory outside storage root: {}", videoId);
                return;
            }
            if (Files.exists(dir)) {
                deleteDirectory(dir.toFile());
            }
        } catch (Exception e) {
            log.warn("Could not delete HLS directory for video {}: {}", videoId, e.getMessage());
        }
    }

    private void evictScrollCacheAfterCommit() {
        videoCacheService.evictScrollCacheAfterCommit();
    }

    @Override
    @Transactional
    public void incrementView(String videoId, UUID userId, String viewerIp) {

        Video video = videoRepository.findById(videoId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found"));

        Instant windowStart = Instant.now().minus(Duration.ofHours(24));
        boolean alreadyCounted;
        if (userId != null) {
            alreadyCounted = videoViewRepository
                    .existsByVideo_VideoIdAndUser_IdAndViewedAtAfter(videoId, userId, windowStart);
        } else {
            alreadyCounted = viewerIp != null && videoViewRepository
                    .existsByVideo_VideoIdAndViewerIpAndViewedAtAfter(videoId, viewerIp, windowStart);
        }
        if (alreadyCounted) {
            return; // 24h me ek hi view — count nahi badhega
        }

        User viewer = null;
        if (userId != null) {
            viewer = userRepository.findById(userId).orElse(null);
        }

        videoViewRepository.save(VideoView.builder()
                .video(video)
                .user(viewer)
                .viewerIp(userId != null ? null : viewerIp)
                .viewedAt(Instant.now())
                .build());
        videoRepository.incrementViewCount(videoId);
        evictScrollCacheAfterCommit();
    }


    @Override
    @Transactional(readOnly = true)
    public List<VideoDto> getVideosByUserEmail(String email) {
        // Bounded — unbounded list memory exhaustion ka risk
        List<Video> videos = videoRepository.findByUserEmail(email).stream()
                .limit(MAX_USER_VIDEO_LIST_SIZE)
                .toList();
        return videos.stream()
                .map(this::mapToDto)
                .collect(Collectors.toList());
    }

    private void deleteDirectory(File dir) {
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isDirectory()) {
                    deleteDirectory(file);
                } else {
                    // Absolute path exception message me leak na ho
                    if (!file.delete()) {
                        log.warn("Could not delete file during directory cleanup: {}", file.getName());
                    }
                }
            }
        }
        if (!dir.delete()) {
            log.warn("Could not delete directory during cleanup: {}", dir.getName());
        }
    }

    private VideoDto mapToDto(Video video) {
        return mapToDto(video, null);
    }
    private VideoDto mapToDto(Video video, Map<UUID, User> userMap) {
        VideoDto dto = new VideoDto();
        dto.setVideoId(video.getVideoId());
        dto.setTitle(video.getTitle());
        dto.setDescription(video.getDescription());
        dto.setContentType(video.getContentType());
        dto.setCategory(video.getCategory());
        dto.setFilePath(video.getFilePath());
        dto.setViewCount(video.getViewCount());
        dto.setCreatedAt(video.getCreatedAt());
        if (video.getUser() != null) {
            dto.setUserId(video.getUser().getId() != null ? video.getUser().getId().toString() : null);
            dto.setUserName(video.getUser().getName());
        }
        return dto;
    }

    private Map<UUID, User> loadUsers(List<Video> videos) {
        if (videos == null || videos.isEmpty()) {
            return Map.of();
        }
        Set<UUID> ids = videos.stream()
                .map(Video::getUser)
                .filter(Objects::nonNull)
                .map(User::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, User> map = new HashMap<>();
        for (User user : userRepository.findAllById(ids)) {
            map.put(user.getId(), user);
        }
        return map;
    }
}

