package com.bugmemory.feedback;

public class FeedbackRateLimitException extends RuntimeException {
    public FeedbackRateLimitException(String message) {
        super(message);
    }
}
