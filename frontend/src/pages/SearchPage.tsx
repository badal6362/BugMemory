import * as React from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { CheckCircle2, ChevronDown, ChevronRight, Crosshair, FileCode2, Loader2, Terminal, XCircle } from "lucide-react";
import { bugMemoryApi } from "@/api/client";
import { SAMPLE_JAVA_TRACE } from "@/lib/sampleTraces";
import type { SearchResponseDto } from "@/api/types";
import { scanAndRedactInput } from "@/lib/security";
import { useSession } from "@/context/SessionContext";
import { TracePasteEditor } from "@/components/search/TracePasteEditor";
import { ResultList } from "@/components/results/ResultList";
import { Button } from "@/components/ui/button";

export function SearchPage() {
  const {
    notifyHttpError,
    touchActivity,
    addHistoryEntry,
    activeTrace,
    setActiveTrace,
    selectedRepo,
    setSelectedRepo,
  } = useSession();
  const [traceText, setTraceText] = React.useState(activeTrace);
  const [repository, setRepository] = React.useState(selectedRepo);
  const [searchResult, setSearchResult] = React.useState<SearchResponseDto | null>(null);
  const [searchError, setSearchError] = React.useState<string | null>(null);
  const [terminalOpen, setTerminalOpen] = React.useState(false);

  React.useEffect(() => {
    setRepository(selectedRepo);
  }, [selectedRepo]);

  const handleRepositoryChange = React.useCallback(
    (nextRepo: string) => {
      setRepository(nextRepo);
      setSelectedRepo(nextRepo);
    },
    [setSelectedRepo]
  );

  const handleTraceChange = React.useCallback(
    (next: string) => {
      setTraceText(next);
      setActiveTrace(next);
    },
    [setActiveTrace]
  );

  const reposQuery = useQuery({
    queryKey: ["repos"],
    queryFn: () => bugMemoryApi.listRepos(),
  });

  const searchMutation = useMutation({
    mutationFn: (vars: { stackTrace: string; repository: string | null }) =>
      bugMemoryApi.search(vars),
    onSuccess: (data, vars) => {
      setSearchError(null);
      setSearchResult(data);
      touchActivity();
      addHistoryEntry({
        id: `${Date.now()}`,
        createdAt: new Date().toISOString(),
        repository: vars.repository,
        traceSignature: data.parsedTrace.traceSignature,
        exceptionType: data.parsedTrace.primaryExceptionSimple,
        matchCount: data.matches.length,
        weakMatch: data.weakMatch,
        redactedTraceSnippet: data.parsedTrace.normalizedMessage,
      });
    },
    onError: (err) => {
      notifyHttpError(err);
      setSearchError(err instanceof Error ? err.message : "Search failed");
      setTerminalOpen(true);
    },
  });

  function handleSearch(redactedTrace: string, repoScope: string | null) {
    setSearchError(null);
    setTerminalOpen(true);
    searchMutation.mutate({ stackTrace: redactedTrace, repository: repoScope });
  }

  function handleClear() {
    handleTraceChange("");
    setSearchResult(null);
    setSearchError(null);
    setTerminalOpen(false);
    searchMutation.reset();
  }

  function handleClearRepoFilterAndRetry() {
    handleRepositoryChange("");
    const redacted = scanAndRedactInput(traceText).redactedText;
    if (redacted.trim()) {
      handleSearch(redacted, null);
    }
  }

  const stageRows = React.useMemo(() => {
    const running = searchMutation.isPending;
    const hasResult = searchResult !== null;
    const hasErr = searchError !== null;
    const topMatch = searchResult?.matches[0];

    return [
      {
        code: "[01]",
        label: "Signature extraction",
        state: running ? "running" : hasErr ? "error" : hasResult ? "done" : "idle",
        detail: hasResult
          ? searchResult.parsedTrace.traceSignature || searchResult.parsedTrace.primaryExceptionSimple
          : running
            ? "Parsing Java exception & application frames..."
            : "Ready",
      },
      {
        code: "[02]",
        label: "Keyword retrieval",
        state: running ? "running" : hasErr ? "error" : hasResult ? "done" : "idle",
        detail: hasResult
          ? topMatch?.matchedSignals.keywordRank != null
            ? `BM25/FTS rank #${topMatch.matchedSignals.keywordRank} (${topMatch.matchedSignals.keywordStrength}%)`
            : `${searchResult.matches.length} candidates scored`
          : "PostgreSQL GIN / tsvector",
      },
      {
        code: "[03]",
        label: "Vector retrieval",
        state: running ? "running" : hasErr ? "error" : hasResult ? "done" : "idle",
        detail: hasResult
          ? topMatch?.matchedSignals.vectorRank != null
            ? `Embedding rank #${topMatch.matchedSignals.vectorRank} (${topMatch.matchedSignals.vectorStrength}%)`
            : "Cosine similarity evaluated"
          : "pgvector HNSW index",
      },
      {
        code: "[04]",
        label: "Reciprocal rank fusion",
        state: running ? "running" : hasErr ? "error" : hasResult ? "done" : "idle",
        detail: hasResult
          ? `${searchResult.matches.length} ranked (${searchResult.collapsedDuplicates} dupes collapsed, threshold ${searchResult.confidenceThreshold.toFixed(4)})`
          : "RRF k=60 + exact-signature boost",
      },
      {
        code: "[05]",
        label: "Verifier gate",
        state: running ? "running" : hasErr ? "error" : hasResult ? "done" : "idle",
        detail: hasErr
          ? searchError
          : hasResult
            ? searchResult.weakMatch
              ? `Rejected weak candidates (${searchResult.statusMessage})`
              : "Evidence links & stale-fix checks complete"
            : "Enforces verified citations & safe commit URLs",
      },
    ] as const;
  }, [searchMutation.isPending, searchResult, searchError]);

  return (
    <div className="space-y-4">
      <TracePasteEditor
        value={traceText}
        onChange={handleTraceChange}
        repository={repository}
        onRepositoryChange={handleRepositoryChange}
        repos={reposQuery.data ?? []}
        reposLoading={reposQuery.isLoading}
        isSearching={searchMutation.isPending}
        onSearch={handleSearch}
        onClear={handleClear}
      />

      {/* D. Collapsible Developer Console Execution Panel */}
      <section
        aria-label="Execution pipeline log"
        className="overflow-hidden rounded-md border border-[var(--border-subtle)] bg-[var(--bg-sidebar)]"
      >
        <button
          type="button"
          onClick={() => setTerminalOpen((o) => !o)}
          aria-expanded={terminalOpen}
          className="flex w-full items-center justify-between bg-[var(--bg-surface)] px-3 py-1.5 text-left text-xs font-medium text-[var(--text-primary)] hover:bg-[var(--bg-elevated)] cursor-pointer"
        >
          <span className="flex items-center gap-2 font-mono">
            {terminalOpen ? <ChevronDown className="h-3.5 w-3.5" /> : <ChevronRight className="h-3.5 w-3.5" />}
            <Terminal className="h-3.5 w-3.5 text-[var(--accent-primary)]" aria-hidden="true" />
            <span>Execution Console</span>
            <span className="text-[var(--text-secondary)]">
              &mdash;{" "}
              {searchMutation.isPending
                ? "Running 5-stage deterministic pipeline..."
                : searchError
                  ? "Error encountered"
                  : searchResult
                    ? `Completed (${searchResult.matches.length} matches)`
                    : "5 pipeline stages standby"}
            </span>
          </span>
          <span className="font-mono text-[10px] text-[var(--text-secondary)]">
            {terminalOpen ? "Collapse" : "Expand"}
          </span>
        </button>

        {terminalOpen && (
          <div className="border-t border-[var(--border-subtle)] px-3 py-2.5 font-mono text-xs space-y-1.5">
            {stageRows.map((stage) => (
              <div key={stage.code} className="flex flex-wrap items-center gap-2">
                {stage.state === "running" ? (
                  <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--accent-primary)] shrink-0" />
                ) : stage.state === "done" ? (
                  <CheckCircle2 className="h-3.5 w-3.5 text-[var(--status-verified-fg)] shrink-0" />
                ) : stage.state === "error" ? (
                  <XCircle className="h-3.5 w-3.5 text-[var(--status-danger-fg)] shrink-0" />
                ) : (
                  <span className="inline-block h-3.5 w-3.5 text-center text-[var(--text-secondary)]">&middot;</span>
                )}
                <span className="font-semibold text-[var(--accent-primary)]">{stage.code}</span>
                <span className="w-44 text-[var(--text-primary)]">{stage.label}</span>
                <span className={stage.state === "error" ? "text-[var(--status-danger-fg)]" : "text-[var(--text-secondary)]"}>
                  {stage.detail}
                </span>
              </div>
            ))}
          </div>
        )}
      </section>

      {searchError && (
        <div
          role="alert"
          className="rounded-md border border-[var(--status-danger-border)] bg-[var(--status-danger-bg)] px-4 py-2.5 text-xs text-[var(--status-danger-fg)]"
        >
          {searchError}
        </div>
      )}

      <ResultList
        loading={searchMutation.isPending}
        result={searchResult}
        queryTrace={scanAndRedactInput(traceText).redactedText}
        hasRepositoryFilter={Boolean(repository.trim())}
        onClearRepositoryFilter={handleClearRepoFilterAndRetry}
      />

      {!searchMutation.isPending && !searchResult && !searchError && (
        <div className="tech-grid-surface flex flex-wrap items-center justify-between gap-3 rounded-[3px] border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-4 py-4">
          <div className="flex items-start gap-2.5">
            <FileCode2 className="mt-0.5 h-4 w-4 text-[var(--accent-primary)]" aria-hidden="true" />
            <div>
              <p className="font-mono text-xs font-semibold text-[var(--text-primary)]">
                ZERO_HALLUCINATION_POLICY // LOCAL REDACTION ACTIVE
              </p>
              <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
                Secrets are stripped client-side before transmission; weak candidates below RRF confidence threshold are strictly suppressed.
              </p>
            </div>
          </div>
          {!traceText.trim() && (
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="font-mono"
              onClick={() => handleTraceChange(SAMPLE_JAVA_TRACE)}
            >
              <Crosshair className="h-3.5 w-3.5 text-[var(--accent-primary)]" aria-hidden="true" />
              <span>Insert sample trace</span>
            </Button>
          )}
        </div>
      )}
    </div>
  );
}
