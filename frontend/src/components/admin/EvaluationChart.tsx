import type { EvaluationReportDto } from "@/api/types";
import { Badge } from "@/components/ui/badge";

interface EvaluationChartProps {
  report: EvaluationReportDto;
}

const MODE_LABELS: Record<string, string> = {
  SIGNATURE_ONLY: "Signature Only",
  KEYWORD_ONLY: "Keyword Only",
  VECTOR_ONLY: "Vector Only",
  HYBRID: "Hybrid (RRF)",
};

export function EvaluationChart({ report }: EvaluationChartProps) {
  return (
    <div className="space-y-4" data-testid="evaluation-dashboard-chart">
      <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-[var(--text-secondary)]">
        <span>
          Evaluated across <strong className="text-[var(--text-primary)]">{report.datasetSize}</strong>{" "}
          already-fixed bug queries (self-excluded)
        </span>
        <div className="flex items-center gap-3">
          <span className="inline-flex items-center gap-1.5">
            <span className="h-2.5 w-2.5 rounded-sm bg-[var(--accent-primary)]" aria-hidden="true" />
            Top-1 Accuracy
          </span>
          <span className="inline-flex items-center gap-1.5">
            <span className="h-2.5 w-2.5 rounded-sm bg-[var(--status-verified-fg)]" aria-hidden="true" />
            Top-3 Accuracy
          </span>
        </div>
      </div>

      {/* Horizontal accessible grouped bar chart */}
      <div className="space-y-3">
        {report.metrics.map((m) => {
          const top1Pct = Math.round(m.top1Accuracy * 1000) / 10;
          const top3Pct = Math.round(m.top3Accuracy * 1000) / 10;
          return (
            <div
              key={m.mode}
              className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-3 space-y-2"
            >
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                <span className="font-semibold text-[var(--text-primary)]">
                  {MODE_LABELS[m.mode] ?? m.mode}
                </span>
                <div className="flex flex-wrap items-center gap-2">
                  <span className="font-mono text-[var(--accent-primary)]">
                    Top-1: {top1Pct.toFixed(1)}% ({m.top1Hits}/{m.totalQueries})
                  </span>
                  <span className="font-mono text-[var(--status-verified-fg)]">
                    Top-3: {top3Pct.toFixed(1)}% ({m.top3Hits}/{m.totalQueries})
                  </span>
                  <Badge variant={m.selfLeakCount === 0 ? "verified" : "danger"}>
                    {m.selfLeakCount} self leaks
                  </Badge>
                </div>
              </div>

              <div className="space-y-1.5">
                <div className="h-2 w-full overflow-hidden rounded-full bg-[var(--bg-elevated)]">
                  <div
                    className="h-full rounded-full bg-[var(--accent-primary)]"
                    style={{ width: `${top1Pct}%` }}
                  />
                </div>
                <div className="h-2 w-full overflow-hidden rounded-full bg-[var(--bg-elevated)]">
                  <div
                    className="h-full rounded-full bg-[var(--status-verified-fg)]"
                    style={{ width: `${top3Pct}%` }}
                  />
                </div>
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
}
