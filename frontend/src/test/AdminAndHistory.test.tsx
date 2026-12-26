import { MemoryRouter } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it } from "vitest";
import { AppRoutes } from "@/App";
import { ThemeProvider } from "@/context/ThemeContext";
import { SessionProvider } from "@/context/SessionContext";
import { resetMockCounters, setMockSessionUser } from "@/api/client";
import { MOCK_USER_ADMIN } from "@/api/mockFixtures";

function renderApp(initialEntries: string[]) {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={qc}>
      <ThemeProvider>
        <SessionProvider>
          <MemoryRouter initialEntries={initialEntries}>
            <AppRoutes />
          </MemoryRouter>
        </SessionProvider>
      </ThemeProvider>
    </QueryClientProvider>
  );
}

describe("Admin Console & Opt-In History (Phase 7)", () => {
  beforeEach(() => {
    resetMockCounters();
    setMockSessionUser(MOCK_USER_ADMIN);
  });

  it("renders admin sync jobs, rate limits, link confidence, evaluation chart, and audit logs", async () => {
    renderApp(["/admin"]);

    await waitFor(() => {
      expect(screen.getByTestId("evaluation-dashboard-chart")).toBeInTheDocument();
    });

    expect(screen.getByText(/48 \/ 60 RPM/)).toBeInTheDocument();
    expect(screen.getByText(/ISSUE_TIMELINE_CLOSED/)).toBeInTheDocument();
    expect(screen.getByText(/Signature Only/i)).toBeInTheDocument();
    expect(screen.getByText(/Hybrid \(RRF\)/i)).toBeInTheDocument();
    expect(screen.getAllByText(/IN_PROGRESS/).length).toBeGreaterThan(0);
    expect(screen.getByText(/INGEST_QUEUED/)).toBeInTheDocument();

    // Queue a new repository sync job
    await userEvent.type(screen.getByLabelText(/repository \(owner\/name\)/i), "acme/billing");
    await userEvent.click(screen.getByRole("button", { name: /queue background sync/i }));

    await waitFor(() => {
      expect(screen.getAllByText("acme/billing").length).toBeGreaterThan(0);
    });
  });

  it("keeps history opt-in off by default and records only in volatile memory when enabled", async () => {
    renderApp(["/history"]);

    const toggle = await screen.findByLabelText(/enable session history/i);
    expect(toggle).not.toBeChecked();
    expect(screen.getByText(/Session search history is disabled/i)).toBeInTheDocument();

    await userEvent.click(toggle);
    expect(toggle).toBeChecked();
    expect(window.localStorage.length).toBe(0);

    // Search while opted in
    await userEvent.click(await screen.findByRole("link", { name: /^search & diagnose$/i }));
    await userEvent.click(await screen.findByRole("button", { name: /load sample trace/i }));
    await userEvent.click(screen.getByTestId("search-submit-btn"));

    await waitFor(() => {
      expect(screen.getByText(/Top 3 Evidence Matches/i)).toBeInTheDocument();
    });

    await userEvent.click(await screen.findByRole("link", { name: /history \(1\)/i }));
    expect(screen.getByTestId("history-entries-list")).toHaveTextContent(
      "NullPointerException|PricingService.applyDiscount|CartController.checkout"
    );

    await userEvent.click(screen.getByRole("button", { name: /clear history/i }));
    expect(screen.queryByTestId("history-entries-list")).not.toBeInTheDocument();
    expect(window.localStorage.length).toBe(0);
  });
});
