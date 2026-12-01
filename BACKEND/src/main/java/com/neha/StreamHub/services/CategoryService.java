package com.neha.StreamHub.services;

import com.neha.StreamHub.dtos.response.CategoryDto;

import java.util.List;
import java.util.Map;

public interface CategoryService {

    // Retrieves all available categories.
    List<CategoryDto> getAllCategories();

    // ADMIN: Creates a new category.
    CategoryDto createCategory(String name, String description);

    // ADMIN: Updates an existing category.
    CategoryDto updateCategory(String id, String name, String description);

    // ADMIN: Deletes a category and returns the result.
    Map<String, Object> deleteCategory(String id);
}