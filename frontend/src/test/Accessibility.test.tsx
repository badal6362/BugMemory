import { MemoryRouter } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { AppRoutes } from "@/App";
import { ThemeProvider } from "@/context/ThemeContext";
import { SessionProvider } from "@/context/SessionContext";

describe("Accessibility & Keyboard Navigation", () => {
  it("exposes skip link, semantic landmarks, primary heading, and / shortcut focus", async () => {
    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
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

    expect(screen.getByRole("link", { name: /skip to main content/i })).toHaveAttribute(
      "href",
      "#main-content"
    );
    expect(screen.getByRole("banner")).toBeInTheDocument();
    expect(screen.getByRole("main")).toBeInTheDocument();
    expect(await screen.findByRole("heading", { level: 1 })).toHaveTextContent(
      /Search & Diagnose/i
    );

    // Pressing '/' focuses the stack trace textarea
    await userEvent.keyboard("/");
    expect(screen.getByLabelText(/java stack trace input/i)).toHaveFocus();
  });
});
