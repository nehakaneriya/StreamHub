package com.neha.StreamHub.services.impl;

import com.neha.StreamHub.cache.VideoCacheService;
import com.neha.StreamHub.dtos.response.CategoryDto;
import com.neha.StreamHub.entities.Category;
import com.neha.StreamHub.exception.BadRequestException;
import com.neha.StreamHub.exception.DuplicateResourceException;
import com.neha.StreamHub.exception.ResourceNotFoundException;
import com.neha.StreamHub.repositories.CategoryRepository;
import com.neha.StreamHub.repositories.VideoRepository;
import com.neha.StreamHub.services.CategoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CategoryServiceImpl implements CategoryService {

    // Reserved category for videos without a valid category.
    public static final String DEFAULT_CATEGORY_SLUG = "other";

    private final CategoryRepository categoryRepository;
    private final VideoRepository videoRepository;
    private final VideoCacheService videoCacheService;

    // Retrieves all categories sorted by name.
    @Override
    public List<CategoryDto> getAllCategories() {
        return categoryRepository.findAllByOrderByNameAsc()
                .stream()
                .map(this::mapToDto)
                .toList();
    }

    // ADMIN: Creates a new category after validating its name and uniqueness.
    @Override
    @Transactional
    public CategoryDto createCategory(String name, String description) {

        if (!StringUtils.hasText(name)) {
            throw new BadRequestException("Category name is required");
        }

        String slug = toSlug(name);

        // Prevents creation of the reserved category.
        if (DEFAULT_CATEGORY_SLUG.equalsIgnoreCase(slug)) {
            throw new BadRequestException("'Other' is a reserved category");
        }

        if (categoryRepository.existsBySlug(slug)) {
            throw new DuplicateResourceException("Category '" + name + "' already exists");
        }

        Category category = Category.builder()
                .name(name.trim())
                .slug(slug)
                .description(description)
                .build();

        Category saved = categoryRepository.save(category);

        // Invalidates the cached video feed after category creation.
        videoCacheService.evictScrollCacheAfterCommit();

        return mapToDto(saved);
    }

    // ADMIN: Updates category details and migrates videos when its slug changes.
    @Override
    @Transactional
    public CategoryDto updateCategory(String id, String name, String description) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found"));

        if (!StringUtils.hasText(name)) {
            throw new BadRequestException("Category name is required");
        }

        String oldSlug = category.getSlug();
        String newSlug = toSlug(name);

        // Validates reserved names and duplicate slugs when the name changes.
        if (!category.getName().trim().equalsIgnoreCase(name.trim())) {
            if (DEFAULT_CATEGORY_SLUG.equalsIgnoreCase(oldSlug)) {
                throw new BadRequestException("The 'Other' category name cannot be modified");
            }
            if (DEFAULT_CATEGORY_SLUG.equalsIgnoreCase(newSlug)) {
                throw new BadRequestException("'Other' is a reserved category");
            }

            if (!newSlug.equalsIgnoreCase(oldSlug) && categoryRepository.existsBySlug(newSlug)) {
                throw new DuplicateResourceException("Category '" + name + "' already exists");
            }

            category.setName(name.trim());
            category.setSlug(newSlug);

            // Updates existing videos with the new category slug.
            if (!oldSlug.equalsIgnoreCase(newSlug)) {
                videoRepository.moveCategory(oldSlug, newSlug);
            }
        }

        category.setDescription(description != null ? description.trim() : null);

        Category updated = categoryRepository.save(category);

        // Invalidates the cached video feed after category updates.
        videoCacheService.evictScrollCacheAfterCommit();
        return mapToDto(updated);
    }

    // ADMIN: Deletes a category and moves its videos to the default category.
    @Override
    @Transactional
    public Map<String, Object> deleteCategory(String id) {

        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found"));

        if (DEFAULT_CATEGORY_SLUG.equalsIgnoreCase(category.getSlug())) {
            throw new BadRequestException("The 'Other' category cannot be deleted");
        }

        // Moves all videos from the deleted category to the default category.
        int moved = videoRepository.moveCategory(category.getSlug(), DEFAULT_CATEGORY_SLUG);

        categoryRepository.delete(category);

        // Invalidates the cached video feed after category deletion.
        videoCacheService.evictScrollCacheAfterCommit();

        Map<String, Object> response = new HashMap<>();
        response.put("message", "Category deleted. " + moved + " video(s) moved to 'Other'.");
        response.put("movedVideos", moved);
        return response;
    }

    // Converts a category name into a URL-friendly slug.
    private String toSlug(String name) {
        String slug = name.toLowerCase(Locale.ROOT)
                .trim()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        return slug.isEmpty() ? "category" : slug;
    }

    // Converts a category entity into a response DTO.
    private CategoryDto mapToDto(Category category) {
        return CategoryDto.builder()
                .id(category.getId())
                .name(category.getName())
                .slug(category.getSlug())
                .description(category.getDescription())
                .build();
    }
}