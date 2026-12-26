import * as React from "react";
import { Copy, Check, FileCode } from "lucide-react";
import { redactDisplaySecrets } from "@/lib/security";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader } from "@/components/ui/card";
import { cn } from "@/lib/utils";

interface DiffViewerProps {
  diffText: string;
  changedFiles: string[];
}

export function DiffViewer({ diffText, changedFiles }: DiffViewerProps) {
  const [copied, setCopied] = React.useState(false);

  const safeLines = React.useMemo(() => {
    const redacted = redactDisplaySecrets(diffText);
    return redacted.split(/\r?\n/);
  }, [diffText]);

  async function handleCopy() {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(safeLines.join("\n"));
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    }
  }

  return (
    <Card data-testid="lazy-diff-viewer">
      <CardHeader className="pb-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <FileCode className="h-4 w-4 text-[var(--accent-primary)]" aria-hidden="true" />
            <h2 className="text-base font-semibold">Fixing Commit Diff</h2>
            <span className="text-xs text-[var(--text-secondary)]">
              ({changedFiles.length} {changedFiles.length === 1 ? "file" : "files"})
            </span>
          </div>

          <Button type="button" variant="outline" size="sm" onClick={() => void handleCopy()}>
            {copied ? (
              <>
                <Check className="h-3.5 w-3.5 text-[var(--status-verified-fg)]" aria-hidden="true" />
                <span>Copied</span>
              </>
            ) : (
              <>
                <Copy className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Copy redacted diff</span>
              </>
            )}
          </Button>
        </div>
      </CardHeader>

      <CardContent>
        <div
          role="region"
          aria-label="Commit diff lines"
          className="max-h-96 overflow-auto rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-inset)] font-mono text-xs leading-5"
        >
          {safeLines.map((line, index) => {
            const isAdd = line.startsWith("+") && !line.startsWith("+++");
            const isDel = line.startsWith("-") && !line.startsWith("---");
            const isHunk = line.startsWith("@@");

            return (
              <div
                key={index}
                className={cn(
                  "flex gap-3 px-3 py-0.5 whitespace-pre-wrap break-all",
                  isAdd && "bg-[var(--diff-add-bg)] text-[var(--diff-add-fg)]",
                  isDel && "bg-[var(--diff-del-bg)] text-[var(--diff-del-fg)]",
                  isHunk && "bg-[var(--bg-elevated)] text-[var(--accent-primary)] font-semibold"
                )}
              >
                <span className="w-8 shrink-0 select-none text-right text-[var(--text-secondary)]/70">
                  {index + 1}
                </span>
                <span>{line}</span>
              </div>
            );
          })}
        </div>
      </CardContent>
    </Card>
  );
}

export default DiffViewer;
