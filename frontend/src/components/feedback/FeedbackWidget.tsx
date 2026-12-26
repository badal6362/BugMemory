import * as React from "react";
import { ThumbsDown, ThumbsUp } from "lucide-react";
import { bugMemoryApi } from "@/api/client";
import { scanAndRedactInput } from "@/lib/security";
import { useOptionalSession } from "@/context/SessionContext";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";

interface FeedbackWidgetProps {
  bugRecordId: number;
  queryTrace: string;
}

const REASONS_HELPFUL = ["Exact match", "Saved triage time", "Clear fix diff"];
const REASONS_NOT_HELPFUL = ["Different root cause", "Outdated / stale fix", "Weak match"];

export function FeedbackWidget({ bugRecordId, queryTrace }: FeedbackWidgetProps) {
  const session = useOptionalSession();
  const [selectedVote, setSelectedVote] = React.useState<boolean | null>(null);
  const [selectedReason, setSelectedReason] = React.useState("");
  const [submitting, setSubmitting] = React.useState(false);
  const [statusMessage, setStatusMessage] = React.useState<string | null>(null);
  const [errorMessage, setErrorMessage] = React.useState<string | null>(null);

  async function sendVote(helpful: boolean, reason?: string) {
    setSubmitting(true);
    setErrorMessage(null);
    try {
      const redactedTrace = scanAndRedactInput(queryTrace).redactedText;
      const resp = await bugMemoryApi.submitFeedback({
        bugRecordId,
        helpful,
        reason: reason || undefined,
        stackTrace: redactedTrace,
      });
      setSelectedVote(helpful);
      setStatusMessage(resp.message);
      session?.touchActivity();
    } catch (err) {
      session?.notifyHttpError(err);
      setErrorMessage(err instanceof Error ? err.message : "Feedback unavailable");
    } finally {
      setSubmitting(false);
    }
  }

  const reasonOptions = selectedVote === true ? REASONS_HELPFUL : REASONS_NOT_HELPFUL;

  return (
    <div
      data-testid={`feedback-widget-${bugRecordId}`}
      className="flex flex-col gap-2 border-t border-[var(--border-subtle)] pt-3 text-xs"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-[var(--text-secondary)]">Helpful?</span>
          <Button
            type="button"
            variant={selectedVote === true ? "default" : "ghost"}
            size="sm"
            disabled={submitting}
            onClick={() => void sendVote(true)}
            aria-label="Thumbs up"
            aria-pressed={selectedVote === true}
            className={cn("h-7 px-2.5")}
          >
            <ThumbsUp className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Yes</span>
          </Button>
          <Button
            type="button"
            variant={selectedVote === false ? "destructive" : "ghost"}
            size="sm"
            disabled={submitting}
            onClick={() => void sendVote(false)}
            aria-label="Thumbs down"
            aria-pressed={selectedVote === false}
            className={cn("h-7 px-2.5")}
          >
            <ThumbsDown className="h-3.5 w-3.5" aria-hidden="true" />
            <span>No</span>
          </Button>
        </div>

        {statusMessage && (
          <span role="status" className="text-[var(--status-verified-fg)]">
            {statusMessage}
          </span>
        )}
        {errorMessage && (
          <span role="alert" className="text-[var(--status-warn-fg)]">
            {errorMessage}
          </span>
        )}
      </div>

      {selectedVote !== null && !errorMessage && (
        <div className="flex flex-wrap items-center gap-1.5" aria-label="Optional feedback reason">
          <span className="text-[var(--text-secondary)]">Optional reason:</span>
          {reasonOptions.map((reason) => (
            <button
              key={reason}
              type="button"
              disabled={submitting}
              onClick={() => {
                setSelectedReason(reason);
                void sendVote(selectedVote, reason);
              }}
              className={cn(
                "rounded-full border px-2.5 py-0.5 text-xs cursor-pointer transition-colors",
                selectedReason === reason
                  ? "border-[var(--accent-primary)] bg-[var(--bg-elevated)] text-[var(--accent-primary)]"
                  : "border-[var(--border-subtle)] text-[var(--text-secondary)] hover:border-[var(--border-strong)] hover:text-[var(--text-primary)]"
              )}
            >
              {reason}
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
