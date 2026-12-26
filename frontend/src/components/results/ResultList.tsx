import * as React from "react";
import { Link } from "react-router-dom";
import {
  AlertTriangle,
  ArrowRight,
  CheckCircle2,
  ExternalLink,
  FileCode2,
  GitCommitHorizontal,
  ShieldAlert,
  ShieldCheck,
} from "lucide-react";
import type { SearchResponseDto } from "@/api/types";
import { isSafeCommitUrl } from "@/lib/security";
import { SafeText } from "@/components/SafeText";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { BugMatchCard } from "./BugMatchCard";
import { ConfidenceMeter } from "./ConfidenceMeter";
import { NoSimilarBugState } from "./NoSimilarBugState";
import { WhyMatchedBars } from "./WhyMatchedBars";
import { cn } from "@/lib/utils";

interface ResultListProps {
  loading: boolean;
  result: SearchResponseDto | null;
  queryTrace: string;
  hasRepositoryFilter: boolean;
  onClearRepositoryFilter: () => void;
}

export function ResultSkeletons() {
  return (
    <div aria-busy="true" aria-label="Loading similar bugs" className="grid gap-3 xl:grid-cols-[340px_minmax(0,1fr)_300px]">
      {[1, 2, 3].map((idx) => (
        <Card key={idx} className="animate-pulse">
          <CardContent className="space-y-3 p-4">
            <div className="h-4 w-40 rounded bg-[var(--bg-elevated)]" />
            <div className="h-5 w-full rounded bg-[var(--bg-elevated)]" />
            <div className="h-16 w-full rounded bg-[var(--bg-elevated)]" />
          </CardContent>
        </Card>
      ))}
    </div>
  );
}

