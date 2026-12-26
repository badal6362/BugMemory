import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { CitationChips } from "@/components/ai/CitationChips";
import { AiSummaryPanel } from "@/components/ai/AiSummaryPanel";
import { ThemeProvider } from "@/context/ThemeContext";
import { SessionProvider } from "@/context/SessionContext";
import { MOCK_MATCH_VERIFIED } from "@/api/mockFixtures";

function renderWithSession(ui: React.ReactNode) {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={qc}>
      <ThemeProvider>
        <SessionProvider>{ui}</SessionProvider>
      </ThemeProvider>
    </QueryClientProvider>
  );
}

describe("AI Summary & Citation Verification (Phase 5)", () => {
  it("renders valid citation chips and filters out hallucinated chunk IDs", async () => {
    const onCite = vi.fn();
    render(
      <CitationChips
        citedChunkIds={[501, 9999]}
        retrievedChunks={MOCK_MATCH_VERIFIED.retrievedChunks}
        onCiteChunk={onCite}
      />
    );

    const chip = screen.getByTestId("citation-chip-501");
    expect(chip).toHaveTextContent("chunk #501 (FIX_DIFF)");
    expect(screen.queryByTestId("citation-chip-9999")).not.toBeInTheDocument();

    await userEvent.click(chip);
    expect(onCite).toHaveBeenCalledWith(501);
  });

  it("streams summary and displays Verified badge only after API verification passes", async () => {
    const onCite = vi.fn();
    renderWithSession(
      <AiSummaryPanel
        bugRecordId={42}
        repositoryFullName="acme/payments"
        queryTrace="java.lang.NullPointerException"
        retrievedChunks={MOCK_MATCH_VERIFIED.retrievedChunks}
        onCiteChunk={onCite}
      />
    );

    expect(screen.queryByTestId("ai-verified-badge")).not.toBeInTheDocument();

    await waitFor(
      () => {
        expect(screen.getByTestId("ai-verified-badge")).toHaveTextContent("Verified");
      },
      { timeout: 2000 }
    );
    expect(screen.getByTestId("ai-verified-content")).toHaveTextContent(
      /Added explicit null guard/i
    );
    expect(screen.getByTestId("citation-chip-501")).toBeInTheDocument();
  });

  it("replaces failed verification with 'Explanation unavailable, showing evidence only' without Verified badge", async () => {
    renderWithSession(
      <AiSummaryPanel
        bugRecordId={91}
        repositoryFullName="acme/ledger"
        queryTrace="java.lang.NullPointerException"
        retrievedChunks={MOCK_MATCH_VERIFIED.retrievedChunks}
      />
    );

    await waitFor(
      () => {
        expect(screen.getByTestId("ai-verification-fallback")).toHaveTextContent(
          "Explanation unavailable, showing evidence only"
        );
      },
      { timeout: 2000 }
    );
    expect(screen.queryByTestId("ai-verified-badge")).not.toBeInTheDocument();
    expect(screen.queryByTestId("ai-verified-content")).not.toBeInTheDocument();
  });
});
