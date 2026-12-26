import { MemoryRouter, Route, Routes } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { StaleFixWarningBanner } from "@/components/detail/StaleFixWarningBanner";
import { SideBySideTraceComparison } from "@/components/detail/SideBySideTraceComparison";
import { BugDetailPage } from "@/pages/BugDetailPage";
import { ThemeProvider } from "@/context/ThemeContext";
import { SessionProvider } from "@/context/SessionContext";
import { SAMPLE_JAVA_TRACE } from "@/api/mockFixtures";

describe("Bug Detail, Stale Warning & Trace Comparison (Phase 4)", () => {
  it("renders stale-fix warning banner with overlapping files and hides when fresh", () => {
    const { rerender } = render(
      <StaleFixWarningBanner
        staleFixInfo={{
          stale: true,
          newerFixCount: 3,
          overlappingFiles: ["src/PricingService.java", "src/CartController.java"],
          warningMessage: "3 newer commits touched PricingService.java since this fix.",
        }}
      />
    );

    const banner = screen.getByTestId("stale-fix-warning-banner");
    expect(banner).toHaveTextContent("3 newer fixes have modified these files");
    expect(banner).toHaveTextContent("src/PricingService.java");
    expect(banner).toHaveTextContent("src/CartController.java");

    rerender(
      <StaleFixWarningBanner
        staleFixInfo={{ stale: false, newerFixCount: 0, overlappingFiles: [], warningMessage: "" }}
      />
    );
    expect(screen.queryByTestId("stale-fix-warning-banner")).not.toBeInTheDocument();
  });

  it("highlights matching application frames and collapses library frames by default", async () => {
    render(
      <SideBySideTraceComparison
        queryTrace={SAMPLE_JAVA_TRACE}
        historicalFrames={[
          {
            className: "com.acme.checkout.PricingService",
            simpleClassName: "PricingService",
            methodName: "applyDiscount",
            fileName: "PricingService.java",
            lineNumber: 84,
            applicationFrame: true,
            qualifiedMethod: "PricingService.applyDiscount",
          },
          {
            className: "org.springframework.web.servlet.FrameworkServlet",
            simpleClassName: "FrameworkServlet",
            methodName: "service",
            fileName: "FrameworkServlet.java",
            lineNumber: 885,
            applicationFrame: false,
            qualifiedMethod: "FrameworkServlet.service",
          },
        ]}
      />
    );

    const histList = screen.getByTestId("historical-frames-list");
    expect(histList.querySelectorAll('[data-matched="true"]')).toHaveLength(1);
    expect(screen.queryByText(/FrameworkServlet\.service/)).not.toBeInTheDocument();

    await userEvent.click(screen.getByTestId("toggle-library-frames-btn"));
    expect(screen.getAllByText(/FrameworkServlet\.service/).length).toBeGreaterThanOrEqual(1);
  });

  it("loads BugDetailPage with lazy diff viewer and verified commit link", async () => {
    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={qc}>
        <ThemeProvider>
          <SessionProvider>
            <MemoryRouter initialEntries={[{ pathname: "/bug/88", state: { queryTrace: SAMPLE_JAVA_TRACE } }]}>
              <Routes>
                <Route path="/bug/:id" element={<BugDetailPage />} />
              </Routes>
            </MemoryRouter>
          </SessionProvider>
        </ThemeProvider>
      </QueryClientProvider>
    );

    await waitFor(() => {
      expect(screen.getByTestId("stale-fix-warning-banner")).toBeInTheDocument();
    });
    await waitFor(() => {
      expect(screen.getByTestId("lazy-diff-viewer")).toBeInTheDocument();
    });
    expect(screen.getByRole("link", { name: /open verified commit on github/i })).toHaveAttribute(
      "rel",
      "noopener noreferrer"
    );
  });
});
