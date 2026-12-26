import { MemoryRouter } from "react-router-dom";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it } from "vitest";
import { AppRoutes } from "@/App";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ThemeProvider } from "@/context/ThemeContext";
import { SessionProvider } from "@/context/SessionContext";
import { resetMockCounters, setMockSessionUser } from "@/api/client";
import { MOCK_USER_ADMIN, MOCK_USER_DEV } from "@/api/mockFixtures";

function renderApp(initialEntries = ["/"]) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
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

describe("AppShell, Theme & Role Gating", () => {
  beforeEach(() => {
    resetMockCounters();
  });

  it("toggles between dark (default) and light theme without touching localStorage", async () => {
    setMockSessionUser(MOCK_USER_ADMIN);
    renderApp();

    expect(document.documentElement.getAttribute("data-theme")).toBe("dark");
    const themeBtn = await screen.findByRole("button", { name: /switch to light mode/i });
    await userEvent.click(themeBtn);
    expect(document.documentElement.getAttribute("data-theme")).toBe("light");
    expect(window.localStorage.length).toBe(0);
  });

  it("hides Admin link and blocks /admin route for standard USER role", async () => {
    setMockSessionUser(MOCK_USER_DEV);
    renderApp(["/admin"]);

    await waitFor(() => {
      expect(screen.getByRole("alert")).toHaveTextContent(/Administrator privileges/i);
    });
    expect(screen.queryByRole("link", { name: /^admin$/i })).not.toBeInTheDocument();
  });
});