export function ResultList({
  loading,
  result,
  queryTrace,
  hasRepositoryFilter,
  onClearRepositoryFilter,
}: ResultListProps) {
  const [selectedId, setSelectedId] = React.useState<number | null>(null);

  React.useEffect(() => {
    if (result?.matches && result.matches.length > 0) {
      setSelectedId(result.matches[0].bugRecordId);
    } else {
      setSelectedId(null);
    }
  }, [result]);

  if (loading) {
    return <ResultSkeletons />;
  }
  if (!result) {
    return null;
  }

  if (result.weakMatch || result.matches.length === 0) {
    return (
      <NoSimilarBugState
        parsedTrace={result.parsedTrace}
        statusMessage={result.statusMessage}
        confidenceThreshold={result.confidenceThreshold}
        hasRepositoryFilter={hasRepositoryFilter}
        onClearRepositoryFilter={onClearRepositoryFilter}
      />
    );
  }

  const visibleMatches = result.matches.slice(0, 5);
  const selectedMatch =
    visibleMatches.find((m) => m.bugRecordId === selectedId) ?? visibleMatches[0];
  const safeCommit = selectedMatch
    ? isSafeCommitUrl(selectedMatch.commitUrl, selectedMatch.commitUrlVerified)
    : false;

  return (
    <section aria-label="Top matching past bugs" className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--border-subtle)] pb-2">
        <div className="flex flex-wrap items-center gap-2">
          <h2 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
            Top {result.matches.length} Evidence Matches
          </h2>
          {result.collapsedDuplicates > 0 && (
            <Badge variant="neutral">
              {result.collapsedDuplicates} duplicate variants collapsed
            </Badge>
          )}
        </div>
        <span className="font-mono text-xs text-[var(--text-secondary)]">
          RRF Threshold &ge; {result.confidenceThreshold.toFixed(4)}
        </span>
      </div>

      {/* E. 3-Column IDE Results Workspace */}
      <div className="grid gap-3 xl:grid-cols-[360px_minmax(0,1fr)_300px] items-start">
        {/* LEFT: Ranked Matching Historical Bugs */}
        <div className="space-y-2.5">
          {visibleMatches.map((match, idx) => {
            const isSelected = match.bugRecordId === selectedMatch.bugRecordId;
            return (
              <div
                key={match.bugRecordId}
                onClick={() => setSelectedId(match.bugRecordId)}
                className={cn(
                  "rounded-md transition-all cursor-pointer",
                  isSelected && "ring-1 ring-[var(--accent-primary)]"
                )}
              >
                <BugMatchCard rank={idx + 1} match={match} queryTrace={queryTrace} />
              </div>
            );
          })}
        </div>

        {/* CENTER: Selected Bug Details, Canonical Signature & Fix Context */}
        {selectedMatch && (
          <Card className="min-w-0">
            <div className="border-b border-[var(--border-subtle)] bg-[var(--bg-sidebar)] px-4 py-2.5 flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2 text-xs min-w-0">
                <span className="font-mono font-semibold text-[var(--accent-primary)]">
                  {selectedMatch.repositoryFullName}#{selectedMatch.githubNumber}
                </span>
                <span className="text-[var(--text-secondary)]">&middot;</span>
                <Badge variant="accent" className="font-mono">
                  {selectedMatch.exceptionType}
                </Badge>
              </div>
              <Button asChild size="sm" variant="outline" className="h-7">
                <Link to={`/bug/${selectedMatch.bugRecordId}`} state={{ queryTrace, match: selectedMatch }}>
                  <span>Open full investigation</span>
                  <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
                </Link>
              </Button>
            </div>

            <CardContent className="space-y-4 p-4">
              <div>
                <h3 className="text-sm font-semibold text-[var(--text-primary)]">
                  <SafeText text={selectedMatch.titleRedacted} />
                </h3>
                <div className="mt-1.5 flex flex-wrap items-center gap-2 text-xs text-[var(--text-secondary)]">
                  <span className="font-mono">Fixed {selectedMatch.fixedAt.slice(0, 10)}</span>
                  <span>&middot;</span>
                  {selectedMatch.staleFixInfo.stale ? (
                    <span className="inline-flex items-center gap-1 text-[var(--status-warn-fg)]">
                      <AlertTriangle className="h-3.5 w-3.5" aria-hidden="true" />
                      Stale fix ({selectedMatch.staleFixInfo.newerFixCount} newer)
                    </span>
                  ) : (
                    <span className="inline-flex items-center gap-1 text-[var(--status-verified-fg)]">
                      <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
                      Fix verified active
                    </span>
                  )}
                </div>
              </div>

              <div className="rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-3">
                <div className="text-[11px] font-medium uppercase tracking-wider text-[var(--text-secondary)]">
                  Canonical Trace Signature
                </div>
                <code className="mt-1 block break-all font-mono text-xs text-[var(--text-primary)]">
                  {selectedMatch.traceSignature}
                </code>
              </div>

              <div className="rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-3 space-y-2">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="inline-flex items-center gap-1.5 text-xs font-medium text-[var(--text-primary)]">
                    <GitCommitHorizontal className="h-3.5 w-3.5 text-[var(--accent-primary)]" aria-hidden="true" />
                    <span className="font-mono">{selectedMatch.commitSha.slice(0, 12)}</span>
                  </span>
                  {safeCommit ? (
                    <a
                      href={selectedMatch.commitUrl}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="inline-flex items-center gap-1 text-xs text-[var(--accent-primary)] hover:underline"
                    >
                      <span>View commit on GitHub</span>
                      <ExternalLink className="h-3 w-3" aria-hidden="true" />
                    </a>
                  ) : (
                    <span className="inline-flex items-center gap-1 text-xs text-[var(--status-danger-fg)]">
                      <ShieldAlert className="h-3.5 w-3.5" aria-hidden="true" />
                      Commit URL suppressed
                    </span>
                  )}
                </div>
                <p className="text-xs text-[var(--text-secondary)]">
                  <SafeText text={selectedMatch.commitMessageRedacted} />
                </p>
                {selectedMatch.changedFiles.length > 0 && (
                  <div className="flex flex-wrap gap-1.5 pt-1">
                    {selectedMatch.changedFiles.map((file) => (
                      <span
                        key={file}
                        className="inline-flex items-center gap-1 rounded border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-2 py-0.5 font-mono text-[11px] text-[var(--text-secondary)]"
                      >
                        <FileCode2 className="h-3 w-3" aria-hidden="true" />
                        {file}
                      </span>
                    ))}
                  </div>
                )}
              </div>

              {selectedMatch.retrievedChunks.length > 0 && (
                <div className="space-y-2">
                  <div className="text-[11px] font-medium uppercase tracking-wider text-[var(--text-secondary)]">
                    Evidence Excerpts ({selectedMatch.retrievedChunks.length})
                  </div>
                  {selectedMatch.retrievedChunks.map((chunk) => (
                    <div
                      key={chunk.chunkId}
                      className="rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-2.5"
                    >
                      <div className="mb-1 flex items-center justify-between font-mono text-[10px] text-[var(--text-secondary)]">
                        <span>{chunk.chunkType}</span>
                        <span>chunk #{chunk.chunkId}</span>
                      </div>
                      <pre className="max-h-40 overflow-auto font-mono text-[11px] leading-relaxed text-[var(--text-primary)] whitespace-pre-wrap">
                        {chunk.contentRedacted}
                      </pre>
                    </div>
                  ))}
                </div>
              )}
            </CardContent>
          </Card>
        )}

        {/* RIGHT: Retrieval & Verifier Evidence */}
        {selectedMatch && (
          <Card className="min-w-0">
            <div className="border-b border-[var(--border-subtle)] bg-[var(--bg-sidebar)] px-4 py-2.5 flex items-center justify-between">
              <span className="text-xs font-semibold text-[var(--text-primary)]">
                Retrieval Evidence
              </span>
              <Badge variant={selectedMatch.confidenceBand === "HIGH" ? "verified" : "accent"}>
                {selectedMatch.confidenceBand}
              </Badge>
            </div>
            <CardContent className="space-y-4 p-4">
              <div className="flex items-center justify-between">
                <ConfidenceMeter
                  score={selectedMatch.score}
                  band={selectedMatch.confidenceBand}
                />
              </div>

              <WhyMatchedBars signals={selectedMatch.matchedSignals} />

              <div className="space-y-2 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-3 text-xs">
                <div className="flex items-center justify-between">
                  <span className="text-[var(--text-secondary)]">Exact Signature</span>
                  <span className="font-mono text-[var(--text-primary)]">
                    {selectedMatch.matchedSignals.exactSignatureMatch ? "YES" : "NO"}
                  </span>
                </div>
                <div className="flex items-center justify-between">
                  <span className="text-[var(--text-secondary)]">RRF Raw Score</span>
                  <span className="font-mono text-[var(--text-primary)]">
                    {selectedMatch.matchedSignals.rrfScore.toFixed(4)}
                  </span>
                </div>
                <div className="flex items-center justify-between">
                  <span className="text-[var(--text-secondary)]">Feedback Boost</span>
                  <span className="font-mono text-[var(--text-primary)]">
                    +{selectedMatch.matchedSignals.feedbackBoost.toFixed(4)}
                  </span>
                </div>
                <div className="flex items-center justify-between">
                  <span className="text-[var(--text-secondary)]">Link Provenance</span>
                  <span className="font-mono text-[11px] text-[var(--text-primary)]">
                    {selectedMatch.linkSource}
                  </span>
                </div>
                <div className="flex items-center justify-between border-t border-[var(--border-subtle)] pt-2">
                  <span className="text-[var(--text-secondary)]">Verifier Decision</span>
                  <span className="inline-flex items-center gap-1 font-medium text-[var(--status-verified-fg)]">
                    <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
                    Allowed
                  </span>
                </div>
              </div>
            </CardContent>
          </Card>
        )}
      </div>
    </section>
  );
}
