import { MemoryRouter } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it } from "vitest";
import { AppRoutes } from "@/App";
import { ThemeProvider } from "@/context/ThemeContext";
import { SessionProvider } from "@/context/SessionContext";
import { resetMockCounters, setMockSessionUser } from "@/api/client";
import { MOCK_USER_ADMIN } from "@/api/mockFixtures";

function renderApp() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={qc}>
      <ThemeProvider>
        <SessionProvider>
          <MemoryRouter initialEntries={["/"]}>
            <AppRoutes />
          </MemoryRouter>
        </SessionProvider>
      </ThemeProvider>
    </QueryClientProvider>
  );
}

describe("CommandPalette (Phase 7)", () => {
  beforeEach(() => {
    resetMockCounters();
    setMockSessionUser(MOCK_USER_ADMIN);
  });

  it("opens via Ctrl+K, filters commands, switches theme, and closes on Escape", async () => {
    renderApp();
    await screen.findByRole("heading", { level: 1 });

    fireEvent.keyDown(window, { key: "k", ctrlKey: true });
    expect(screen.getByTestId("command-palette-dialog")).toBeInTheDocument();

    const filterInput = screen.getByLabelText(/filter commands/i);
    await userEvent.type(filterInput, "light");

    await userEvent.click(screen.getByRole("menuitem", { name: /switch to light mode/i }));
    expect(document.documentElement.getAttribute("data-theme")).toBe("light");
    expect(screen.queryByTestId("command-palette-dialog")).not.toBeInTheDocument();

    fireEvent.keyDown(window, { key: "k", ctrlKey: true });
    expect(screen.getByTestId("command-palette-dialog")).toBeInTheDocument();
    fireEvent.keyDown(window, { key: "Escape" });
    expect(screen.queryByTestId("command-palette-dialog")).not.toBeInTheDocument();
  });
});
