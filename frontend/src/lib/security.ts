export const MAX_STACK_TRACE_CHARS = 32_768;

const SAFE_GITHUB_COMMIT_URL_RE =
  /^https:\/\/github\.com\/[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+\/commit\/[0-9a-fA-F]{6,40}$/;

export interface RedactionMatch {
  kind: "TOKEN" | "KEY" | "EMAIL" | "IP" | "JDBC_SECRET";
  placeholder: string;
  start: number;
  end: number;
}

export interface RedactionPreviewResult {
  redactedText: string;
  hiddenCount: number;
  countsByKind: Record<RedactionMatch["kind"], number>;
  segments: Array<{ text: string; redactedKind?: RedactionMatch["kind"] }>;
}

interface SecretRule {
  kind: RedactionMatch["kind"];
  placeholder: string;
  pattern: RegExp;
}

const SECRET_RULES: SecretRule[] = [
  {
    kind: "TOKEN",
    placeholder: "[REDACTED_TOKEN]",
    pattern: /\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9_]{20,255}\b|\bgithub_pat_[A-Za-z0-9_]{20,255}\b/g,
  },
  {
    kind: "TOKEN",
    placeholder: "[REDACTED_TOKEN]",
    pattern: /\beyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\b/g,
  },
  {
    kind: "KEY",
    placeholder: "[REDACTED_KEY]",
    pattern: /\b(?:AKIA|ASIA)[0-9A-Z]{16,24}\b|\bsk-[A-Za-z0-9_-]{20,}\b/g,
  },
  {
    kind: "TOKEN",
    placeholder: "[REDACTED_BEARER]",
    pattern: /\bBearer\s+[A-Za-z0-9\-._~+/]+=*\b/gi,
  },
  {
    kind: "JDBC_SECRET",
    placeholder: "$1[REDACTED_SECRET]",
    pattern: /((?:password|passwd|pwd|secret|api_?key|token)\s*[=:]\s*)([^\s,;'"&]+)/gi,
  },
  {
    kind: "EMAIL",
    placeholder: "[REDACTED_EMAIL]",
    pattern: /\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b/g,
  },
  {
    kind: "IP",
    placeholder: "[REDACTED_IP]",
    pattern: /\b(?:(?:25[0-5]|2[0-4]\d|[01]?\d\d?)\.){3}(?:25[0-5]|2[0-4]\d|[01]?\d\d?)\b/g,
  },
];

/**
 * Only allow external navigation to exact GitHub commit URLs verified by the API.
 */
export function isSafeCommitUrl(
  url: string | null | undefined,
  apiVerified?: boolean
): url is string {
  if (apiVerified === false) {
    return false;
  }
  return typeof url === "string" && SAFE_GITHUB_COMMIT_URL_RE.test(url.trim());
}

/**
 * Client-side defense-in-depth secret scrubber: guarantees raw secrets never render
 * in UI output even if an API response mistakenly returns one.
 */
export function redactDisplaySecrets(input: string | null | undefined): string {
  if (!input) {
    return "";
  }
  return scanAndRedactInput(input).redactedText;
}

/**
 * Scans user-pasted stack traces before submit to render an inline redaction preview
 * with exact counts and masked segments.
 */
export function scanAndRedactInput(raw: string): RedactionPreviewResult {
  const countsByKind: Record<RedactionMatch["kind"], number> = {
    TOKEN: 0,
    KEY: 0,
    EMAIL: 0,
    IP: 0,
    JDBC_SECRET: 0,
  };

  if (!raw) {
    return { redactedText: "", hiddenCount: 0, countsByKind, segments: [] };
  }

  let working = raw;
  const spans: Array<{ start: number; end: number; replacement: string; kind: RedactionMatch["kind"] }> = [];

  for (const rule of SECRET_RULES) {
    const regex = new RegExp(rule.pattern.source, rule.pattern.flags);
    let match: RegExpExecArray | null;
    while ((match = regex.exec(working)) !== null) {
      if (rule.kind === "JDBC_SECRET" && match[1]) {
        const prefixLen = match[1].length;
        const start = match.index + prefixLen;
        const end = match.index + match[0].length;
        spans.push({ start, end, replacement: "[REDACTED_SECRET]", kind: rule.kind });
      } else {
        spans.push({
          start: match.index,
          end: match.index + match[0].length,
          replacement: rule.placeholder,
          kind: rule.kind,
        });
      }
      if (match[0].length === 0) {
        regex.lastIndex++;
      }
    }
  }

  // Merge non-overlapping spans sorted by earliest start
  spans.sort((a, b) => a.start - b.start || b.end - b.start - (a.end - a.start));
  const accepted: typeof spans = [];
  let cursor = 0;
  for (const span of spans) {
    if (span.start >= cursor) {
      accepted.push(span);
      cursor = span.end;
    }
  }

  const segments: RedactionPreviewResult["segments"] = [];
  const outParts: string[] = [];
  let pos = 0;
  for (const span of accepted) {
    if (span.start > pos) {
      const plain = working.slice(pos, span.start);
      segments.push({ text: plain });
      outParts.push(plain);
    }
    countsByKind[span.kind]++;
    segments.push({ text: span.replacement, redactedKind: span.kind });
    outParts.push(span.replacement);
    pos = span.end;
  }
  if (pos < working.length) {
    const tail = working.slice(pos);
    segments.push({ text: tail });
    outParts.push(tail);
  }

  const hiddenCount = Object.values(countsByKind).reduce((acc, n) => acc + n, 0);
  return {
    redactedText: outParts.join(""),
    hiddenCount,
    countsByKind,
    segments,
  };
}

export interface ClientParsedFrame {
  rawClass: string;
  simpleClass: string;
  methodName: string;
  qualifiedMethod: string;
  libraryFrame: boolean;
}

export interface ClientTracePreview {
  detectedJavaTrace: boolean;
  primaryException: string | null;
  applicationFrames: ClientParsedFrame[];
  libraryFramesCount: number;
  traceSignature: string | null;
}

const LIBRARY_PREFIXES = [
  "java.",
  "javax.",
  "jakarta.",
  "sun.",
  "jdk.",
  "com.sun.",
  "org.springframework.",
  "org.apache.",
  "org.hibernate.",
  "org.postgresql.",
  "io.netty.",
  "reactor.",
  "com.fasterxml.",
  "tools.jackson.",
  "ch.qos.logback.",
  "org.slf4j.",
];

const EXCEPTION_RE = /\b([a-zA-Z0-9_$.]*(?:Exception|Error|Throwable))\b/;
const FRAME_RE = /^\s*at\s+([a-zA-Z0-9_$.]+)\.([a-zA-Z0-9_$<>]+)\([^)]*\)/;

export function parseJavaTraceClient(rawTrace: string): ClientTracePreview {
  if (!rawTrace.trim()) {
    return {
      detectedJavaTrace: false,
      primaryException: null,
      applicationFrames: [],
      libraryFramesCount: 0,
      traceSignature: null,
    };
  }

  const lines = rawTrace.split(/\r?\n/);
  let primaryException: string | null = null;
  const applicationFrames: ClientParsedFrame[] = [];
  let libraryFramesCount = 0;

  for (const line of lines) {
    if (!primaryException) {
      const exMatch = EXCEPTION_RE.exec(line);
      if (exMatch) {
        const full = exMatch[1];
        primaryException = full.includes(".") ? full.slice(full.lastIndexOf(".") + 1) : full;
      }
    }
    const frameMatch = FRAME_RE.exec(line);
    if (frameMatch) {
      const rawClass = frameMatch[1];
      const methodName = frameMatch[2];
      const simpleClass = rawClass.includes(".")
        ? rawClass.slice(rawClass.lastIndexOf(".") + 1)
        : rawClass;
      const libraryFrame = LIBRARY_PREFIXES.some((prefix) => rawClass.startsWith(prefix));
      if (libraryFrame) {
        libraryFramesCount++;
      } else {
        applicationFrames.push({
          rawClass,
          simpleClass,
          methodName,
          qualifiedMethod: `${simpleClass}.${methodName}`,
          libraryFrame: false,
        });
      }
    }
  }

  const detectedJavaTrace = Boolean(primaryException || applicationFrames.length > 0 || libraryFramesCount > 0);
  const topFrames = applicationFrames.slice(0, 5).map((f) => f.qualifiedMethod);
  const traceSignature = primaryException
    ? [primaryException, ...topFrames].join("|")
    : topFrames.length > 0
      ? topFrames.join("|")
      : null;

  return {
    detectedJavaTrace,
    primaryException,
    applicationFrames,
    libraryFramesCount,
    traceSignature,
  };
}
