import type { MatchedSignalsDto } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { cn } from "@/lib/utils";

interface WhyMatchedBarsProps {
  signals: MatchedSignalsDto;
}

export function WhyMatchedBars({ signals }: WhyMatchedBarsProps) {
  const rows = [
    {
      key: "signature",
      label: "Signature",
      rank: signals.signatureRank,
      strength: signals.signatureStrength,
      barClass: "bg-[var(--accent-primary)]",
    },
    {
      key: "keyword",
      label: "Keyword",
      rank: signals.keywordRank,
      strength: signals.keywordStrength,
      barClass: "bg-[var(--status-verified-fg)]",
    },
    {
      key: "semantic",
      label: "Semantic",
      rank: signals.vectorRank,
      strength: signals.vectorStrength,
      barClass: "bg-[var(--redact-chip-fg)]",
    },
  ];

  return (
    <div
      aria-label="Why this matched signal breakdown"
      className="rounded-[3px] border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-3 space-y-2"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="text-xs font-medium text-[var(--text-secondary)]">
          Why this matched (Reciprocal Rank Fusion)
        </span>
        <div className="flex flex-wrap items-center gap-1.5">
          {signals.exactSignatureMatch && (
            <Badge variant="verified">Exact trace signature</Badge>
          )}
          {signals.feedbackBoost > 0 && (
            <Badge variant="accent">Feedback +{signals.feedbackBoost.toFixed(4)}</Badge>
          )}
        </div>
      </div>

      <div className="grid gap-2 grid-cols-1">
        {rows.map((row) => (
          <div key={row.key} className="space-y-1">
            <div className="flex items-center justify-between text-xs gap-2">
              <span className="text-[var(--text-secondary)]">{row.label}</span>
              <span className="font-mono text-[11px] text-[var(--text-primary)] whitespace-nowrap">
                {row.rank !== null ? `#${row.rank} · ${row.strength}%` : "—"}
              </span>
            </div>
            <div className="h-1.5 w-full overflow-hidden rounded-[1px] bg-[var(--bg-elevated)]">
              <div
                className={cn("h-full rounded-[1px]", row.barClass)}
                style={{ width: `${row.rank !== null ? Math.max(4, Math.min(100, row.strength)) : 0}%` }}
              />
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
