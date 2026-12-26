import * as React from "react";
import { Eye, EyeOff, ShieldAlert, ShieldCheck } from "lucide-react";
import type { RedactionPreviewResult } from "@/lib/security";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";

interface RedactionPreviewPanelProps {
  preview: RedactionPreviewResult;
}

export function RedactionPreviewPanel({ preview }: RedactionPreviewPanelProps) {
  const [expanded, setExpanded] = React.useState(false);

  React.useEffect(() => {
    if (preview.hiddenCount > 0) {
      setExpanded(true);
    }
  }, [preview.hiddenCount]);

  if (!preview.redactedText) {
    return null;
  }

  const hasHidden = preview.hiddenCount > 0;
  const breakdown = (
    Object.entries(preview.countsByKind) as Array<[keyof typeof preview.countsByKind, number]>
  )
    .filter(([, count]) => count > 0)
    .map(([kind, count]) => `${count} ${kind.toLowerCase().replace("_", " ")}`);

  return (
    <section
      aria-label="Redaction preview"
      className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-elevated)]/60 p-3"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-2">
          {hasHidden ? (
            <Badge variant="redact" data-testid="redaction-count-badge">
              <ShieldAlert className="h-3.5 w-3.5" aria-hidden="true" />
              <span>
                {preview.hiddenCount} {preview.hiddenCount === 1 ? "item" : "items"} hidden
              </span>
            </Badge>
          ) : (
            <Badge variant="verified" data-testid="redaction-count-badge">
              <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
              <span>0 items hidden</span>
            </Badge>
          )}
          <span className="text-xs text-[var(--text-secondary)]">
            {hasHidden
              ? `Masked before submit (${breakdown.join(", ")})`
              : "No tokens, keys, emails, or IPs detected"}
          </span>
        </div>

        <Button
          type="button"
          variant="ghost"
          size="sm"
          onClick={() => setExpanded((v) => !v)}
          aria-expanded={expanded}
        >
          {expanded ? (
            <>
              <EyeOff className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Hide preview</span>
            </>
          ) : (
            <>
              <Eye className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Preview payload</span>
            </>
          )}
        </Button>
      </div>

      {expanded && (
        <pre
          data-testid="redaction-preview-code"
          className="mt-2.5 max-h-48 overflow-auto rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-3 font-mono text-xs leading-relaxed whitespace-pre-wrap break-all text-[var(--text-primary)]"
        >
          {preview.segments.map((seg, idx) =>
            seg.redactedKind ? (
              <mark
                key={idx}
                className="rounded border border-[var(--redact-chip-border)] bg-[var(--redact-chip-bg)] px-1 py-0.5 font-semibold text-[var(--redact-chip-fg)]"
              >
                {seg.text}
              </mark>
            ) : (
              <span key={idx}>{seg.text}</span>
            )
          )}
        </pre>
      )}
    </section>
  );
}
