import * as React from "react";
import { Crosshair, Eraser, FileCode2, RotateCcw, Search, ShieldAlert, ShieldCheck, Terminal } from "lucide-react";
import type { RepoSummary } from "@/api/types";
import {
  MAX_STACK_TRACE_CHARS,
  parseJavaTraceClient,
  scanAndRedactInput,
} from "@/lib/security";
import { SAMPLE_JAVA_TRACE } from "@/api/mockFixtures";
import { Button } from "@/components/ui/button";
import { RepositorySelector } from "./RepositorySelector";
import { AutoParseChipsBar } from "./AutoParseChipsBar";
import { RedactionPreviewPanel } from "./RedactionPreviewPanel";
import { cn } from "@/lib/utils";

const CLEAN_SAMPLE_NPE = `java.lang.NullPointerException: Cannot invoke "com.acme.checkout.DiscountRule.percent()" because "activeDiscount" is null
\tat com.acme.checkout.PricingService.applyDiscount(PricingService.java:84)
\tat com.acme.checkout.CartController.checkout(CartController.java:51)
\tat org.springframework.web.servlet.FrameworkServlet.service(FrameworkServlet.java:885)
\tat java.base/java.lang.Thread.run(Thread.java:1583)`;

interface TracePasteEditorProps {
  value: string;
  onChange: (value: string) => void;
  repository: string;
  onRepositoryChange: (repo: string) => void;
  repos: RepoSummary[];
  reposLoading?: boolean;
  isSearching?: boolean;
  onSearch: (redactedTrace: string, repository: string | null) => void;
  onClear: () => void;
}

function isEditableElement(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) {
    return false;
  }
  const tag = target.tagName;
  return tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT" || target.isContentEditable;
}

function renderHighlightedLine(line: string, lineIdx: number): React.ReactNode {
  if (!line) {
    return <span key={lineIdx}>{" "}</span>;
  }

  // Highlight stack frame lines: "\tat pkg.Class.method(File.java:84)"
  const frameMatch = line.match(/^(\s*at\s+)([\w.$]+(?:\.[\w$<>]+)*)(\(([^)]*)\))(.*)$/);
  if (frameMatch) {
    const [, prefix, qualified, parens, , trailing] = frameMatch;
    const dotIdx = qualified.lastIndexOf(".");
    const clsDotIdx = dotIdx > 0 ? qualified.lastIndexOf(".", dotIdx - 1) : -1;
    const pkg = clsDotIdx >= 0 ? qualified.slice(0, clsDotIdx + 1) : "";
    const clsAndMethod = clsDotIdx >= 0 ? qualified.slice(clsDotIdx + 1) : qualified;
    return (
      <span key={lineIdx}>
        <span className="text-[var(--text-muted)]">{prefix}</span>
        <span className="text-[var(--text-secondary)]">{pkg}</span>
        <span className="text-[var(--accent-primary)] font-medium">{clsAndMethod}</span>
        <span className="text-[var(--status-verified-fg)]">{parens}</span>
        <span>{trailing}</span>
      </span>
    );
  }

  // Highlight Java Exception / Error header lines
  const exMatch = line.match(/^(.*?)([A-Za-z0-9_.$]*(?:Exception|Error))(:?)(.*)$/);
  if (exMatch) {
    const [, lead, exName, colon, msg] = exMatch;
    return (
      <span key={lineIdx}>
        <span>{lead}</span>
        <span className="font-semibold text-[var(--status-warn-fg)]">{exName}</span>
        <span className="text-[var(--text-muted)]">{colon}</span>
        <span className="text-[var(--text-primary)]">{msg}</span>
      </span>
    );
  }

  return <span key={lineIdx}>{line}</span>;
}

