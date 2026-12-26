import { MemoryRouter } from "react-router-dom";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { ConfidenceMeter } from "@/components/results/ConfidenceMeter";
import { BugMatchCard } from "@/components/results/BugMatchCard";
import { NoSimilarBugState } from "@/components/results/NoSimilarBugState";
import {
  MOCK_MATCH_STALE_FIX,
  MOCK_MATCH_VERIFIED,
  MOCK_XSS_AND_SECRET_MATCH,
} from "@/api/mockFixtures";

describe("ConfidenceMeter & Results Components", () => {
  it("renders accessible confidence meter across high, medium, and low bands", () => {
    const { rerender } = render(<ConfidenceMeter score={0.0562} band="HIGH" />);
    expect(screen.getByRole("meter")).toHaveAttribute("aria-valuenow", "94");
    expect(screen.getByTestId("confidence-band-label")).toHaveTextContent("High confidence");

    rerender(<ConfidenceMeter score={0.0415} band="MEDIUM" />);
    expect(screen.getByTestId("confidence-band-label")).toHaveTextContent("Moderate confidence");

    rerender(<ConfidenceMeter score={0.015} band="LOW" />);
    expect(screen.getByTestId("confidence-band-label")).toHaveTextContent("Low confidence");
  });

  it("renders why-matched signals, duplicate disclosure, and stale-fix warning", async () => {
    render(
      <MemoryRouter>
        <BugMatchCard rank={1} match={MOCK_MATCH_VERIFIED} queryTrace="" />
        <BugMatchCard rank={2} match={MOCK_MATCH_STALE_FIX} queryTrace="" />
      </MemoryRouter>
    );

    expect(screen.getByText(/Exact trace signature/i)).toBeInTheDocument();
    expect(screen.getByTestId("card-stale-warning")).toHaveTextContent(
      "3 newer commits touched PricingService.java"
    );

    const dupBtn = screen.getByRole("button", { name: /2 duplicate signatures collapsed/i });
    await userEvent.click(dupBtn);
    expect(screen.getByText(/#39, #31/)).toBeInTheDocument();
  });

  it("renders malicious XSS titles inert, scrubs leaked secrets, and suppresses unsafe commit links", () => {
    const { container } = render(
      <MemoryRouter>
        <BugMatchCard rank={1} match={MOCK_XSS_AND_SECRET_MATCH} queryTrace="" />
      </MemoryRouter>
    );

    expect(container.querySelector("script")).toBeNull();
    expect(container.querySelector("img")).toBeNull();
    expect(screen.getByText(/<script>alert\('xss'\)<\/script>/)).toBeInTheDocument();
    expect(container.textContent).not.toContain("ghp_LeakedApiToken");
    expect(screen.getByTestId("unsafe-commit-suppressed")).toHaveTextContent(
      "Unverified commit URL suppressed"
    );
    expect(screen.queryByRole("link", { name: /verified github commit/i })).not.toBeInTheDocument();
  });

  it("renders first-class NoSimilarBugState with filter reset action", async () => {
    const onReset = vi.fn();
    render(
      <NoSimilarBugState
        parsedTrace={{
          primaryException: "CustomMissingException",
          primaryExceptionSimple: "CustomMissingException",
          normalizedMessage: "boom",
          frames: [],
          applicationFrames: [],
          traceSignature: "CustomMissingException|App.run",
        }}
        statusMessage="No similar bug found above confidence threshold."
        confidenceThreshold={0.012}
        hasRepositoryFilter={true}
        onClearRepositoryFilter={onReset}
      />
    );

    expect(screen.getByTestId("no-similar-bug-state")).toHaveTextContent("No similar bug found");
    expect(screen.getByText("CustomMissingException|App.run")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: /search across all authorized repositories/i }));
    expect(onReset).toHaveBeenCalledTimes(1);
  });
});
