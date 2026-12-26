import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { FeedbackWidget } from "@/components/feedback/FeedbackWidget";
import { bugMemoryApi, resetMockCounters } from "@/api/client";

describe("FeedbackWidget (Phase 6)", () => {
  beforeEach(() => {
    resetMockCounters();
  });

  it("submits thumbs up/down, reveals optional reason pills, and passes redacted trace", async () => {
    const spy = vi.spyOn(bugMemoryApi, "submitFeedback");
    render(
      <FeedbackWidget
        bugRecordId={42}
        queryTrace="NPE token=ghp_1234567890abcdefghijklmnopqrstuvwx"
      />
    );

    await userEvent.click(screen.getByRole("button", { name: /thumbs up/i }));

    await waitFor(() => {
      expect(screen.getByRole("status")).toHaveTextContent(/positive signal recorded/i);
    });
    expect(spy.mock.calls[0][0].stackTrace).not.toContain("ghp_1234567890");
    expect(spy.mock.calls[0][0].stackTrace).toContain("[REDACTED_TOKEN]");

    const reasonBtn = screen.getByRole("button", { name: "Exact match" });
    await userEvent.click(reasonBtn);

    await waitFor(() => {
      expect(spy).toHaveBeenCalledTimes(2);
    });
    expect(spy.mock.calls[1][0]).toMatchObject({
      bugRecordId: 42,
      helpful: true,
      reason: "Exact match",
    });
    spy.mockRestore();
  });

  it("surfaces 429 rate-limit warning gracefully after repeated abuse clicks", async () => {
    render(<FeedbackWidget bugRecordId={42} queryTrace="NullPointerException" />);

    const downBtn = screen.getByRole("button", { name: /thumbs down/i });
    for (let i = 0; i < 6; i++) {
      await waitFor(() => expect(downBtn).toBeEnabled());
      await userEvent.click(downBtn);
    }

    await waitFor(() => {
      expect(screen.getByRole("alert")).toHaveTextContent(/Feedback rate limit reached/i);
    });
  });
});
