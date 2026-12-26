import { SearchX } from "lucide-react";
import type { ParsedStackTraceDto } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Badge } from "@/components/ui/badge";

interface NoSimilarBugStateProps {
  parsedTrace: ParsedStackTraceDto;
  statusMessage: string;
  confidenceThreshold: number;
  hasRepositoryFilter: boolean;
  onClearRepositoryFilter: () => void;
}

export function NoSimilarBugState({
  parsedTrace,
  statusMessage,
  confidenceThreshold,
  hasRepositoryFilter,
  onClearRepositoryFilter,
}: NoSimilarBugStateProps) {
  return (
    <Card data-testid="no-similar-bug-state">
      <CardContent className="space-y-4 py-8">
        <div className="flex items-start gap-3">
          <div className="rounded-lg border border-[var(--border-strong)] bg-[var(--bg-elevated)] p-2.5 text-[var(--text-secondary)]">
            <SearchX className="h-5 w-5" aria-hidden="true" />
          </div>
          <div className="space-y-1">
            <h2 className="text-base font-semibold text-[var(--text-primary)]">
              No similar bug found
            </h2>
            <p className="text-sm text-[var(--text-secondary)]">
              {statusMessage} BugMemory refuses to invent explanations or show weak matches below
              the <span className="font-mono">{confidenceThreshold.toFixed(4)}</span> confidence gate.
            </p>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-3 py-2.5 text-xs">
          <span className="text-[var(--text-secondary)]">Query signature evaluated:</span>
          <Badge variant="neutral" className="font-mono">
            {parsedTrace.traceSignature || parsedTrace.primaryExceptionSimple}
          </Badge>
        </div>

        <div className="flex flex-wrap items-center gap-3 text-xs text-[var(--text-secondary)]">
          <span>Suggestions:</span>
          <span>&bull; Include full &ldquo;Caused by:&rdquo; exception chain</span>
          <span>&bull; Verify the target repo has finished syncing in Admin</span>
          {hasRepositoryFilter && (
            <Button type="button" size="sm" variant="outline" onClick={onClearRepositoryFilter}>
              Search across all authorized repositories
            </Button>
          )}
        </div>
      </CardContent>
    </Card>
  );
}
