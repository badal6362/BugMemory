package com.bugmemory.parse;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.parse.ParsedStackTrace.StackFrame;
import com.bugmemory.redact.RedactionService;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Validates, redacts, strips noise, and parses Java stack traces into
 * exception types, normalized messages, application frames, and a canonical
 * {@code traceSignature} (exception type + top 3-5 app {@code Class.method}
 * frames without line numbers or library frames).
 */
@Service
public class StackTraceParser implements TraceSignatureService {

    private static final int MAX_SIGNATURE_FRAMES = 5;

    private static final Pattern EXCEPTION_HEADER_PATTERN = Pattern.compile(
            "^(?:Caused by:\\s*|Suppressed:\\s*|Exception in thread \"[^\"]*\"\\s+)?"
                    + "([a-zA-Z_$][\\w$]*(?:\\.[a-zA-Z_$][\\w$]*)*(?:Exception|Error|Throwable))"
                    + "(?::\\s*(.*))?$"
    );

    private static final Pattern INLINE_EXCEPTION_PATTERN = Pattern.compile(
            "\\b((?:[a-z_][\\w$]*\\.)*[A-Z][A-Za-z0-9_$]*(?:Exception|Error))\\b"
    );

    private static final Pattern STACK_FRAME_PATTERN = Pattern.compile(
            "^\\s*at\\s+(?:[A-Za-z0-9_.$-]+/+)?([a-zA-Z_$][\\w$.$-]*)\\.([a-zA-Z_<$][\\w$>\\-]*)\\(([^)]*)\\)\\s*$"
    );

    private static final Pattern FILE_LINE_PATTERN = Pattern.compile("^([^:]+):(\\d+)$");

    private static final List<String> LIBRARY_PREFIXES = List.of(
            "java.", "javax.", "jakarta.", "sun.", "com.sun.", "jdk.",
            "org.springframework.", "org.apache.", "org.hibernate.",
            "io.netty.", "reactor.", "com.fasterxml.", "tools.jackson.",
            "org.junit.", "org.mockito.", "org.slf4j.", "ch.qos.logback.",
            "org.postgresql.", "com.zaxxer.", "org.flywaydb.", "org.thymeleaf.",
            "org.eclipse.", "org.jboss.", "com.h2database.", "kotlin.", "scala."
    );

    private final NoiseStripper noiseStripper;
    private final RedactionService redactionService;
    private final int maxInputChars;

    @Autowired
    public StackTraceParser(
            NoiseStripper noiseStripper,
            RedactionService redactionService,
            BugMemoryProperties properties
    ) {
        this(noiseStripper, redactionService, properties.security().maxStackTraceChars());
    }

    public StackTraceParser(NoiseStripper noiseStripper, RedactionService redactionService, int maxInputChars) {
        this.noiseStripper = noiseStripper;
        this.redactionService = redactionService;
        this.maxInputChars = Math.max(1024, maxInputChars);
    }

    public ParsedStackTrace parseAndValidate(String rawStackTrace) {
        if (rawStackTrace == null || rawStackTrace.isBlank()) {
            throw new IllegalArgumentException("Stack trace must not be blank");
        }
        if (rawStackTrace.length() > maxInputChars) {
            throw new IllegalArgumentException("Stack trace exceeds maximum length of " + maxInputChars + " characters");
        }
        return parse(rawStackTrace);
    }

