package com.bugmemory.parse;

import java.util.List;

/**
 * Normalized, redacted representation of a Java stack trace with its
 * canonical {@code traceSignature} (exception + top 3-5 app frames without line numbers).
 */
public record ParsedStackTrace(
        String primaryException,
        String primaryExceptionSimple,
        List<String> exceptionTypes,
        String normalizedMessage,
        List<StackFrame> frames,
        List<StackFrame> applicationFrames,
        List<String> classes,
        List<String> methods,
        String traceSignature,
        String searchQueryText
) {
    public record StackFrame(
            String className,
            String simpleClassName,
            String methodName,
            String fileName,
            Integer lineNumber,
            boolean applicationFrame
    ) {
        public String qualifiedMethod() {
            return simpleClassName + "." + methodName;
        }
    }
}
