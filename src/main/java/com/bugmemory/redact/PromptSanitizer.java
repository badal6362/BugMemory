package com.bugmemory.redact;

import org.springframework.stereotype.Component;

/**
 * Redacts and fences untrusted stack traces and repository chunks inside
 * explicit XML delimiters so the LLM treats them strictly as inert data.
 */
@Component
public class PromptSanitizer {

    private final RedactionService redactionService;

    public PromptSanitizer(RedactionService redactionService) {
        this.redactionService = redactionService;
    }

    public String wrapUntrustedData(String tagName, String rawContent, int maxChars) {
        String safeTag = tagName.replaceAll("[^a-zA-Z0-9_]", "_");
        String redacted = redactionService.redact(rawContent == null ? "" : rawContent);
        String defanged = redacted
                .replace("<" + safeTag, "&lt;" + safeTag)
                .replace("</" + safeTag, "&lt;/" + safeTag);

        if (maxChars > 0 && defanged.length() > maxChars) {
            defanged = defanged.substring(0, maxChars) + "\n...[truncated]";
        }
        return "<" + safeTag + ">\n" + defanged + "\n</" + safeTag + ">";
    }
}
