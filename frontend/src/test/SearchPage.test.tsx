import { MemoryRouter } from "react-router-dom";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ThemeProvider } from "@/context/ThemeContext";
import { SessionProvider } from "@/context/SessionContext";
import { SearchPage } from "@/pages/SearchPage";
import { bugMemoryApi, resetMockCounters } from "@/api/client";

function renderSearchPage() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={qc}>
      <ThemeProvider>
        <SessionProvider>
          <MemoryRouter>
            <SearchPage />
          </MemoryRouter>
        </SessionProvider>
      </ThemeProvider>
    </QueryClientProvider>
  );
}

describe("SearchPage (Phase 2)", () => {
  beforeEach(() => {
    resetMockCounters();
  });

  it("auto-detects Java exception & app frames, redacts before search, and supports Ctrl+Enter + Clear", async () => {
    const searchSpy = vi.spyOn(bugMemoryApi, "search");
    renderSearchPage();

    const textarea = await screen.findByLabelText(/java stack trace input/i);
    await userEvent.click(screen.getByRole("button", { name: /load sample trace/i }));

    expect(screen.getByTestId("detected-exception-chip")).toHaveTextContent("NullPointerException");
    expect(screen.getAllByTestId("detected-frame-chip").map((el) => el.textContent)).toEqual([
      "PricingService.applyDiscount",
      "CartController.checkout",
    ]);
    expect(screen.getByTestId("redaction-count-badge")).toHaveTextContent("3 items hidden");

    // Submit using Ctrl+Enter shortcut
    fireEvent.keyDown(textarea, { key: "Enter", ctrlKey: true });

    await waitFor(() => {
      expect(searchSpy).toHaveBeenCalledTimes(1);
    });
    const sentTrace = searchSpy.mock.calls[0][0].stackTrace;
    expect(sentTrace).not.toContain("ghp_FakeSampleSecret");
    expect(sentTrace).not.toContain("alice@acme.corp");
    expect(sentTrace).toContain("[REDACTED_TOKEN]");

    await waitFor(() => {
      expect(screen.getByText(/Top 3 Evidence Matches/i)).toBeInTheDocument();
    });

    // Clear this search removes both input and previous results
    await userEvent.click(screen.getByRole("button", { name: /clear this search/i }));
    expect((textarea as HTMLTextAreaElement).value).toBe("");
    expect(screen.queryByText(/Top 3 Evidence Matches/i)).not.toBeInTheDocument();
    searchSpy.mockRestore();
  });

  it("blocks submission above 32,768 characters and allows one-click trim", async () => {
    renderSearchPage();
    const textarea = await screen.findByLabelText(/java stack trace input/i);
    const oversized = "java.lang.NullPointerException: " + "x".repeat(33_000);
    fireEvent.change(textarea, { target: { value: oversized } });

    const submitBtn = screen.getByTestId("search-submit-btn");
    expect(submitBtn).toBeDisabled();

    const trimBtn = screen.getByRole("button", { name: /trim to 32 kb limit/i });
    await userEvent.click(trimBtn);
    expect((textarea as HTMLTextAreaElement).value.length).toBe(32_768);
    expect(submitBtn).toBeEnabled();
  });
});