export function TracePasteEditor({
  value,
  onChange,
  repository,
  onRepositoryChange,
  repos,
  reposLoading,
  isSearching = false,
  onSearch,
  onClear,
}: TracePasteEditorProps) {
  const textareaRef = React.useRef<HTMLTextAreaElement>(null);
  const gutterRef = React.useRef<HTMLDivElement>(null);
  const highlightRef = React.useRef<HTMLPreElement>(null);

  const redactionPreview = React.useMemo(() => scanAndRedactInput(value), [value]);
  const parsedPreview = React.useMemo(
    () => parseJavaTraceClient(redactionPreview.redactedText),
    [redactionPreview.redactedText]
  );

  const charCount = value.length;
  const lines = React.useMemo(() => (value ? value.split(/\r?\n/) : [""]), [value]);
  const lineCount = Math.max(8, lines.length);
  const isOverLimit = charCount > MAX_STACK_TRACE_CHARS;
  const isNearLimit = charCount >= Math.floor(MAX_STACK_TRACE_CHARS * 0.9) && !isOverLimit;
  const canSubmit = value.trim().length > 0 && !isOverLimit && !isSearching;

  const submitCurrent = React.useCallback(() => {
    if (!canSubmit) return;
    onSearch(redactionPreview.redactedText, repository.trim() || null);
  }, [canSubmit, onSearch, redactionPreview.redactedText, repository]);

  React.useEffect(() => {
    function onKeyDown(e: KeyboardEvent) {
      if (e.key === "/" && !e.ctrlKey && !e.metaKey && !isEditableElement(e.target)) {
        e.preventDefault();
        textareaRef.current?.focus();
      }
    }
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, []);

  React.useEffect(() => {
    function onGlobalPaste(e: ClipboardEvent) {
      if (isEditableElement(e.target)) {
        return;
      }
      const pasted = e.clipboardData?.getData("text/plain");
      if (pasted && pasted.trim()) {
        e.preventDefault();
        onChange(pasted);
        textareaRef.current?.focus();
      }
    }
    window.addEventListener("paste", onGlobalPaste);
    return () => window.removeEventListener("paste", onGlobalPaste);
  }, [onChange]);

  function handleTextareaKeyDown(e: React.KeyboardEvent<HTMLTextAreaElement>) {
    if ((e.ctrlKey || e.metaKey) && e.key === "Enter") {
      e.preventDefault();
      submitCurrent();
    }
  }

  function handleSyncScroll() {
    if (textareaRef.current) {
      if (gutterRef.current) {
        gutterRef.current.scrollTop = textareaRef.current.scrollTop;
      }
      if (highlightRef.current) {
        highlightRef.current.scrollTop = textareaRef.current.scrollTop;
        highlightRef.current.scrollLeft = textareaRef.current.scrollLeft;
      }
    }
  }

  function handleTrimToCap() {
    onChange(value.slice(0, MAX_STACK_TRACE_CHARS));
  }

  return (
    <section aria-label="Search and Diagnose IDE" className="space-y-3">
      {/* A. Command Toolbar */}
      <div className="flex flex-wrap items-end justify-between gap-3 border-b border-[var(--border-subtle)] pb-3">
        <div>
          <div className="font-mono text-[10px] uppercase tracking-widest text-[var(--accent-primary)]">
            01 // TRACE_DIAGNOSIS_IDE
          </div>
          <h1 className="font-display text-lg font-bold tracking-tight text-[var(--text-primary)]">
            Search &amp; Diagnose
          </h1>
          <p className="text-xs text-[var(--text-secondary)]">
            Deterministic signature extraction &amp; RRF match verification. Press{" "}
            <kbd className="rounded-[2px] border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-1 py-0.5 font-mono text-[10px]">
              /
            </kbd>{" "}
            to focus or{" "}
            <kbd className="rounded-[2px] border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-1 py-0.5 font-mono text-[10px]">
              Ctrl+Enter
            </kbd>{" "}
            to execute.
          </p>
        </div>

        <div className="flex flex-wrap items-end gap-2">
          <RepositorySelector
            repos={repos}
            value={repository}
            onChange={onRepositoryChange}
            loading={reposLoading}
          />
          <Button
            type="button"
            variant="outline"
            size="sm"
            className="h-9 font-mono"
            onClick={() => onChange(CLEAN_SAMPLE_NPE)}
          >
            <FileCode2 className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Sample NPE</span>
          </Button>
          <Button
            type="button"
            variant="outline"
            size="sm"
            className="h-9 font-mono"
            onClick={() => onChange(SAMPLE_JAVA_TRACE)}
          >
            <Crosshair className="h-3.5 w-3.5 text-[var(--accent-primary)]" aria-hidden="true" />
            <span>Load sample trace</span>
          </Button>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            className="h-9 border border-[var(--border-subtle)] font-mono"
            onClick={onClear}
          >
            {value.length > 0 ? (
              <>
                <Eraser className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Clear this search</span>
              </>
            ) : (
              <>
                <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Reset</span>
              </>
            )}
          </Button>
        </div>
      </div>

      {/* B. Syntax-Highlighted Line-Numbered Stack Trace Buffer */}
      <div className="overflow-hidden rounded-[3px] border border-[var(--border-subtle)] bg-[var(--bg-inset)]">
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--border-subtle)] bg-[var(--bg-sidebar)] px-3 py-1.5 text-xs">
          <div className="flex items-center gap-2 font-mono">
            <label
              htmlFor="stack-trace-input"
              className="inline-flex items-center gap-1.5 text-[11px] font-semibold text-[var(--text-primary)]"
            >
              <Terminal className="h-3.5 w-3.5 text-[var(--accent-primary)]" aria-hidden="true" />
              <span>Java stack trace input</span>
            </label>
            <span className="rounded-[2px] border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-1.5 py-0.5 text-[10px] text-[var(--accent-primary)]">
              buffer://stacktrace.log
            </span>
          </div>

          <div id="trace-size-counter" className="flex items-center gap-2 font-mono text-[11px]">
            <span className="text-[var(--text-secondary)]">{value ? lines.length : 0} LN</span>
            <span className="text-[var(--border-strong)]">/</span>
            <span
              className={cn(
                isOverLimit
                  ? "font-semibold text-[var(--status-danger-fg)]"
                  : isNearLimit
                    ? "text-[var(--status-warn-fg)]"
                    : "text-[var(--text-secondary)]"
              )}
            >
              {charCount.toLocaleString()} / {MAX_STACK_TRACE_CHARS.toLocaleString()} B
            </span>
            {isOverLimit && (
              <Button type="button" variant="destructive" size="sm" onClick={handleTrimToCap}>
                Trim to 32 KB limit
              </Button>
            )}
          </div>
        </div>

        {/* Synchronized Gutter + Syntax Highlight Backdrop + Transparent Caret Textarea */}
        <div className="relative flex bg-[var(--bg-inset)]">
          <div
            ref={gutterRef}
            aria-hidden="true"
            className="w-11 shrink-0 select-none overflow-hidden border-r border-[var(--border-subtle)] bg-[var(--bg-sidebar)] py-3 pr-2 text-right font-mono text-xs leading-relaxed text-[var(--text-muted)]"
          >
            {Array.from({ length: lineCount }, (_, idx) => (
              <div key={idx + 1}>{idx + 1}</div>
            ))}
          </div>

          <div className="relative flex-1 min-w-0 overflow-hidden">
            {value && (
              <pre
                ref={highlightRef}
                aria-hidden="true"
                className="pointer-events-none absolute inset-0 overflow-hidden p-3 font-mono text-xs leading-relaxed whitespace-pre-wrap break-words text-[var(--text-primary)]"
              >
                {lines.map((line, i) => (
                  <React.Fragment key={i}>
                    {renderHighlightedLine(line, i)}
                    {i < lines.length - 1 ? "\n" : ""}
                  </React.Fragment>
                ))}
              </pre>
            )}

            <textarea
              ref={textareaRef}
              id="stack-trace-input"
              value={value}
              onChange={(e) => onChange(e.target.value)}
              onKeyDown={handleTextareaKeyDown}
              onScroll={handleSyncScroll}
              rows={9}
              spellCheck={false}
              aria-describedby="trace-size-counter"
              placeholder={`java.lang.NullPointerException: Cannot invoke ...\n\tat com.acme.checkout.PricingService.applyDiscount(PricingService.java:84)`}
              className={cn(
                "relative z-10 w-full resize-y bg-transparent p-3 font-mono text-xs leading-relaxed placeholder:text-[var(--text-muted)]/60 focus:outline-none",
                value ? "text-transparent caret-[var(--accent-primary)] selection:bg-[var(--accent-primary)]/25" : "text-[var(--text-primary)]"
              )}
            />
          </div>
        </div>

        {/* C. Telemetry Action Bar */}
        <div className="flex flex-wrap items-center justify-between gap-2 border-t border-[var(--border-subtle)] bg-[var(--bg-sidebar)] px-3 py-2 font-mono text-[11px]">
          <div className="flex flex-wrap items-center gap-3 text-[var(--text-secondary)]">
            <span>
              SCOPE:{" "}
              <strong className="text-[var(--text-primary)]">
                {repository.trim() || "ALL_REPOS"}
              </strong>
            </span>
            <span className="text-[var(--border-strong)]">|</span>
            <span className="inline-flex items-center gap-1">
              {redactionPreview.hiddenCount > 0 ? (
                <>
                  <ShieldAlert className="h-3.5 w-3.5 text-[var(--ai-violet-fg)]" aria-hidden="true" />
                  <span className="text-[var(--ai-violet-fg)]">
                    SCRUB:{redactionPreview.hiddenCount}_REDACTED
                  </span>
                </>
              ) : (
                <>
                  <ShieldCheck className="h-3.5 w-3.5 text-[var(--status-verified-fg)]" aria-hidden="true" />
                  <span className="text-[var(--status-verified-fg)]">REDACT:READY</span>
                </>
              )}
            </span>
            <span className="text-[var(--border-strong)]">|</span>
            <span>
              PARSE:{" "}
              <span className="text-[var(--accent-primary)]">
                {isOverLimit
                  ? "ERR_OVER_32KB"
                  : parsedPreview.primaryException || "STANDBY"}
              </span>
            </span>
          </div>

          <Button
            type="button"
            size="sm"
            disabled={!canSubmit}
            onClick={submitCurrent}
            data-testid="search-submit-btn"
            className="font-mono uppercase tracking-wide"
          >
            <Search className="h-3.5 w-3.5" aria-hidden="true" />
            <span>{isSearching ? "EXECUTING..." : "FIND SIMILAR BUGS"}</span>
          </Button>
        </div>
      </div>

      <AutoParseChipsBar parsed={parsedPreview} />
      <RedactionPreviewPanel preview={redactionPreview} />
    </section>
  );
}