    public ParsedStackTrace parse(String rawStackTrace) {
        if (rawStackTrace == null || rawStackTrace.isBlank()) {
            return new ParsedStackTrace("", "", List.of(), "", List.of(), List.of(), List.of(), List.of(), "", "");
        }
        String bounded = rawStackTrace.length() > maxInputChars
                ? rawStackTrace.substring(0, maxInputChars)
                : rawStackTrace;
        String redacted = redactionService.redact(bounded);
        String cleaned = noiseStripper.stripTraceNoise(redacted);
        if (cleaned.isEmpty()) {
            return new ParsedStackTrace("", "", List.of(), "", List.of(), List.of(), List.of(), List.of(), "", "");
        }

        String primaryException = "";
        String primaryExceptionSimple = "";
        Set<String> exceptionTypes = new LinkedHashSet<>();
        List<String> messageParts = new ArrayList<>();
        List<StackFrame> allFrames = new ArrayList<>();

        for (String rawLine : cleaned.split("\\n")) {
            String line = stripMarkdownPrefix(rawLine.trim());
            if (line.isEmpty()) {
                continue;
            }

            Matcher frameMatcher = STACK_FRAME_PATTERN.matcher(line);
            if (frameMatcher.matches()) {
                String className = normalizeInnerClass(frameMatcher.group(1));
                String methodName = frameMatcher.group(2);
                String location = frameMatcher.group(3);

                String fileName = location;
                Integer lineNumber = null;
                Matcher locMatcher = FILE_LINE_PATTERN.matcher(location);
                if (locMatcher.matches()) {
                    fileName = locMatcher.group(1);
                    lineNumber = Integer.parseInt(locMatcher.group(2));
                }

                String simpleClass = simpleName(className);
                boolean appFrame = isApplicationClass(className);
                allFrames.add(new StackFrame(className, simpleClass, methodName, fileName, lineNumber, appFrame));
                continue;
            }

            Matcher exMatcher = EXCEPTION_HEADER_PATTERN.matcher(line);
            if (exMatcher.matches()) {
                String fqcn = exMatcher.group(1);
                String simple = simpleName(fqcn);
                if (primaryException.isEmpty()) {
                    primaryException = fqcn;
                    primaryExceptionSimple = simple;
                }
                exceptionTypes.add(fqcn);
                exceptionTypes.add(simple);

                String msg = exMatcher.group(2);
                if (msg != null && !msg.isBlank()) {
                    String normalizedMsg = noiseStripper.stripMessageNoise(msg);
                    if (!normalizedMsg.isBlank()) {
                        messageParts.add(normalizedMsg);
                    }
                }
            }
        }

        if (primaryExceptionSimple.isEmpty()) {
            Matcher inlineMatcher = INLINE_EXCEPTION_PATTERN.matcher(cleaned);
            while (inlineMatcher.find()) {
                String token = inlineMatcher.group(1);
                String simple = simpleName(token);
                if (primaryException.isEmpty()) {
                    primaryException = token;
                    primaryExceptionSimple = simple;
                }
                exceptionTypes.add(token);
                exceptionTypes.add(simple);
            }
        }

        String normalizedMessage = String.join(" | ", new LinkedHashSet<>(messageParts));
        if (normalizedMessage.isEmpty() && allFrames.isEmpty() && exceptionTypes.isEmpty()) {
            normalizedMessage = noiseStripper.stripMessageNoise(cleaned);
        }

        List<StackFrame> appFrames = allFrames.stream()
                .filter(StackFrame::applicationFrame)
                .toList();

        List<StackFrame> prioritizedFrames = appFrames.isEmpty() ? allFrames : appFrames;
        Set<String> classes = new LinkedHashSet<>();
        Set<String> methods = new LinkedHashSet<>();
        for (StackFrame frame : prioritizedFrames) {
            classes.add(frame.className());
            classes.add(frame.simpleClassName());
            methods.add(frame.qualifiedMethod());
            methods.add(frame.methodName());
        }

        String traceSignature = buildTraceSignature(primaryExceptionSimple, appFrames);
        String searchQueryText = buildSearchQueryText(exceptionTypes, normalizedMessage, prioritizedFrames);

        return new ParsedStackTrace(
                primaryException,
                primaryExceptionSimple,
                List.copyOf(exceptionTypes),
                normalizedMessage,
                List.copyOf(allFrames),
                List.copyOf(appFrames),
                List.copyOf(classes),
                List.copyOf(methods),
                traceSignature,
                searchQueryText
        );
    }

    @Override
    public TraceSignatureResult extractSignature(String redactedText) {
        ParsedStackTrace parsed = parse(redactedText);
        String ex = parsed.primaryExceptionSimple().isEmpty() ? null : parsed.primaryExceptionSimple();
        String sig = parsed.traceSignature().isEmpty() ? null : parsed.traceSignature();
        return new TraceSignatureResult(ex, sig);
    }

    static String buildTraceSignature(String exceptionSimple, List<StackFrame> appFrames) {
        if ((exceptionSimple == null || exceptionSimple.isBlank()) && (appFrames == null || appFrames.isEmpty())) {
            return "";
        }
        Set<String> topAppMethods = new LinkedHashSet<>();
        if (appFrames != null) {
            for (StackFrame frame : appFrames) {
                topAppMethods.add(frame.qualifiedMethod());
                if (topAppMethods.size() >= MAX_SIGNATURE_FRAMES) {
                    break;
                }
            }
        }
        String prefix = (exceptionSimple == null || exceptionSimple.isBlank()) ? "UnknownException" : exceptionSimple;
        if (topAppMethods.isEmpty()) {
            return prefix;
        }
        return prefix + "|" + String.join("|", topAppMethods);
    }

    private static String buildSearchQueryText(
            Set<String> exceptionTypes,
            String normalizedMessage,
            List<StackFrame> prioritizedFrames
    ) {
        StringBuilder sb = new StringBuilder();
        if (!exceptionTypes.isEmpty()) {
            sb.append(String.join(" ", exceptionTypes)).append(' ');
        }
        if (!normalizedMessage.isBlank()) {
            sb.append(normalizedMessage).append(' ');
        }
        int limit = Math.min(10, prioritizedFrames.size());
        for (int i = 0; i < limit; i++) {
            StackFrame frame = prioritizedFrames.get(i);
            sb.append(frame.simpleClassName()).append(' ')
                    .append(frame.methodName()).append(' ')
                    .append(frame.qualifiedMethod()).append(' ');
        }
        return sb.toString().trim();
    }

    private static String stripMarkdownPrefix(String line) {
        String out = line;
        while (out.startsWith(">") || out.startsWith("`")) {
            out = out.substring(1).trim();
        }
        return out;
    }

    private static boolean isApplicationClass(String className) {
        for (String prefix : LIBRARY_PREFIXES) {
            if (className.startsWith(prefix)) {
                return false;
            }
        }
        return true;
    }

    private static String normalizeInnerClass(String className) {
        int dollar = className.indexOf('$');
        return dollar > 0 ? className.substring(0, dollar) : className;
    }

    private static String simpleName(String fqcn) {
        int dot = fqcn.lastIndexOf('.');
        return dot >= 0 && dot < fqcn.length() - 1 ? fqcn.substring(dot + 1) : fqcn;
    }
}
