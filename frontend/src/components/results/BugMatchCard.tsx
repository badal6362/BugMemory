import * as React from "react";
import { Link } from "react-router-dom";
import {
  AlertTriangle,
  ArrowRight,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  ExternalLink,
  GitCommitHorizontal,
  ShieldAlert,
} from "lucide-react";
import type { BugMatchDto } from "@/api/types";
import { isSafeCommitUrl } from "@/lib/security";
import { SafeText } from "@/components/SafeText";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { ConfidenceMeter } from "./ConfidenceMeter";
import { WhyMatchedBars } from "./WhyMatchedBars";
import { FeedbackWidget } from "@/components/feedback/FeedbackWidget";

interface BugMatchCardProps {
  rank: number;
  match: BugMatchDto;
  queryTrace: string;
}

function formatDate(iso: string): string {
  const parsed = new Date(iso);
  if (Number.isNaN(parsed.getTime())) {
    return iso;
  }
  return parsed.toISOString().slice(0, 10);
}

export function BugMatchCard({ rank, match, queryTrace }: BugMatchCardProps) {
  const [showDuplicates, setShowDuplicates] = React.useState(false);
  const safeCommit = isSafeCommitUrl(match.commitUrl, match.commitUrlVerified);

  return (
    <Card data-testid={`bug-match-card-${match.bugRecordId}`} className="transition-colors hover:border-[var(--border-strong)]">
      <CardContent className="space-y-4 p-5">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="space-y-1.5 max-w-2xl">
            <div className="flex flex-wrap items-center gap-2 text-xs text-[var(--text-secondary)]">
              <span className="font-mono font-semibold text-[var(--accent-primary)]">
                Match #{rank}
              </span>
              <span>&middot;</span>
              <span className="font-mono">{match.repositoryFullName}</span>
              <span>#{match.githubNumber}</span>
              <span>&middot;</span>
              <span>Fixed {formatDate(match.fixedAt)}</span>
            </div>

            <h2 className="text-base font-semibold leading-snug text-[var(--text-primary)]">
              <SafeText text={match.titleRedacted} />
            </h2>

            <div className="flex flex-wrap items-center gap-2 pt-0.5">
              <Badge variant="accent" className="font-mono">
                {match.exceptionType}
              </Badge>
              {match.staleFixInfo.stale ? (
                <Badge variant="warn" data-testid="stale-fix-badge">
                  <AlertTriangle className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Stale fix ({match.staleFixInfo.newerFixCount} newer)</span>
                </Badge>
              ) : (
                <Badge variant="verified">
                  <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Fix verified clean</span>
                </Badge>
              )}
              <Badge variant="neutral">
                Link confidence {match.linkConfidence.toFixed(2)}
              </Badge>
            </div>
          </div>

          <ConfidenceMeter score={match.score} band={match.confidenceBand} />
        </div>

        {match.staleFixInfo.stale && (
          <div
            role="status"
            data-testid="card-stale-warning"
            className="flex items-start gap-2 rounded-md border border-[var(--status-warn-border)] bg-[var(--status-warn-bg)] px-3 py-2 text-xs text-[var(--status-warn-fg)]"
          >
            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span>
              <strong>Files changed since this fix:</strong>{" "}
              <SafeText text={match.staleFixInfo.warningMessage} />
            </span>
          </div>
        )}

        <WhyMatchedBars signals={match.matchedSignals} />

        <div className="flex flex-wrap items-center justify-between gap-3 pt-1">
          <div className="flex flex-wrap items-center gap-2 text-xs">
            <span className="inline-flex items-center gap-1 rounded border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-2 py-1 font-mono text-[var(--text-secondary)]">
              <GitCommitHorizontal className="h-3.5 w-3.5" aria-hidden="true" />
              <span>{match.commitSha.slice(0, 10)}</span>
            </span>

            {safeCommit ? (
              <a
                href={match.commitUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="inline-flex items-center gap-1 text-xs font-medium text-[var(--accent-primary)] hover:underline"
              >
                <span>Verified GitHub commit</span>
                <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
              </a>
            ) : (
              <Badge variant="danger" data-testid="unsafe-commit-suppressed">
                <ShieldAlert className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Unverified commit URL suppressed</span>
              </Badge>
            )}

            {match.duplicateCount > 0 && (
              <button
                type="button"
                onClick={() => setShowDuplicates((v) => !v)}
                className="inline-flex items-center gap-1 rounded-md px-2 py-1 text-xs text-[var(--text-secondary)] hover:bg-[var(--bg-elevated)] hover:text-[var(--text-primary)] cursor-pointer"
                aria-expanded={showDuplicates}
              >
                <span>
                  {match.duplicateCount} duplicate{" "}
                  {match.duplicateCount === 1 ? "signature" : "signatures"} collapsed
                </span>
                {showDuplicates ? (
                  <ChevronUp className="h-3.5 w-3.5" aria-hidden="true" />
                ) : (
                  <ChevronDown className="h-3.5 w-3.5" aria-hidden="true" />
                )}
              </button>
            )}
          </div>

          <Button asChild size="sm" variant="outline">
            <Link
              to={`/bug/${match.bugRecordId}`}
              state={{ queryTrace, match }}
            >
              <span>Inspect trace &amp; fix</span>
              <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
            </Link>
          </Button>
        </div>

        {showDuplicates && match.duplicateCount > 0 && (
          <div className="rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-3 py-2 text-xs text-[var(--text-secondary)]">
            Collapsed duplicate issues sharing{" "}
            <code className="font-mono text-[var(--text-primary)]">{match.traceSignature}</code>:{" "}
            {match.duplicateBugNumbers.map((num) => `#${num}`).join(", ")}
          </div>
        )}

        <FeedbackWidget bugRecordId={match.bugRecordId} queryTrace={queryTrace} />
      </CardContent>
    </Card>
  );
}
