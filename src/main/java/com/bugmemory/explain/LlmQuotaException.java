package com.bugmemory.explain;

public class LlmQuotaException extends RuntimeException {
    public LlmQuotaException(String message) {
        super(message);
    }
}
