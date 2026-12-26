import * as React from "react";
import { Link, useLocation, useParams } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import {
  ArrowLeft,
  Check,
  Copy,
  Database,
  ExternalLink,
  FileCode2,
  GitCommitHorizontal,
  ShieldAlert,
  ShieldCheck,
} from "lucide-react";
import { bugMemoryApi } from "@/api/client";
import { isSafeCommitUrl } from "@/lib/security";
import { SafeText } from "@/components/SafeText";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader } from "@/components/ui/card";
import { StaleFixWarningBanner } from "@/components/detail/StaleFixWarningBanner";
import { SideBySideTraceComparison } from "@/components/detail/SideBySideTraceComparison";
import { AiSummaryPanel } from "@/components/ai/AiSummaryPanel";
import { FeedbackWidget } from "@/components/feedback/FeedbackWidget";
import { useOptionalSession } from "@/context/SessionContext";
import { cn } from "@/lib/utils";

const LazyDiffViewer = React.lazy(() => import("@/components/detail/DiffViewer"));

interface DetailNavigationState {
  queryTrace?: string;
}

export function BugDetailPage() {
  const { id } = useParams();
  const location = useLocation();
  const session = useOptionalSession();
  const navState = (location.state as DetailNavigationState | null) ?? null;
  const effectiveQueryTrace = navState?.queryTrace ?? session?.activeTrace ?? "";
  const bugRecordId = Number.parseInt(id ?? "0", 10);

  const [highlightedChunkId, setHighlightedChunkId] = React.useState<number | null>(null);
  const [copiedSha, setCopiedSha] = React.useState(false);

  async function handleCopySha(sha: string) {
    try {
      await navigator.clipboard?.writeText(sha);
      setCopiedSha(true);
      window.setTimeout(() => setCopiedSha(false), 1500);
    } catch {
      // Clipboard blocked in headless browser context
    }
  }

  function handleCiteChunk(chunkId: number) {
    setHighlightedChunkId(chunkId);
    const el = document.getElementById(`chunk-${chunkId}`);
    if (el) {
      el.scrollIntoView?.({ behavior: "smooth", block: "center" });
      el.focus?.();
    }
  }

  const detailQuery = useQuery({
    queryKey: ["bug-detail", bugRecordId],
    queryFn: () => bugMemoryApi.getBugDetail(bugRecordId),
    enabled: Number.isFinite(bugRecordId) && bugRecordId > 0,
  });

  if (detailQuery.isLoading) {
    return (
      <div className="space-y-4 animate-pulse" aria-busy="true">
        <div className="h-8 w-64 rounded bg-[var(--bg-elevated)]" />
        <div className="h-44 w-full rounded-xl bg-[var(--bg-surface)]" />
        <div className="h-64 w-full rounded-xl bg-[var(--bg-surface)]" />
      </div>
    );
  }

  if (detailQuery.isError || !detailQuery.data) {
    return (
      <div
        role="alert"
        className="rounded-xl border border-[var(--status-danger-border)] bg-[var(--status-danger-bg)] p-6 text-sm text-[var(--status-danger-fg)]"
      >
        Unable to load bug record #{id}. Return to Search and select a valid match.
      </div>
    );
  }

  const detail = detailQuery.data;
  const safeCommit = isSafeCommitUrl(detail.commitUrl, detail.commitUrlVerified);

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[var(--border-subtle)] pb-2.5">
        <div className="flex items-center gap-2">
          <Button asChild variant="ghost" size="sm">
            <Link to="/">
              <ArrowLeft className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Back to search</span>
            </Link>
          </Button>
          <Button asChild variant="ghost" size="sm">
            <Link to="/explorer">
              <Database className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Explorer</span>
            </Link>
          </Button>
        </div>

        <div className="flex flex-wrap items-center gap-2 text-xs text-[var(--text-secondary)]">
          <span className="font-mono text-[var(--text-primary)]">{detail.repositoryFullName}</span>
          <span className="font-mono">#{detail.githubNumber}</span>
          <span>&middot;</span>
          <span className="font-mono">Fixed {detail.fixedAt.slice(0, 10)}</span>
        </div>
      </div>

      {/* GitHub Issue + Commit Header */}
      <Card>
        <CardHeader className="bg-[var(--bg-surface)] p-4">
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div className="space-y-2 min-w-0 flex-1">
              <div className="flex flex-wrap items-center gap-2">
                <Badge variant="accent" className="font-mono">
                  {detail.exceptionType}
                </Badge>
                <Badge variant="verified">
                  <ShieldCheck className="h-3 w-3" aria-hidden="true" />
                  <span>Link confidence {detail.linkConfidence.toFixed(2)}</span>
                </Badge>
                <Badge variant="neutral" className="font-mono">
                  {detail.linkSource}
                </Badge>
              </div>
              <h1 className="text-lg font-semibold tracking-tight text-[var(--text-primary)]">
                <SafeText text={detail.titleRedacted} />
              </h1>
              <p className="text-xs text-[var(--text-secondary)]">
                <SafeText text={detail.commitMessageRedacted} />
              </p>
              {detail.traceSignature && (
                <div className="pt-1">
                  <code className="inline-block max-w-full break-all rounded border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-2.5 py-1 font-mono text-[11px] text-[var(--text-secondary)]">
                    {detail.traceSignature}
                  </code>
                </div>
              )}
            </div>

            <div className="flex flex-col items-end gap-2 shrink-0">
              <button
                type="button"
                onClick={() => void handleCopySha(detail.commitSha)}
                title="Copy commit SHA"
                className="inline-flex items-center gap-1.5 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-2.5 py-1 font-mono text-xs text-[var(--text-primary)] hover:border-[var(--border-strong)] cursor-pointer"
              >
                <GitCommitHorizontal className="h-3.5 w-3.5 text-[var(--accent-primary)]" aria-hidden="true" />
                <span>{detail.commitSha}</span>
                {copiedSha ? (
                  <Check className="h-3 w-3 text-[var(--status-verified-fg)]" aria-hidden="true" />
                ) : (
                  <Copy className="h-3 w-3 text-[var(--text-secondary)]" aria-hidden="true" />
                )}
              </button>

              {safeCommit ? (
                <Button asChild size="sm" variant="outline">
                  <a href={detail.commitUrl} target="_blank" rel="noopener noreferrer">
                    <span>Open verified commit on GitHub</span>
                    <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
                  </a>
                </Button>
              ) : (
                <Badge variant="danger" data-testid="detail-unsafe-commit-suppressed">
                  <ShieldAlert className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Unverified commit URL blocked</span>
                </Badge>
              )}
            </div>
          </div>
        </CardHeader>
      </Card>

      <StaleFixWarningBanner staleFixInfo={detail.staleFixInfo} />

      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_340px] items-start">
        <div className="space-y-4 min-w-0">
          <SideBySideTraceComparison
            queryTrace={effectiveQueryTrace}
            historicalFrames={detail.historicalFrames}
          />

          <React.Suspense
            fallback={
              <Card className="animate-pulse">
                <CardContent className="p-6 text-xs text-[var(--text-secondary)]">
                  Loading diff viewer chunk...
                </CardContent>
              </Card>
            }
          >
            <LazyDiffViewer diffText={detail.diffRedacted} changedFiles={detail.changedFiles} />
          </React.Suspense>

          {/* Retrieved Evidence Chunks (link targets for citation chips) */}
          <Card>
            <CardHeader>
              <h2 className="text-xs font-semibold uppercase tracking-wider">Retrieved Evidence Chunks</h2>
              <p className="text-xs text-[var(--text-secondary)]">
                Deterministic ground-truth snippets passed to the explanation verifier.
              </p>
            </CardHeader>
            <CardContent className="space-y-3">
              {detail.retrievedChunks.map((chunk) => (
                <div
                  key={chunk.chunkId}
                  id={`chunk-${chunk.chunkId}`}
                  tabIndex={-1}
                  data-highlighted={highlightedChunkId === chunk.chunkId ? "true" : "false"}
                  onFocus={() => setHighlightedChunkId(chunk.chunkId)}
                  className={cn(
                    "rounded-md border p-3 transition-colors",
                    highlightedChunkId === chunk.chunkId
                      ? "border-[var(--accent-primary)] bg-[var(--bg-elevated)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-inset)]"
                  )}
                >
                  <div className="mb-1.5 flex items-center gap-2">
                    <Badge variant="accent" className="font-mono">
                      chunk #{chunk.chunkId}
                    </Badge>
                    <Badge variant="neutral">{chunk.chunkType}</Badge>
                  </div>
                  <SafeText
                    as="pre"
                    text={chunk.contentRedacted}
                    className="font-mono text-xs whitespace-pre-wrap break-all text-[var(--text-primary)]"
                  />
                </div>
              ))}
            </CardContent>
          </Card>

          <Card>
            <CardContent className="p-4">
              <FeedbackWidget
                bugRecordId={detail.bugRecordId}
                queryTrace={effectiveQueryTrace}
              />
            </CardContent>
          </Card>
        </div>

        {/* Right Investigation Column */}
        <div className="space-y-4">
          <AiSummaryPanel
            bugRecordId={detail.bugRecordId}
            repositoryFullName={detail.repositoryFullName}
            queryTrace={effectiveQueryTrace}
            retrievedChunks={detail.retrievedChunks}
            onCiteChunk={handleCiteChunk}
          />

          <Card>
            <CardHeader>
              <h2 className="text-xs font-semibold uppercase tracking-wider">Fix Provenance &amp; Files</h2>
            </CardHeader>
            <CardContent className="space-y-3 text-xs">
              <div className="flex items-center justify-between">
                <span className="text-[var(--text-secondary)]">Repository</span>
                <span className="font-mono text-[var(--text-primary)]">{detail.repositoryFullName}</span>
              </div>
              <div className="flex items-center justify-between">
                <span className="text-[var(--text-secondary)]">Issue</span>
                <span className="font-mono text-[var(--text-primary)]">#{detail.githubNumber}</span>
              </div>
              <div className="flex items-center justify-between">
                <span className="text-[var(--text-secondary)]">Changed Files</span>
                <span className="font-mono text-[var(--text-primary)]">{detail.changedFiles.length}</span>
              </div>
              {detail.changedFiles.length > 0 && (
                <ul className="space-y-1 border-t border-[var(--border-subtle)] pt-2">
                  {detail.changedFiles.map((file) => (
                    <li
                      key={file}
                      className="flex items-center gap-1.5 font-mono text-[11px] text-[var(--text-secondary)] break-all"
                    >
                      <FileCode2 className="h-3 w-3 shrink-0 text-[var(--accent-primary)]" aria-hidden="true" />
                      <span>{file}</span>
                    </li>
                  ))}
                </ul>
              )}
            </CardContent>
          </Card>
        </div>
      </div>
    </div>
  );
}
