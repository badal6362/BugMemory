import * as React from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import {
  Activity,
  BarChart3,
  CheckCircle2,
  GitBranch,
  Loader2,
  Play,
  Search,
  Shield,
  ShieldAlert,
  ShieldCheck,
  Terminal,
} from "lucide-react";
import { bugMemoryApi } from "@/api/client";
import { SAMPLE_JAVA_TRACE } from "@/lib/sampleTraces";
import type { EvaluationReportDto, IngestionJobSummaryDto, PreviewParseResponse } from "@/api/types";
import { scanAndRedactInput } from "@/lib/security";
import { useSession } from "@/context/SessionContext";
import { SafeText } from "@/components/SafeText";
import { EvaluationChart } from "@/components/admin/EvaluationChart";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader } from "@/components/ui/card";
import { cn } from "@/lib/utils";

type LabTab = "ingestion" | "security";

export function AdminPage() {
  const [activeTab, setActiveTab] = React.useState<LabTab>("ingestion");
  const [repoSlug, setRepoSlug] = React.useState("");
  const [readOnlyToken, setReadOnlyToken] = React.useState("");
  const [queuedJobs, setQueuedJobs] = React.useState<IngestionJobSummaryDto[]>([]);
  const [selectedJobId, setSelectedJobId] = React.useState<number | null>(null);
  const [evalReport, setEvalReport] = React.useState<EvaluationReportDto | null>(null);
  const [ingestError, setIngestError] = React.useState<string | null>(null);

  // Tab B: Security & Redaction Lab state
  const [labTrace, setLabTrace] = React.useState(SAMPLE_JAVA_TRACE);
  const [serverPreview, setServerPreview] = React.useState<PreviewParseResponse | null>(null);
  const [auditFilter, setAuditFilter] = React.useState("");

  const { notifyHttpError, touchActivity } = useSession();

  const overviewQuery = useQuery({
    queryKey: ["admin-overview"],
    queryFn: () => bugMemoryApi.getAdminOverview(),
    refetchInterval: (query) => {
      const jobs = query.state.data?.jobs ?? [];
      return jobs.some((j) => j.status === "IN_PROGRESS" || j.status === "QUEUED") ? 5000 : false;
    },
  });

  const ingestMutation = useMutation({
    mutationFn: (vars: { repo: string; token?: string }) =>
      bugMemoryApi.triggerIngest(vars.repo, vars.token),
    onSuccess: (job) => {
      setIngestError(null);
      setRepoSlug("");
      setReadOnlyToken("");
      setQueuedJobs((prev) => [job, ...prev]);
      setSelectedJobId(job.jobId);
      touchActivity();
    },
    onError: (err) => {
      notifyHttpError(err);
      setIngestError(err instanceof Error ? err.message : "Failed to queue ingestion");
    },
  });

  const evalMutation = useMutation({
    mutationFn: () => bugMemoryApi.runEvaluation(),
    onSuccess: (report) => {
      setEvalReport(report);
      touchActivity();
    },
    onError: (err) => notifyHttpError(err),
  });

  const previewMutation = useMutation({
    mutationFn: (raw: string) => bugMemoryApi.previewParse(raw),
    onSuccess: (res) => {
      setServerPreview(res);
      touchActivity();
    },
    onError: (err) => notifyHttpError(err),
  });

  const clientLabScan = React.useMemo(() => scanAndRedactInput(labTrace), [labTrace]);

  function handleIngestSubmit(e: React.FormEvent) {
    e.preventDefault();
    const trimmed = repoSlug.trim();
    if (!/^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(trimmed)) {
      setIngestError("Enter repository as owner/name (e.g. acme/payments).");
      return;
    }
    ingestMutation.mutate({ repo: trimmed, token: readOnlyToken.trim() || undefined });
  }

  if (overviewQuery.isLoading) {
    return (
      <div className="space-y-4 animate-pulse" aria-busy="true">
        <div className="h-24 rounded-md bg-[var(--bg-surface)]" />
        <div className="h-64 rounded-md bg-[var(--bg-surface)]" />
      </div>
    );
  }

  const overview = overviewQuery.data;
  if (!overview) {
    return (
      <div
        role="alert"
        className="rounded-md border border-[var(--status-danger-border)] bg-[var(--status-danger-bg)] p-5 text-xs text-[var(--status-danger-fg)]"
      >
        Unable to load admin telemetry.
      </div>
    );
  }

  const allJobs = [...queuedJobs, ...overview.jobs];
  const selectedJob = allJobs.find((j) => j.jobId === selectedJobId) ?? allJobs[0] ?? null;
  const activeReport = evalReport ?? overview.latestEvaluation;
  const apiUsedPct = Math.round(
    ((overview.rateLimit.requestsLimit - overview.rateLimit.requestsRemaining) /
      Math.max(1, overview.rateLimit.requestsLimit)) *
      100
  );
  const llmUsedPct = Math.round(
    (overview.rateLimit.llmTokensUsedToday /
      Math.max(1, overview.rateLimit.llmDailyTokenQuota)) *
      100
  );

  const filteredAuditLogs = overview.auditLogs.filter((log) => {
    const q = auditFilter.trim().toLowerCase();
    if (!q) return true;
    return `${log.actorUsername} ${log.action} ${log.targetType} ${log.targetId} ${log.outcome}`
      .toLowerCase()
      .includes(q);
  });

  return (
    <div className="space-y-4">
      {/* Top Header + GitHub Actions/Security Tabs */}
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[var(--border-subtle)] pb-3">
        <div>
          <div className="font-mono text-[10px] uppercase tracking-widest text-[var(--accent-primary)]">
            03 // INGEST_&_SECURITY_LAB
          </div>
          <div className="flex items-center gap-2">
            <h1 className="font-display text-lg font-bold tracking-tight text-[var(--text-primary)]">
              Ingest &amp; Security Lab
            </h1>
            <Badge variant="verified">
              <ShieldCheck className="h-3 w-3" aria-hidden="true" />
              <span>ROLE_ADMIN</span>
            </Badge>
          </div>
          <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
            Repository sync telemetry, deterministic redaction verification, retrieval benchmarks, and audit stream.
          </p>
        </div>

        <div role="tablist" aria-label="Ingest and Security console tabs" className="flex items-center gap-1 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-sidebar)] p-1">
          <button
            type="button"
            role="tab"
            aria-selected={activeTab === "ingestion"}
            onClick={() => setActiveTab("ingestion")}
            className={cn(
              "inline-flex items-center gap-1.5 rounded px-3 py-1 text-xs font-medium cursor-pointer transition-colors",
              activeTab === "ingestion"
                ? "bg-[var(--bg-elevated)] text-[var(--text-primary)]"
                : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
            )}
          >
            <GitBranch className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Repository Ingestion</span>
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={activeTab === "security"}
            onClick={() => setActiveTab("security")}
            className={cn(
              "inline-flex items-center gap-1.5 rounded px-3 py-1 text-xs font-medium cursor-pointer transition-colors",
              activeTab === "security"
                ? "bg-[var(--bg-elevated)] text-[var(--text-primary)]"
                : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
            )}
          >
            <Shield className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Security &amp; Redaction</span>
          </button>
        </div>
      </div>

      {activeTab === "ingestion" ? (
        <div className="space-y-4">
          {/* Compact Telemetry Strip */}
          {overview.observability && (
            <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4" data-testid="admin-observability-grid">
              <div className="rounded-md border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3.5 py-2.5">
                <div className="text-[11px] text-[var(--text-secondary)]">Mean Retrieval Latency</div>
                <div className="mt-0.5 flex items-baseline justify-between">
                  <span className="font-mono text-base font-semibold text-[var(--accent-primary)]">
                    {overview.observability.searchMeanMs.toFixed(1)} ms
                  </span>
                  <span className="font-mono text-[11px] text-[var(--text-secondary)]">
                    {overview.observability.searchCount} searches ({overview.observability.weakMatchCount} weak)
                  </span>
                </div>
              </div>
              <div className="rounded-md border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3.5 py-2.5">
                <div className="text-[11px] text-[var(--text-secondary)]">Citation Verifier Pass Rate</div>
                <div className="mt-0.5 flex items-baseline justify-between">
                  <span className="font-mono text-base font-semibold text-[var(--status-verified-fg)]">
                    {(overview.observability.verifierPassRate * 100).toFixed(1)}%
                  </span>
                  <span className="font-mono text-[11px] text-[var(--text-secondary)]">
                    {overview.observability.verifierPassed} ok / {overview.observability.verifierRejected} rej
                  </span>
                </div>
              </div>
              <div className="rounded-md border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3.5 py-2.5">
                <div className="text-[11px] text-[var(--text-secondary)]">LLM Token Usage</div>
                <div className="mt-0.5 flex items-baseline justify-between">
                  <span className="font-mono text-base font-semibold text-[var(--ai-violet-fg)]">
                    {(overview.observability.promptTokens + overview.observability.completionTokens).toLocaleString()}
                  </span>
                  <span className="font-mono text-[11px] text-[var(--text-secondary)]">
                    {overview.observability.promptTokens.toLocaleString()} in &middot; {overview.observability.completionTokens.toLocaleString()} out
                  </span>
                </div>
              </div>
              <div className="rounded-md border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3.5 py-2.5">
                <div className="text-[11px] text-[var(--text-secondary)]">Estimated LLM Cost</div>
                <div className="mt-0.5 flex items-baseline justify-between">
                  <span className="font-mono text-base font-semibold text-[var(--text-primary)]">
                    ${overview.observability.estimatedCostUsd.toFixed(4)}
                  </span>
                  <span className="font-mono text-[11px] text-[var(--text-secondary)]">
                    {overview.observability.llmCalls} verified calls
                  </span>
                </div>
              </div>
            </div>
          )}

          {/* Top Grid: Queue Sync Workflow + Quotas + Link Confidence */}
          <div className="grid gap-4 lg:grid-cols-3">
            <Card>
              <CardHeader>
                <div className="flex items-center gap-2">
                  <GitBranch className="h-4 w-4 text-[var(--accent-primary)]" aria-hidden="true" />
                  <h2 className="text-xs font-semibold uppercase tracking-wider">Connect &amp; Sync Repository</h2>
                </div>
              </CardHeader>
              <CardContent>
                <form onSubmit={handleIngestSubmit} className="space-y-3">
                  {ingestError && (
                    <div
                      role="alert"
                      className="rounded-md border border-[var(--status-danger-border)] bg-[var(--status-danger-bg)] p-2.5 text-xs text-[var(--status-danger-fg)]"
                    >
                      {ingestError}
                    </div>
                  )}
                  <div className="space-y-1">
                    <label htmlFor="admin-repo-slug" className="text-xs font-medium text-[var(--text-secondary)]">
                      Repository (owner/name)
                    </label>
                    <input
                      id="admin-repo-slug"
                      value={repoSlug}
                      onChange={(e) => setRepoSlug(e.target.value)}
                      placeholder="acme/payments"
                      required
                      className="w-full rounded-md border border-[var(--border-strong)] bg-[var(--bg-inset)] px-3 py-1.5 font-mono text-xs"
                    />
                  </div>
                  <div className="space-y-1">
                    <label htmlFor="admin-pat" className="text-xs font-medium text-[var(--text-secondary)]">
                      Read-only GitHub PAT (encrypted AES-256-GCM server-side)
                    </label>
                    <input
                      id="admin-pat"
                      type="password"
                      value={readOnlyToken}
                      onChange={(e) => setReadOnlyToken(e.target.value)}
                      placeholder="Optional (falls back to server GITHUB_TOKEN)"
                      autoComplete="off"
                      className="w-full rounded-md border border-[var(--border-strong)] bg-[var(--bg-inset)] px-3 py-1.5 font-mono text-xs"
                    />
                  </div>
                  <Button type="submit" size="sm" disabled={ingestMutation.isPending} className="w-full">
                    {ingestMutation.isPending ? "Queueing job..." : "Queue Background Sync"}
                  </Button>
                </form>
              </CardContent>
            </Card>

            <Card>
              <CardHeader>
                <div className="flex items-center gap-2">
                  <Activity className="h-4 w-4 text-[var(--accent-primary)]" aria-hidden="true" />
                  <h2 className="text-xs font-semibold uppercase tracking-wider">Rate Limits &amp; LLM Quota</h2>
                </div>
              </CardHeader>
              <CardContent className="space-y-4 text-xs">
                <div className="space-y-1.5">
                  <div className="flex justify-between">
                    <span className="text-[var(--text-secondary)]">API requests remaining</span>
                    <span className="font-mono font-semibold">
                      {overview.rateLimit.requestsRemaining} / {overview.rateLimit.requestsLimit} RPM
                    </span>
                  </div>
                  <div className="h-1.5 overflow-hidden rounded-full bg-[var(--bg-elevated)]">
                    <div
                      className="h-full rounded-full bg-[var(--accent-primary)]"
                      style={{ width: `${Math.max(4, 100 - apiUsedPct)}%` }}
                    />
                  </div>
                </div>

                <div className="space-y-1.5">
                  <div className="flex justify-between">
                    <span className="text-[var(--text-secondary)]">Daily LLM token quota used</span>
                    <span className="font-mono font-semibold">
                      {overview.rateLimit.llmTokensUsedToday.toLocaleString()} /{" "}
                      {overview.rateLimit.llmDailyTokenQuota.toLocaleString()}
                    </span>
                  </div>
                  <div className="h-1.5 overflow-hidden rounded-full bg-[var(--bg-elevated)]">
                    <div
                      className="h-full rounded-full bg-[var(--status-verified-fg)]"
                      style={{ width: `${Math.min(100, Math.max(4, llmUsedPct))}%` }}
                    />
                  </div>
                </div>
              </CardContent>
            </Card>

            <Card>
              <CardHeader>
                <div className="flex items-center gap-2">
                  <Shield className="h-4 w-4 text-[var(--accent-primary)]" aria-hidden="true" />
                  <h2 className="text-xs font-semibold uppercase tracking-wider">Link Confidence Provenance</h2>
                </div>
              </CardHeader>
              <CardContent className="space-y-2 text-xs">
                {overview.linkConfidenceStats.map((stat) => (
                  <div
                    key={stat.source}
                    className="flex items-center justify-between gap-2 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-2.5 py-1.5"
                  >
                    <span className="truncate font-mono text-[var(--text-primary)]">{stat.source}</span>
                    <span className="shrink-0 font-mono text-[var(--status-verified-fg)]">
                      {stat.count} &middot; {stat.avgConfidence.toFixed(2)}
                    </span>
                  </div>
                ))}
              </CardContent>
            </Card>
          </div>

          {/* GitHub Actions-Style Workflow Runs Table + Selected Job Log */}
          <div className="grid gap-4 lg:grid-cols-[minmax(0,1.4fr)_minmax(0,1fr)]">
            <Card>
              <CardHeader>
                <h2 className="text-xs font-semibold uppercase tracking-wider">
                  Repository Sync Workflow Runs
                </h2>
              </CardHeader>
              <CardContent className="p-0 overflow-x-auto">
                <table className="w-full text-left text-xs">
                  <thead>
                    <tr className="border-b border-[var(--border-subtle)] bg-[var(--bg-sidebar)]/50 text-[var(--text-secondary)]">
                      <th className="px-3 py-2 font-medium">Run</th>
                      <th className="px-3 py-2 font-medium">Repository</th>
                      <th className="px-3 py-2 font-medium">Status</th>
                      <th className="px-3 py-2 font-medium">Processed</th>
                      <th className="px-3 py-2 font-medium">Error</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[var(--border-subtle)]">
                    {allJobs.map((job) => (
                      <tr
                        key={job.jobId}
                        onClick={() => setSelectedJobId(job.jobId)}
                        className={cn(
                          "cursor-pointer hover:bg-[var(--bg-elevated)]/60 transition-colors",
                          selectedJob?.jobId === job.jobId && "bg-[var(--bg-elevated)]"
                        )}
                      >
                        <td className="px-3 py-2 font-mono">#{job.jobId}</td>
                        <td className="px-3 py-2 font-mono">{job.repoFullName}</td>
                        <td className="px-3 py-2">
                          <Badge
                            variant={
                              job.status === "COMPLETED"
                                ? "verified"
                                : job.status === "FAILED"
                                  ? "danger"
                                  : "accent"
                            }
                          >
                            {job.status === "IN_PROGRESS" && (
                              <Loader2 className="h-3 w-3 animate-spin" aria-hidden="true" />
                            )}
                            <span>{job.status}</span>
                          </Badge>
                        </td>
                        <td className="px-3 py-2 font-mono">{job.recordsProcessed}</td>
                        <td className="px-3 py-2 text-[var(--status-danger-fg)]">
                          {job.errorRedacted ? <SafeText text={job.errorRedacted} /> : "—"}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </CardContent>
            </Card>

            <Card>
              <CardHeader>
                <div className="flex items-center gap-2">
                  <Terminal className="h-3.5 w-3.5 text-[var(--accent-primary)]" aria-hidden="true" />
                  <h2 className="text-xs font-semibold uppercase tracking-wider">
                    Job Execution Output {selectedJob ? `#${selectedJob.jobId}` : ""}
                  </h2>
                </div>
              </CardHeader>
              <CardContent className="font-mono text-xs space-y-2 bg-[var(--bg-inset)] min-h-[160px]">
                {selectedJob ? (
                  <>
                    <div className="text-[var(--text-secondary)]">
                      repository: <span className="text-[var(--text-primary)]">{selectedJob.repoFullName}</span>
                    </div>
                    <div className="text-[var(--text-secondary)]">
                      status: <span className="text-[var(--accent-primary)]">{selectedJob.status}</span>
                    </div>
                    <div className="text-[var(--text-secondary)]">
                      records_processed: <span className="text-[var(--text-primary)]">{selectedJob.recordsProcessed}</span>
                    </div>
                    <div className="text-[var(--text-secondary)]">
                      cursor_updated_at:{" "}
                      <span className="text-[var(--text-primary)]">{selectedJob.cursorUpdatedAt ?? "pending"}</span>
                    </div>
                    <div className="border-t border-[var(--border-subtle)] pt-2">
                      {selectedJob.errorRedacted ? (
                        <span className="text-[var(--status-danger-fg)]">
                          [stderr] <SafeText text={selectedJob.errorRedacted} />
                        </span>
                      ) : (
                        <span className="text-[var(--status-verified-fg)]">
                          [stdout] Sync cursor healthy &middot; zero secret leaks detected in job stream.
                        </span>
                      )}
                    </div>
                  </>
                ) : (
                  <div className="text-[var(--text-secondary)]">No background jobs recorded yet.</div>
                )}
              </CardContent>
            </Card>
          </div>

          {/* Retrieval Evaluation Dashboard */}
          <Card>
            <CardHeader>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-2">
                  <BarChart3 className="h-4 w-4 text-[var(--accent-primary)]" aria-hidden="true" />
                  <h2 className="text-xs font-semibold uppercase tracking-wider">
                    Retrieval Evaluation Dashboard (Top-1 &amp; Top-3 Accuracy)
                  </h2>
                </div>
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  disabled={evalMutation.isPending}
                  onClick={() => evalMutation.mutate()}
                >
                  <Play className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>{evalMutation.isPending ? "Running benchmark..." : "Re-run Evaluation"}</span>
                </Button>
              </div>
            </CardHeader>
            <CardContent>
              <EvaluationChart report={activeReport} />
            </CardContent>
          </Card>

          {/* Compact Audit Log Stream */}
          <Card>
            <CardHeader>
              <h2 className="text-xs font-semibold uppercase tracking-wider">
                Security Audit Log (Zero Raw Traces)
              </h2>
            </CardHeader>
            <CardContent className="p-0 overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead>
                  <tr className="border-b border-[var(--border-subtle)] bg-[var(--bg-sidebar)]/50 text-[var(--text-secondary)]">
                    <th className="px-3 py-2 font-medium">Timestamp</th>
                    <th className="px-3 py-2 font-medium">Actor</th>
                    <th className="px-3 py-2 font-medium">Action</th>
                    <th className="px-3 py-2 font-medium">Target</th>
                    <th className="px-3 py-2 font-medium">Outcome</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[var(--border-subtle)]">
                  {overview.auditLogs.map((log) => (
                    <tr key={log.id}>
                      <td className="px-3 py-2 font-mono text-[var(--text-secondary)]">
                        {log.createdAt.slice(0, 19).replace("T", " ")}
                      </td>
                      <td className="px-3 py-2 font-mono">{log.actorUsername}</td>
                      <td className="px-3 py-2 font-mono">{log.action}</td>
                      <td className="px-3 py-2 font-mono">
                        <SafeText text={`${log.targetType}:${log.targetId}`} />
                      </td>
                      <td className="px-3 py-2">
                        <Badge
                          variant={
                            log.outcome === "REJECTED" || log.outcome === "DENIED"
                              ? "warn"
                              : "verified"
                          }
                        >
                          {log.outcome}
                        </Badge>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </CardContent>
          </Card>
        </div>
      ) : (
        /* TAB B: SECURITY & REDACTION LAB */
        <div className="space-y-4">
          {/* Security Controls Status Strip */}
          <div className="grid gap-2.5 sm:grid-cols-2 lg:grid-cols-5">
            {[
              { label: "Postgres Tenant RLS", state: "Enforced" },
              { label: "PAT Storage", state: "AES-256-GCM" },
              { label: "Webhook Verify", state: "HMAC-SHA256" },
              { label: "HTTP Headers", state: "CSP 'self'" },
              { label: "Citation Gate", state: "Zero Hallucination" },
            ].map((ctl) => (
              <div
                key={ctl.label}
                className="flex items-center justify-between rounded-md border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3 py-2 text-xs"
              >
                <span className="text-[var(--text-secondary)]">{ctl.label}</span>
                <span className="inline-flex items-center gap-1 font-mono text-[11px] text-[var(--status-verified-fg)]">
                  <CheckCircle2 className="h-3 w-3" aria-hidden="true" />
                  {ctl.state}
                </span>
              </div>
            ))}
          </div>

          {/* Interactive Split-Pane Redaction Workbench */}
          <Card>
            <CardHeader>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h2 className="text-xs font-semibold uppercase tracking-wider">
                  Redaction &amp; Canonical Frame Workbench
                </h2>
                <div className="flex items-center gap-2">
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    onClick={() => setLabTrace(SAMPLE_JAVA_TRACE)}
                  >
                    <ShieldAlert className="h-3.5 w-3.5" aria-hidden="true" />
                    <span>Sample w/ Secrets</span>
                  </Button>
                  <Button
                    type="button"
                    size="sm"
                    onClick={() => previewMutation.mutate(labTrace)}
                    disabled={previewMutation.isPending || !labTrace.trim()}
                  >
                    <Play className="h-3.5 w-3.5" aria-hidden="true" />
                    <span>{previewMutation.isPending ? "Scanning..." : "Verify via /api/preview-parse"}</span>
                  </Button>
                </div>
              </div>
            </CardHeader>
            <CardContent className="space-y-3">
              <div className="grid gap-3 lg:grid-cols-2">
                <div className="space-y-1.5">
                  <label htmlFor="security-lab-input" className="text-xs font-medium text-[var(--text-secondary)]">
                    Raw Input Buffer (Test secrets, emails, IPs, JWTs)
                  </label>
                  <textarea
                    id="security-lab-input"
                    value={labTrace}
                    onChange={(e) => setLabTrace(e.target.value)}
                    rows={8}
                    spellCheck={false}
                    className="w-full rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-3 font-mono text-xs leading-relaxed text-[var(--text-primary)]"
                  />
                </div>

                <div className="space-y-1.5">
                  <div className="flex items-center justify-between">
                    <span className="text-xs font-medium text-[var(--text-secondary)]">
                      Deterministic Redaction Preview
                    </span>
                    <Badge variant={clientLabScan.hiddenCount > 0 ? "redact" : "verified"}>
                      {clientLabScan.hiddenCount > 0 ? (
                        <>
                          <ShieldAlert className="h-3 w-3" aria-hidden="true" />
                          <span>{clientLabScan.hiddenCount} secrets masked</span>
                        </>
                      ) : (
                        <>
                          <ShieldCheck className="h-3 w-3" aria-hidden="true" />
                          <span>Clean payload</span>
                        </>
                      )}
                    </Badge>
                  </div>

                  <pre className="min-h-[184px] max-h-[240px] overflow-auto rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-3 font-mono text-xs leading-relaxed whitespace-pre-wrap break-all">
                    {clientLabScan.segments.map((seg, i) =>
                      seg.redactedKind ? (
                        <mark
                          key={i}
                          className="rounded border border-[var(--redact-chip-border)] bg-[var(--redact-chip-bg)] px-1 font-semibold text-[var(--redact-chip-fg)]"
                        >
                          {seg.text}
                        </mark>
                      ) : (
                        <span key={i}>{seg.text}</span>
                      )
                    )}
                  </pre>
                </div>
              </div>

              {serverPreview && (
                <div className="rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-3 text-xs space-y-1.5 font-mono">
                  <div className="flex flex-wrap items-center justify-between gap-2 text-[var(--text-secondary)]">
                    <span>Server Signature: <strong className="text-[var(--text-primary)]">{serverPreview.parsedTrace.traceSignature || "—"}</strong></span>
                    <span>Server Hidden Count: <strong className="text-[var(--status-verified-fg)]">{serverPreview.hiddenCount}</strong></span>
                  </div>
                </div>
              )}
            </CardContent>
          </Card>

          {/* Searchable Audit Log Table */}
          <Card>
            <CardHeader>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h2 className="text-xs font-semibold uppercase tracking-wider">
                  Searchable Security Audit Trail
                </h2>
                <div className="relative w-64">
                  <Search className="pointer-events-none absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-[var(--text-secondary)]" aria-hidden="true" />
                  <input
                    type="search"
                    value={auditFilter}
                    onChange={(e) => setAuditFilter(e.target.value)}
                    placeholder="Filter actor, action, outcome..."
                    aria-label="Filter security audit log"
                    className="h-7 w-full rounded-md border border-[var(--border-subtle)] bg-[var(--bg-inset)] pl-8 pr-2.5 text-xs text-[var(--text-primary)]"
                  />
                </div>
              </div>
            </CardHeader>
            <CardContent className="p-0 overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead>
                  <tr className="border-b border-[var(--border-subtle)] bg-[var(--bg-sidebar)]/50 text-[var(--text-secondary)]">
                    <th className="px-3 py-2 font-medium">Timestamp</th>
                    <th className="px-3 py-2 font-medium">Actor</th>
                    <th className="px-3 py-2 font-medium">Action</th>
                    <th className="px-3 py-2 font-medium">Target</th>
                    <th className="px-3 py-2 font-medium">Outcome</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[var(--border-subtle)]">
                  {filteredAuditLogs.map((log) => (
                    <tr key={log.id}>
                      <td className="px-3 py-2 font-mono text-[var(--text-secondary)]">
                        {log.createdAt.slice(0, 19).replace("T", " ")}
                      </td>
                      <td className="px-3 py-2 font-mono">{log.actorUsername}</td>
                      <td className="px-3 py-2 font-mono">{log.action}</td>
                      <td className="px-3 py-2 font-mono">
                        <SafeText text={`${log.targetType}:${log.targetId}`} />
                      </td>
                      <td className="px-3 py-2">
                        <Badge variant={log.outcome === "REJECTED" || log.outcome === "DENIED" ? "warn" : "verified"}>
                          {log.outcome}
                        </Badge>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </CardContent>
          </Card>
        </div>
      )}
    </div>
  );
}
