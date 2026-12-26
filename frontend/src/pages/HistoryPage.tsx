import { Eraser, History as HistoryIcon, Shield } from "lucide-react";
import { useSession } from "@/context/SessionContext";
import { SafeText } from "@/components/SafeText";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader } from "@/components/ui/card";

export function HistoryPage() {
  const { historyOptIn, setHistoryOptIn, history, clearHistory } = useSession();

  return (
    <div className="space-y-5">
      <Card>
        <CardHeader className="pb-3">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="space-y-1">
              <div className="flex items-center gap-2">
                <HistoryIcon className="h-4 w-4 text-[var(--accent-primary)]" aria-hidden="true" />
                <h1 className="text-lg font-semibold">Opt-In Session History</h1>
              </div>
              <p className="text-xs text-[var(--text-secondary)]">
                Off by default. Stored strictly in volatile memory for this session &mdash; never in
                localStorage or analytics, and wiped automatically on sign out or timeout.
              </p>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <label className="inline-flex items-center gap-2 rounded-md border border-[var(--border-strong)] bg-[var(--bg-inset)] px-3 py-1.5 text-xs font-medium cursor-pointer">
                <input
                  type="checkbox"
                  checked={historyOptIn}
                  onChange={(e) => setHistoryOptIn(e.target.checked)}
                />
                <span>Enable session history</span>
              </label>

              {history.length > 0 && (
                <Button type="button" variant="outline" size="sm" onClick={clearHistory}>
                  <Eraser className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Clear history</span>
                </Button>
              )}
            </div>
          </div>
        </CardHeader>
      </Card>

      {!historyOptIn ? (
        <Card className="border-dashed">
          <CardContent className="flex items-center gap-3 py-6 text-sm text-[var(--text-secondary)]">
            <Shield className="h-5 w-5 shrink-0 text-[var(--status-verified-fg)]" aria-hidden="true" />
            <span>
              Session search history is disabled. Enable the opt-in toggle above if you want to
              keep temporary in-memory trace signatures during triage.
            </span>
          </CardContent>
        </Card>
      ) : history.length === 0 ? (
        <Card>
          <CardContent className="py-6 text-sm text-[var(--text-secondary)]">
            No searches recorded in this session yet. Run a trace search on Search to see entries here.
          </CardContent>
        </Card>
      ) : (
        <div className="space-y-2.5" data-testid="history-entries-list">
          {history.map((item) => (
            <Card key={item.id}>
              <CardContent className="flex flex-wrap items-center justify-between gap-3 p-4 text-xs">
                <div className="space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <Badge variant="accent" className="font-mono">
                      {item.exceptionType}
                    </Badge>
                    <span className="font-mono text-[var(--text-secondary)]">
                      {item.repository || "All authorized repos"}
                    </span>
                    <span className="text-[var(--text-secondary)]">
                      {item.createdAt.slice(11, 19)} UTC
                    </span>
                  </div>
                  <p className="font-mono text-[var(--text-primary)]">
                    <SafeText text={item.traceSignature || item.redactedTraceSnippet} />
                  </p>
                </div>

                <Badge variant={item.weakMatch ? "warn" : "verified"}>
                  {item.weakMatch ? "No match" : `${item.matchCount} matches`}
                </Badge>
              </CardContent>
            </Card>
          ))}
        </div>
      )}
    </div>
  );
}
