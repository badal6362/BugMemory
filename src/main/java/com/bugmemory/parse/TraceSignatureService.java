package com.bugmemory.parse;

/**
 * Extracts a canonical exception type and trace signature
 * ({@code ExceptionType|class1.method1|...}) for a Java stack trace.
 */
public interface TraceSignatureService {

    record TraceSignatureResult(String exceptionType, String traceSignature) {
    }

    TraceSignatureResult extractSignature(String redactedText);
}
