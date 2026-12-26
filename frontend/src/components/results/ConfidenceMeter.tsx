import { cn } from "@/lib/utils";
import type { BugMatchDto } from "@/api/types";

interface ConfidenceMeterProps {
  score: number;
  band: BugMatchDto["confidenceBand"];
}

const BAND_CONFIG: Record<
  BugMatchDto["confidenceBand"],
  { label: string; textClass: string; fillClass: string }
> = {
  HIGH: {
    label: "High confidence",
    textClass: "text-[var(--status-verified-fg)]",
    fillClass: "bg-[var(--status-verified-fg)]",
  },
  MEDIUM: {
    label: "Moderate confidence",
    textClass: "text-[var(--accent-primary)]",
    fillClass: "bg-[var(--accent-primary)]",
  },
  LOW: {
    label: "Low confidence",
    textClass: "text-[var(--status-warn-fg)]",
    fillClass: "bg-[var(--status-warn-fg)]",
  },
};

export function scoreToPercent(score: number): number {
  return Math.round(Math.max(0, Math.min(1, score / 0.06)) * 100);
}

export function ConfidenceMeter({ score, band }: ConfidenceMeterProps) {
  const pct = scoreToPercent(score);
  const cfg = BAND_CONFIG[band];
  const filledSegments = Math.max(1, Math.min(10, Math.round(pct / 10)));

  return (
    <div
      role="meter"
      aria-label={`Match confidence: ${cfg.label} (${pct}%)`}
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={pct}
      className="flex items-center gap-3 rounded-[2px] border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-2.5 py-1.5"
    >
      {/* 10-cell segmented telemetry bar */}
      <div className="flex items-center gap-0.5" aria-hidden="true">
        {Array.from({ length: 10 }, (_, idx) => (
          <span
            key={idx}
            className={cn(
              "h-3.5 w-1.5 rounded-[1px]",
              idx < filledSegments ? cfg.fillClass : "bg-[var(--border-subtle)]"
            )}
          />
        ))}
      </div>

      <div className="flex items-baseline gap-2 font-mono">
        <span className={cn("text-xs font-bold tabular-nums", cfg.textClass)}>
          {pct}%
        </span>
        <span
          className={cn("text-[10.5px] uppercase tracking-wide", cfg.textClass)}
          data-testid="confidence-band-label"
        >
          {cfg.label}
        </span>
        <span className="text-[10px] text-[var(--text-secondary)]">
          RRF:{score.toFixed(4)}
        </span>
      </div>
    </div>
  );
}
