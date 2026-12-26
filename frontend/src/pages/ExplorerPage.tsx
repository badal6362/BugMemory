import * as React from "react";
import { Link } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import {
  ArrowUpRight,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  Copy,
  Database,
  FilterX,
  GitCommitHorizontal,
  RefreshCw,
  Search,
  ShieldAlert,
} from "lucide-react";
import { bugMemoryApi } from "@/api/client";
import { useSession } from "@/context/SessionContext";
import { SafeText } from "@/components/SafeText";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";

type SortOption = "issue-desc" | "issue-asc" | "repo" | "exception";
type VerificationFilter = "all" | "verified" | "unlinked";

const PAGE_SIZE = 12;

export function ExplorerPage() {
  const { selectedRepo, setSelectedRepo } = useSession();
  const [searchQuery, setSearchQuery] = React.useState("");
  const [repoFilter, setRepoFilter] = React.useState(selectedRepo);
  const [exceptionFilter, setExceptionFilter] = React.useState("");
  const [verificationFilter, setVerificationFilter] = React.useState<VerificationFilter>("all");
  const [sortBy, setSortBy] = React.useState<SortOption>("issue-desc");
  const [page, setPage] = React.useState(1);
  const [expandedId, setExpandedId] = React.useState<number | null>(null);
  const [selectedIds, setSelectedIds] = React.useState<number[]>([]);
  const [copiedSha, setCopiedSha] = React.useState<string | null>(null);

  React.useEffect(() => {
    setRepoFilter(selectedRepo);
  }, [selectedRepo]);

  const reposQuery = useQuery({
    queryKey: ["repos"],
    queryFn: () => bugMemoryApi.listRepos(),
  });

  const bugsQuery = useQuery({
    queryKey: ["bugs-explorer"],
    queryFn: () => bugMemoryApi.listBugs(),
  });

  const bugs = bugsQuery.data ?? [];
  const repos = reposQuery.data ?? [];

  const distinctExceptions = React.useMemo(() => {
    const set = new Set<string>();
    for (const b of bugs) {
      if (b.exceptionType) set.add(b.exceptionType);
    }
    return Array.from(set).sort();
  }, [bugs]);

  const filteredBugs = React.useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    const list = bugs.filter((b) => {
      if (repoFilter && b.repositoryFullName !== repoFilter) return false;
      if (exceptionFilter && b.exceptionType !== exceptionFilter) return false;
      const hasSha = Boolean(b.commitSha && b.commitSha.trim().length > 0);
      if (verificationFilter === "verified" && !hasSha) return false;
      if (verificationFilter === "unlinked" && hasSha) return false;
      if (q) {
        const hay = `${b.githubNumber} #${b.githubNumber} ${b.repositoryFullName} ${b.titleRedacted} ${b.exceptionType} ${b.traceSignature} ${b.commitSha ?? ""}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });

    list.sort((a, b) => {
      if (sortBy === "issue-asc") return a.githubNumber - b.githubNumber;
      if (sortBy === "repo") return a.repositoryFullName.localeCompare(b.repositoryFullName);
      if (sortBy === "exception") return a.exceptionType.localeCompare(b.exceptionType);
      return b.githubNumber - a.githubNumber;
    });
    return list;
  }, [bugs, exceptionFilter, repoFilter, searchQuery, sortBy, verificationFilter]);

  const totalPages = Math.max(1, Math.ceil(filteredBugs.length / PAGE_SIZE));
  const safePage = Math.min(page, totalPages);
  const pageItems = filteredBugs.slice((safePage - 1) * PAGE_SIZE, safePage * PAGE_SIZE);

  React.useEffect(() => {
    setPage(1);
  }, [searchQuery, repoFilter, exceptionFilter, verificationFilter, sortBy]);

  function handleClearFilters() {
    setSearchQuery("");
    setRepoFilter("");
    setSelectedRepo("");
    setExceptionFilter("");
    setVerificationFilter("all");
    setSortBy("issue-desc");
  }

  function toggleSelectRow(id: number) {
    setSelectedIds((prev) =>
      prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id]
    );
  }

  function toggleSelectAllPage() {
    const pageIds = pageItems.map((b) => b.bugRecordId);
    const allSelected = pageIds.length > 0 && pageIds.every((id) => selectedIds.includes(id));
    if (allSelected) {
      setSelectedIds((prev) => prev.filter((id) => !pageIds.includes(id)));
    } else {
      setSelectedIds((prev) => Array.from(new Set([...prev, ...pageIds])));
    }
  }

  async function handleCopySha(sha: string) {
    try {
      await navigator.clipboard?.writeText(sha);
      setCopiedSha(sha);
      window.setTimeout(() => setCopiedSha(null), 1500);
    } catch {
      // Clipboard blocked in non-HTTPS or headless test environment; no-op
    }
  }

  const hasFilters = Boolean(
    searchQuery || repoFilter || exceptionFilter || verificationFilter !== "all" || sortBy !== "issue-desc"
  );

  return (
    <div className="space-y-4">
      {/* Header Toolbar */}
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[var(--border-subtle)] pb-3">
        <div>
          <div className="font-mono text-[10px] uppercase tracking-widest text-[var(--accent-primary)]">
            02 // BUG_MEMORY_EXPLORER
          </div>
          <div className="flex items-center gap-2">
            <Database className="h-4 w-4 text-[var(--accent-primary)]" aria-hidden="true" />
            <h1 className="font-display text-lg font-bold tracking-tight text-[var(--text-primary)]">
              Bug Memory Explorer
            </h1>
            <Badge variant="neutral" className="font-mono">
              {bugs.length}_INDEXED
            </Badge>
          </div>
          <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
            Tenant-scoped GitHub issues, canonical trace signatures, and verified fix commits.
          </p>
        </div>

        <div className="flex items-center gap-2">
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => void bugsQuery.refetch()}
            disabled={bugsQuery.isFetching}
          >
            <RefreshCw className={cn("h-3.5 w-3.5", bugsQuery.isFetching && "animate-spin")} aria-hidden="true" />
            <span>Refresh</span>
          </Button>
          <Button asChild size="sm">
            <Link to="/">
              <Search className="h-3.5 w-3.5" aria-hidden="true" />
              <span>New Search</span>
            </Link>
          </Button>
        </div>
      </div>

      {/* GitHub Issues Filter Bar */}
      <div className="flex flex-wrap items-center gap-2 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-2.5">
        <div className="relative flex-1 min-w-[210px]">
          <Search className="pointer-events-none absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-[var(--text-secondary)]" aria-hidden="true" />
          <input
            type="search"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            aria-label="Search indexed bugs"
            placeholder="is:bug search #issue, title, signature, or SHA..."
            className="h-8 w-full rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] pl-8 pr-3 font-mono text-xs text-[var(--text-primary)] placeholder:text-[var(--text-secondary)]/70"
          />
        </div>

        <select
          value={repoFilter}
          onChange={(e) => {
            setRepoFilter(e.target.value);
            setSelectedRepo(e.target.value);
          }}
          aria-label="Filter by repository"
          className="h-8 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-2.5 text-xs text-[var(--text-primary)]"
        >
          <option value="">All repositories</option>
          {repos.map((r) => (
            <option key={r.id} value={r.fullName}>
              {r.fullName}
            </option>
          ))}
        </select>

        <select
          value={exceptionFilter}
          onChange={(e) => setExceptionFilter(e.target.value)}
          aria-label="Filter by exception type"
          className="h-8 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-2.5 font-mono text-xs text-[var(--text-primary)]"
        >
          <option value="">All exceptions</option>
          {distinctExceptions.map((ex) => (
            <option key={ex} value={ex}>
              {ex}
            </option>
          ))}
        </select>

        <select
          value={verificationFilter}
          onChange={(e) => setVerificationFilter(e.target.value as VerificationFilter)}
          aria-label="Filter by verification status"
          className="h-8 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-2.5 text-xs text-[var(--text-primary)]"
        >
          <option value="all">All verification states</option>
          <option value="verified">Linked fix SHA</option>
          <option value="unlinked">Unlinked / pending</option>
        </select>

        <select
          value={sortBy}
          onChange={(e) => setSortBy(e.target.value as SortOption)}
          aria-label="Sort bug records"
          className="h-8 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-2.5 text-xs text-[var(--text-primary)]"
        >
          <option value="issue-desc">Sort: Issue # desc</option>
          <option value="issue-asc">Sort: Issue # asc</option>
          <option value="repo">Sort: Repository</option>
          <option value="exception">Sort: Exception</option>
        </select>

        {hasFilters && (
          <Button type="button" variant="ghost" size="sm" onClick={handleClearFilters}>
            <FilterX className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Clear</span>
          </Button>
        )}
      </div>

      {/* Table Header Strip + Bulk status */}
      <div className="overflow-hidden rounded-md border border-[var(--border-subtle)] bg-[var(--bg-surface)]">
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--border-subtle)] bg-[var(--bg-sidebar)] px-3 py-2 text-xs text-[var(--text-secondary)]">
          <div className="flex items-center gap-3">
            <span className="font-semibold text-[var(--text-primary)]">
              {filteredBugs.length} matching {filteredBugs.length === 1 ? "issue" : "issues"}
            </span>
            {selectedIds.length > 0 && (
              <span className="rounded bg-[var(--accent-primary)]/15 px-2 py-0.5 font-mono text-[11px] text-[var(--accent-primary)]">
                {selectedIds.length} selected
              </span>
            )}
          </div>
          <span className="font-mono text-[11px]">
            Page {safePage} of {totalPages}
          </span>
        </div>

        <div className="overflow-x-auto">
          <table className="w-full border-collapse text-left text-xs">
            <thead>
              <tr className="border-b border-[var(--border-subtle)] bg-[var(--bg-sidebar)]/60 text-[11px] font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
                <th className="w-8 px-2.5 py-2">
                  <input
                    type="checkbox"
                    aria-label="Select all issues on page"
                    checked={pageItems.length > 0 && pageItems.every((b) => selectedIds.includes(b.bugRecordId))}
                    onChange={toggleSelectAllPage}
                    className="h-3.5 w-3.5 accent-[var(--accent-primary)] cursor-pointer"
                  />
                </th>
                <th className="px-2.5 py-2">Issue &amp; Bug Title</th>
                <th className="px-2.5 py-2">Repository</th>
                <th className="px-2.5 py-2">Exception</th>
                <th className="px-2.5 py-2">Signature</th>
                <th className="px-2.5 py-2">Fix SHA</th>
                <th className="px-2.5 py-2">Status</th>
                <th className="px-2.5 py-2 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[var(--border-subtle)]">
              {bugsQuery.isLoading ? (
                <tr>
                  <td colSpan={8} className="px-4 py-8 text-center text-[var(--text-secondary)]">
                    Loading indexed bug records...
                  </td>
                </tr>
              ) : pageItems.length === 0 ? (
                <tr>
                  <td colSpan={8} className="px-4 py-10 text-center text-[var(--text-secondary)]">
                    No bug records match your current filters.
                  </td>
                </tr>
              ) : (
                pageItems.map((bug) => {
                  const isExpanded = expandedId === bug.bugRecordId;
                  const hasSha = Boolean(bug.commitSha && bug.commitSha.trim());
                  return (
                    <React.Fragment key={bug.bugRecordId}>
                      <tr className="hover:bg-[var(--bg-elevated)]/65 transition-colors">
                        <td className="px-2.5 py-2.5 align-top">
                          <input
                            type="checkbox"
                            aria-label={`Select issue #${bug.githubNumber}`}
                            checked={selectedIds.includes(bug.bugRecordId)}
                            onChange={() => toggleSelectRow(bug.bugRecordId)}
                            className="mt-0.5 h-3.5 w-3.5 accent-[var(--accent-primary)] cursor-pointer"
                          />
                        </td>
                        <td className="px-2.5 py-2.5 max-w-[260px]">
                          <div className="flex items-start gap-1.5">
                            <span className="font-mono font-semibold text-[var(--text-secondary)] shrink-0">
                              #{bug.githubNumber}
                            </span>
                            <Link
                              to={`/bug/${bug.bugRecordId}`}
                              className="font-medium text-[var(--text-primary)] hover:text-[var(--accent-primary)] hover:underline line-clamp-2"
                            >
                              <SafeText text={bug.titleRedacted} />
                            </Link>
                          </div>
                        </td>
                        <td className="px-2.5 py-2.5 whitespace-nowrap font-mono text-[11px] text-[var(--text-secondary)]">
                          {bug.repositoryFullName}
                        </td>
                        <td className="px-2.5 py-2.5 whitespace-nowrap">
                          <Badge variant="accent" className="font-mono">
                            {bug.exceptionType}
                          </Badge>
                        </td>
                        <td className="px-2.5 py-2.5 max-w-[175px]">
                          <code
                            title={bug.traceSignature}
                            className="block truncate font-mono text-[11px] text-[var(--text-secondary)]"
                          >
                            {bug.traceSignature || "—"}
                          </code>
                        </td>
                        <td className="px-2.5 py-2.5 whitespace-nowrap font-mono text-[11px]">
                          {hasSha ? (
                            <button
                              type="button"
                              onClick={() => void handleCopySha(bug.commitSha!)}
                              title="Copy commit SHA"
                              className="inline-flex items-center gap-1 rounded border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-1.5 py-0.5 text-[var(--text-primary)] hover:border-[var(--border-strong)] cursor-pointer"
                            >
                              <GitCommitHorizontal className="h-3 w-3 text-[var(--text-secondary)]" aria-hidden="true" />
                              <span>{bug.commitSha!.slice(0, 7)}</span>
                              {copiedSha === bug.commitSha ? (
                                <Check className="h-3 w-3 text-[var(--status-verified-fg)]" aria-hidden="true" />
                              ) : (
                                <Copy className="h-2.5 w-2.5 text-[var(--text-secondary)]" aria-hidden="true" />
                              )}
                            </button>
                          ) : (
                            <span className="text-[var(--text-secondary)]">pending</span>
                          )}
                        </td>
                        <td className="px-2.5 py-2.5 whitespace-nowrap">
                          {hasSha ? (
                            <Badge variant="verified">
                              <CheckCircle2 className="h-3 w-3" aria-hidden="true" />
                              <span>Fixed</span>
                            </Badge>
                          ) : (
                            <Badge variant="warn">
                              <ShieldAlert className="h-3 w-3" aria-hidden="true" />
                              <span>Unlinked</span>
                            </Badge>
                          )}
                        </td>
                        <td className="px-2.5 py-2.5 whitespace-nowrap text-right">
                          <div className="inline-flex items-center gap-1">
                            <button
                              type="button"
                              onClick={() =>
                                setExpandedId((prev) =>
                                  prev === bug.bugRecordId ? null : bug.bugRecordId
                                )
                              }
                              aria-expanded={isExpanded}
                              aria-label={`Toggle details for #${bug.githubNumber}`}
                              className="inline-flex h-7 w-7 items-center justify-center rounded border border-[var(--border-subtle)] bg-[var(--bg-inset)] text-[var(--text-secondary)] hover:text-[var(--text-primary)] cursor-pointer"
                            >
                              <ChevronDown
                                className={cn("h-3.5 w-3.5 transition-transform", isExpanded && "rotate-180")}
                                aria-hidden="true"
                              />
                            </button>
                            <Link
                              to={`/bug/${bug.bugRecordId}`}
                              className="inline-flex h-7 items-center gap-1 rounded border border-[var(--border-subtle)] bg-[var(--bg-elevated)] px-2 text-[11px] font-medium text-[var(--text-primary)] hover:border-[var(--border-strong)] no-underline"
                            >
                              <span>Inspect</span>
                              <ArrowUpRight className="h-3 w-3" aria-hidden="true" />
                            </Link>
                          </div>
                        </td>
                      </tr>

                      {isExpanded && (
                        <tr className="bg-[var(--bg-inset)]/70">
                          <td colSpan={8} className="px-4 py-3">
                            <div className="flex flex-wrap items-center justify-between gap-3">
                              <div className="space-y-1 min-w-0">
                                <div className="text-[11px] uppercase tracking-wider text-[var(--text-secondary)]">
                                  Full Canonical Trace Signature
                                </div>
                                <code className="block break-all font-mono text-xs text-[var(--text-primary)]">
                                  {bug.traceSignature || "Unavailable"}
                                </code>
                              </div>
                              <Link
                                to={`/bug/${bug.bugRecordId}`}
                                className="inline-flex items-center gap-1.5 rounded-md border border-[var(--accent-primary)]/40 bg-[var(--accent-primary)]/12 px-3 py-1.5 text-xs font-medium text-[var(--accent-primary)] hover:underline no-underline"
                              >
                                <span>Open Investigation Workspace</span>
                                <ArrowUpRight className="h-3.5 w-3.5" aria-hidden="true" />
                              </Link>
                            </div>
                          </td>
                        </tr>
                      )}
                    </React.Fragment>
                  );
                })
              )}
            </tbody>
          </table>
        </div>

        {/* Pagination Footer */}
        {filteredBugs.length > PAGE_SIZE && (
          <div className="flex items-center justify-between border-t border-[var(--border-subtle)] bg-[var(--bg-sidebar)] px-3 py-2 text-xs">
            <span className="text-[var(--text-secondary)]">
              Showing {(safePage - 1) * PAGE_SIZE + 1}–{Math.min(safePage * PAGE_SIZE, filteredBugs.length)} of{" "}
              {filteredBugs.length}
            </span>
            <div className="flex items-center gap-1.5">
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="h-7 px-2"
                disabled={safePage <= 1}
                onClick={() => setPage((p) => Math.max(1, p - 1))}
              >
                <ChevronLeft className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Previous</span>
              </Button>
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="h-7 px-2"
                disabled={safePage >= totalPages}
                onClick={() => setPage((p) => Math.min(totalPages, p + 1))}
              >
                <span>Next</span>
                <ChevronRight className="h-3.5 w-3.5" aria-hidden="true" />
              </Button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
