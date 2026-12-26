import * as React from "react";
import { ChevronDown, ChevronUp, Check, Layers } from "lucide-react";
import type { StackFrameDto } from "@/api/types";
import { parseJavaTraceClient } from "@/lib/security";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader } from "@/components/ui/card";
import { SafeText } from "@/components/SafeText";
import { cn } from "@/lib/utils";

interface SideBySideTraceComparisonProps {
  queryTrace: string;
  historicalFrames: StackFrameDto[];
}

interface DisplayFrame {
  qualifiedMethod: string;
  fullClass: string;
  methodName: string;
  applicationFrame: boolean;
  lineNumber: number | null;
}

function parseAllFrames(rawTrace: string): DisplayFrame[] {
  if (!rawTrace.trim()) return [];
  const lineRe = /^\s*at\s+([a-zA-Z0-9_$.]+)\.([a-zA-Z0-9_$<>]+)\([^)]*\)/;
  const parsedClient = parseJavaTraceClient(rawTrace);
  const appSet = new Set(parsedClient.applicationFrames.map((f) => f.rawClass + "." + f.methodName));

  const out: DisplayFrame[] = [];
  for (const line of rawTrace.split(/\r?\n/)) {
    const m = lineRe.exec(line);
    if (!m) continue;
    const fullClass = m[1];
    const methodName = m[2];
    const simpleClass = fullClass.includes(".")
      ? fullClass.slice(fullClass.lastIndexOf(".") + 1)
      : fullClass;
    const isApp = appSet.has(fullClass + "." + methodName);
    out.push({
      qualifiedMethod: `${simpleClass}.${methodName}`,
      fullClass,
      methodName,
      applicationFrame: isApp,
      lineNumber: null,
    });
  }
  return out;
}

export function SideBySideTraceComparison({
  queryTrace,
  historicalFrames,
}: SideBySideTraceComparisonProps) {
  const [showLibraryFrames, setShowLibraryFrames] = React.useState(false);

  const queryFrames = React.useMemo(() => parseAllFrames(queryTrace), [queryTrace]);
  const queryAppSet = React.useMemo(
    () => new Set(queryFrames.filter((f) => f.applicationFrame).map((f) => f.qualifiedMethod)),
    [queryFrames]
  );

  const histAppSet = React.useMemo(
    () => new Set(historicalFrames.filter((f) => f.applicationFrame).map((f) => f.qualifiedMethod)),
    [historicalFrames]
  );

  const visibleQuery = showLibraryFrames
    ? queryFrames
    : queryFrames.filter((f) => f.applicationFrame);
  const visibleHistorical = showLibraryFrames
    ? historicalFrames
    : historicalFrames.filter((f) => f.applicationFrame);

  const collapsedLibCount =
    queryFrames.filter((f) => !f.applicationFrame).length +
    historicalFrames.filter((f) => !f.applicationFrame).length;

  return (
    <Card>
      <CardHeader className="pb-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-base font-semibold">Side-by-Side Trace Comparison</h2>
            <p className="text-xs text-[var(--text-secondary)]">
              Shared application frames are highlighted; framework frames are collapsed by default.
            </p>
          </div>
          {collapsedLibCount > 0 && (
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={() => setShowLibraryFrames((v) => !v)}
              aria-expanded={showLibraryFrames}
              data-testid="toggle-library-frames-btn"
            >
              <Layers className="h-3.5 w-3.5" aria-hidden="true" />
              <span>
                {showLibraryFrames
                  ? "Collapse library frames"
                  : `Show ${collapsedLibCount} library frames`}
              </span>
              {showLibraryFrames ? (
                <ChevronUp className="h-3.5 w-3.5" aria-hidden="true" />
              ) : (
                <ChevronDown className="h-3.5 w-3.5" aria-hidden="true" />
              )}
            </Button>
          )}
        </div>
      </CardHeader>

      <CardContent className="grid gap-4 md:grid-cols-2">
        {/* Left: User trace */}
        <div className="space-y-2">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
            Your Submitted Trace
          </h3>
          {visibleQuery.length === 0 ? (
            <div className="rounded-lg border border-dashed border-[var(--border-subtle)] bg-[var(--bg-inset)] p-4 text-xs text-[var(--text-secondary)]">
              Opened directly without an active search query. Paste a trace on Search to compare live frames.
            </div>
          ) : (
            <ol className="space-y-1.5" data-testid="query-frames-list">
              {visibleQuery.map((frame, i) => {
                const matched = frame.applicationFrame && histAppSet.has(frame.qualifiedMethod);
                return (
                  <li
                    key={`${frame.fullClass}.${frame.methodName}-${i}`}
                    data-matched={matched ? "true" : "false"}
                    className={cn(
                      "flex items-center justify-between gap-2 rounded-md border px-2.5 py-1.5 font-mono text-xs",
                      matched
                        ? "border-[var(--status-verified-border)] bg-[var(--status-verified-bg)] text-[var(--status-verified-fg)]"
                        : "border-[var(--border-subtle)] bg-[var(--bg-inset)] text-[var(--text-primary)]"
                    )}
                  >
                    <SafeText text={`${frame.fullClass}.${frame.methodName}`} className="truncate" />
                    {matched && (
                      <Badge variant="verified" className="shrink-0">
                        <Check className="h-3 w-3" aria-hidden="true" />
                        <span>Match</span>
                      </Badge>
                    )}
                  </li>
                );
              })}
            </ol>
          )}
        </div>

        {/* Right: Historical bug trace */}
        <div className="space-y-2">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
            Historical Bug Frames
          </h3>
          <ol className="space-y-1.5" data-testid="historical-frames-list">
            {visibleHistorical.map((frame, i) => {
              const matched = frame.applicationFrame && queryAppSet.has(frame.qualifiedMethod);
              return (
                <li
                  key={`${frame.className}.${frame.methodName}-${i}`}
                  data-matched={matched ? "true" : "false"}
                  className={cn(
                    "flex items-center justify-between gap-2 rounded-md border px-2.5 py-1.5 font-mono text-xs",
                    matched
                      ? "border-[var(--status-verified-border)] bg-[var(--status-verified-bg)] text-[var(--status-verified-fg)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-inset)] text-[var(--text-primary)]"
                  )}
                >
                  <SafeText
                    text={`${frame.className}.${frame.methodName}${frame.lineNumber ? `:${frame.lineNumber}` : ""}`}
                    className="truncate"
                  />
                  {!frame.applicationFrame && <Badge variant="neutral">lib</Badge>}
                  {matched && (
                    <Badge variant="verified" className="shrink-0">
                      <Check className="h-3 w-3" aria-hidden="true" />
                      <span>Match</span>
                    </Badge>
                  )}
                </li>
              );
            })}
          </ol>
        </div>
      </CardContent>
    </Card>
  );
}
