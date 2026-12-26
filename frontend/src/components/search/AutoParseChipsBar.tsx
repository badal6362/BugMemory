import { Braces, Layers } from "lucide-react";
import type { ClientTracePreview } from "@/lib/security";
import { Badge } from "@/components/ui/badge";

interface AutoParseChipsBarProps {
  parsed: ClientTracePreview;
}

export function AutoParseChipsBar({ parsed }: AutoParseChipsBarProps) {
  if (!parsed.detectedJavaTrace) {
    return null;
  }

  return (
    <section
      aria-label="Detected Java stack trace structure"
      className="flex flex-wrap items-center gap-2 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-elevated)]/70 px-3 py-2.5"
    >
      <span className="inline-flex items-center gap-1.5 text-xs font-medium text-[var(--text-secondary)]">
        <Braces className="h-3.5 w-3.5 text-[var(--accent-primary)]" aria-hidden="true" />
        <span>Java trace detected:</span>
      </span>

      {parsed.primaryException && (
        <Badge variant="accent" data-testid="detected-exception-chip">
          {parsed.primaryException}
        </Badge>
      )}

      {parsed.applicationFrames.slice(0, 5).map((frame, index) => (
        <Badge
          key={`${frame.qualifiedMethod}-${index}`}
          variant="neutral"
          className="font-mono"
          data-testid="detected-frame-chip"
        >
          {frame.qualifiedMethod}
        </Badge>
      ))}

      {parsed.applicationFrames.length > 5 && (
        <span className="text-xs text-[var(--text-secondary)]">
          +{parsed.applicationFrames.length - 5} more app frames
        </span>
      )}

      {parsed.libraryFramesCount > 0 && (
        <span className="ml-auto inline-flex items-center gap-1 text-xs text-[var(--text-secondary)]">
          <Layers className="h-3.5 w-3.5" aria-hidden="true" />
          <span>{parsed.libraryFramesCount} framework frames filtered</span>
        </span>
      )}
    </section>
  );
}
