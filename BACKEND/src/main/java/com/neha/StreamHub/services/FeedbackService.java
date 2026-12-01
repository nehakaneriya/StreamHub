package com.neha.StreamHub.services;

import com.neha.StreamHub.dtos.response.FeedbackDto;

import java.util.List;

public interface FeedbackService {

    // Submits feedback from a user.
    FeedbackDto submitFeedback(String message, String userEmail);

    // Retrieves all feedback for admin.
    List<FeedbackDto> getAllFeedbacks();

    // Deletes feedback by ID.
    void deleteFeedback(String feedbackId);
}