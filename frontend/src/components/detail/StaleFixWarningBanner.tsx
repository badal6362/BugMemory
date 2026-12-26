import { AlertTriangle, FileWarning } from "lucide-react";
import type { StaleFixInfoDto } from "@/api/types";
import { SafeText } from "@/components/SafeText";

interface StaleFixWarningBannerProps {
  staleFixInfo: StaleFixInfoDto;
}

export function StaleFixWarningBanner({ staleFixInfo }: StaleFixWarningBannerProps) {
  if (!staleFixInfo.stale) {
    return null;
  }

  return (
    <div
      role="alert"
      data-testid="stale-fix-warning-banner"
      className="rounded-xl border border-[var(--status-warn-border)] bg-[var(--status-warn-bg)] p-4 text-[var(--status-warn-fg)] space-y-2.5"
    >
      <div className="flex items-start gap-2.5">
        <AlertTriangle className="mt-0.5 h-5 w-5 shrink-0" aria-hidden="true" />
        <div className="space-y-1">
          <h2 className="text-sm font-semibold">
            Stale Fix Warning &mdash; {staleFixInfo.newerFixCount} newer{" "}
            {staleFixInfo.newerFixCount === 1 ? "fix has" : "fixes have"} modified these files
          </h2>
          <p className="text-xs opacity-95">
            <SafeText text={staleFixInfo.warningMessage} />
          </p>
        </div>
      </div>

      {staleFixInfo.overlappingFiles.length > 0 && (
        <ul
          aria-label="Files changed since this fix"
          className="flex flex-wrap gap-2 pl-7"
        >
          {staleFixInfo.overlappingFiles.map((filePath) => (
            <li
              key={filePath}
              className="inline-flex items-center gap-1 rounded-md border border-[var(--status-warn-border)] bg-[var(--bg-inset)]/60 px-2 py-1 font-mono text-xs"
            >
              <FileWarning className="h-3.5 w-3.5" aria-hidden="true" />
              <SafeText text={filePath} />
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
