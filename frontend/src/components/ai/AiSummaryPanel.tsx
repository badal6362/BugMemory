import * as React from "react";
import { Cpu, Loader2, ShieldAlert, ShieldCheck } from "lucide-react";
import { bugMemoryApi } from "@/api/client";
import type { RetrievedChunkDto, VerifiedExplanationResultDto } from "@/api/types";
import { isSafeCommitUrl } from "@/lib/security";
import { useSession } from "@/context/SessionContext";
import { SafeText } from "@/components/SafeText";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardHeader } from "@/components/ui/card";
import { CitationChips } from "./CitationChips";

interface AiSummaryPanelProps {
  bugRecordId: number;
  repositoryFullName: string;
  queryTrace: string;
  retrievedChunks: RetrievedChunkDto[];
  onCiteChunk?: (chunkId: number) => void;
}

export function AiSummaryPanel({
  bugRecordId,
  repositoryFullName,
  queryTrace,
  retrievedChunks,
  onCiteChunk,
}: AiSummaryPanelProps) {
  const [statusMessage, setStatusMessage] = React.useState("Initializing grounded stream...");
  const [streaming, setStreaming] = React.useState(true);
  const [result, setResult] = React.useState<VerifiedExplanationResultDto | null>(null);
  const { notifyHttpError } = useSession();

  React.useEffect(() => {
    const controller = new AbortController();
    setStreaming(true);
    setResult(null);
    setStatusMessage("Retrieving chunk evidence...");

    const traceInput =
      queryTrace.trim() || `Exception in ${repositoryFullName} bug #${bugRecordId}`;

    void bugMemoryApi
      .streamExplanation(
        {
          stackTrace: traceInput,
          bugRecordId,
          repository: repositoryFullName,
        },
        {
          onProgress: (msg) => setStatusMessage(msg),
          onResult: (res) => {
            setResult(res);
            setStreaming(false);
          },
        },
        controller.signal
      )
      .catch((err) => {
        if (controller.signal.aborted) return;
        notifyHttpError(err);
        setResult({
          verified: false,
          explanation: null,
          statusReason: err instanceof Error ? err.message : "Stream unavailable",
        });
        setStreaming(false);
      });

    return () => controller.abort();
  }, [bugRecordId, repositoryFullName, queryTrace, notifyHttpError]);

  const verifiedExplanation =
    !streaming && result?.verified === true && result.explanation ? result.explanation : null;
  const verificationFailed = !streaming && result !== null && result.verified !== true;

  return (
    <Card
      data-testid="ai-summary-panel"
      aria-live="polite"
      className="border-[var(--border-strong)] bg-[var(--bg-surface)]"
    >
      <CardHeader className="py-2.5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Cpu className="h-4 w-4 text-[var(--accent-primary)]" aria-hidden="true" />
            <h2 className="font-mono text-xs font-semibold uppercase tracking-wider">VERIFIED_SYNTHESIS</h2>
            <Badge variant="neutral">
              AI-generated
            </Badge>
          </div>

          {streaming && (
            <Badge variant="accent" data-testid="ai-streaming-badge">
              <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" />
              <span>{statusMessage}</span>
            </Badge>
          )}

          {verifiedExplanation && (
            <Badge variant="verified" data-testid="ai-verified-badge">
              <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Verified</span>
            </Badge>
          )}
        </div>
      </CardHeader>

      <CardContent className="space-y-3 text-sm">
        {streaming && (
          <div className="space-y-2 animate-pulse" aria-busy="true">
            <div className="h-3.5 w-4/5 rounded bg-[var(--bg-elevated)]" />
            <div className="h-3.5 w-3/5 rounded bg-[var(--bg-elevated)]" />
          </div>
        )}

        {verificationFailed && (
          <div
            role="status"
            data-testid="ai-verification-fallback"
            className="flex items-start gap-2 rounded-lg border border-[var(--status-warn-border)] bg-[var(--status-warn-bg)] px-3.5 py-3 text-xs text-[var(--status-warn-fg)]"
          >
            <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <div className="space-y-1">
              <p className="font-semibold">Explanation unavailable, showing evidence only</p>
              <p className="opacity-90">
                <SafeText text={result.statusReason} />
              </p>
            </div>
          </div>
        )}

        {verifiedExplanation && (
          <div className="space-y-3" data-testid="ai-verified-content">
            <p className="text-[var(--text-primary)]">
              <SafeText text={verifiedExplanation.summary} />
            </p>

            <div className="grid gap-2.5 grid-cols-1">
              <div className="rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-3 space-y-1 min-w-0">
                <span className="text-[11px] font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
                  Root cause
                </span>
                <p className="text-xs leading-relaxed text-[var(--text-primary)] break-words">
                  <SafeText text={verifiedExplanation.rootCause} />
                </p>
              </div>
              <div className="rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-3 space-y-1 min-w-0">
                <span className="text-[11px] font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
                  Fix applied
                </span>
                <p className="text-xs leading-relaxed text-[var(--text-primary)] break-words">
                  <SafeText text={verifiedExplanation.fixApplied} />
                </p>
              </div>
            </div>

            <div className="flex flex-wrap items-center justify-between gap-2">
              <CitationChips
                citedChunkIds={verifiedExplanation.citedChunkIds}
                retrievedChunks={retrievedChunks}
                onCiteChunk={onCiteChunk}
              />

              {isSafeCommitUrl(
                verifiedExplanation.commitUrl,
                verifiedExplanation.commitUrlVerified
              ) && (
                <a
                  href={verifiedExplanation.commitUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="text-xs font-medium text-[var(--accent-primary)] hover:underline"
                >
                  Verified commit source
                </a>
              )}
            </div>
          </div>
        )}
      </CardContent>
    </Card>
  );
}
