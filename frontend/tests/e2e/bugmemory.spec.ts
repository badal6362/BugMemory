import { expect, test } from "@playwright/test";
import path from "path";

const SCREENSHOT_DIR = path.resolve(process.cwd(), "screenshots");

test.describe("BugMemory End-to-End Flows & Security", () => {
  test("paste, redaction preview, Ctrl+Enter search, detail diff, verified AI, citation & feedback", async ({
    page,
  }) => {
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto("/");

    // Accessibility landmark + dark mode default + empty sample CTA
    await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");
    await expect(page.getByRole("main")).toBeVisible();

    // Load sample trace with embedded fake secret, email & IP
    await page.getByRole("button", { name: /load sample trace/i }).click();
    await expect(page.getByTestId("redaction-count-badge")).toContainText("3 items hidden");
    await expect(page.getByTestId("detected-exception-chip")).toHaveText("NullPointerException");

    // Submit with Ctrl+Enter keyboard shortcut
    const textarea = page.getByLabel(/java stack trace input/i);
    await textarea.press("Control+Enter");

    // Verify Top 3 results render cleanly (stale fix banner visible on #88)
    await expect(page.getByText(/Top 3 Evidence Matches/i)).toBeVisible();
    await expect(page.getByTestId("bug-match-card-42")).toBeVisible();
    await expect(page.getByTestId("bug-match-card-88")).toBeVisible();
    await expect(page.getByTestId("card-stale-warning")).toContainText("3 newer commits");

    await page.screenshot({
      path: path.join(SCREENSHOT_DIR, "search-results-dark.png"),
      fullPage: true,
      animations: "disabled",
    });

    // Give feedback on match #42
    const feedback42 = page.getByTestId("feedback-widget-42");
    await feedback42.getByRole("button", { name: /thumbs up/i }).click();
    await expect(feedback42.getByRole("status")).toContainText(/positive signal recorded/i);
    await feedback42.getByRole("button", { name: "Exact match" }).click();

    // Open Bug Detail #42
    await page
      .getByTestId("bug-match-card-42")
      .getByRole("link", { name: /inspect trace & fix/i })
      .click();

    await expect(page).toHaveURL(/\/bug\/42$/);
    await expect(page.getByTestId("lazy-diff-viewer")).toBeVisible();

    // Matching app frames highlighted & library frames collapsed by default
    const histFrames = page.getByTestId("historical-frames-list");
    await expect(histFrames.locator('[data-matched="true"]')).toHaveCount(2);
    await page.getByTestId("toggle-library-frames-btn").click();
    await expect(histFrames).toContainText("FrameworkServlet.service");

    // Wait for AI Summary streaming -> Verified badge & click citation chip
    await expect(page.getByTestId("ai-verified-badge")).toHaveText(/Verified/);
    await page.getByTestId("citation-chip-501").click();
    await expect(page.locator("#chunk-501")).toHaveAttribute("data-highlighted", "true");

    await page.screenshot({
      path: path.join(SCREENSHOT_DIR, "bug-detail-verified.png"),
      fullPage: true,
      animations: "disabled",
    });

    // Assert zero traces or tokens written to localStorage
    const lsLength = await page.evaluate(() => window.localStorage.length);
    expect(lsLength).toBe(0);
  });

  test("hits the No similar bug found state cleanly", async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto("/");
    const textarea = page.getByLabel(/java stack trace input/i);
    await textarea.fill(
      "com.acme.NonExistentCustomException: no-match custom failure\n\tat com.acme.Unknown.exec(Unknown.java:12)"
    );
    await page.getByTestId("search-submit-btn").click();

    await expect(page.getByTestId("no-similar-bug-state")).toContainText("No similar bug found");
    await page.screenshot({
      path: path.join(SCREENSHOT_DIR, "no-match-state.png"),
      fullPage: true,
    });
  });

  test("falls back to 'Explanation unavailable, showing evidence only' when verification fails", async ({
    page,
  }) => {
    await page.goto("/bug/91");

    await expect(page.getByTestId("ai-verification-fallback")).toContainText(
      "Explanation unavailable, showing evidence only"
    );
    await expect(page.getByTestId("ai-verified-badge")).toHaveCount(0);
    await page.screenshot({
      path: path.join(SCREENSHOT_DIR, "verification-failed.png"),
      fullPage: true,
    });
  });

  test("renders malicious XSS issue titles as inert text, blocks unsafe commit links, and hides secrets", async ({
    page,
  }) => {
    let dialogTriggered = false;
    page.on("dialog", async (dialog) => {
      dialogTriggered = true;
      await dialog.dismiss();
    });

    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto("/");
    const textarea = page.getByLabel(/java stack trace input/i);
    await textarea.fill(
      "java.lang.IllegalStateException: xss-fixture check\n\tat com.acme.auth.SessionFilter.doFilter(SessionFilter.java:42)"
    );
    await page.getByTestId("search-submit-btn").click();

    const card = page.getByTestId("bug-match-card-99");
    await expect(card).toBeVisible();
    await expect(card).toContainText("<script>alert('xss')</script>");
    await expect(card.locator("script")).toHaveCount(0);
    await expect(card.locator("img")).toHaveCount(0);
    await expect(card).not.toContainText("ghp_LeakedApiToken");
    await expect(card.getByTestId("unsafe-commit-suppressed")).toContainText(
      "Unverified commit URL suppressed"
    );
    expect(dialogTriggered).toBe(false);
  });

  test("admin evaluation console and light mode switch work on desktop & tablet", async ({
    page,
  }) => {
    await page.setViewportSize({ width: 820, height: 900 });
    await page.goto("/admin");

    await expect(page.getByTestId("evaluation-dashboard-chart")).toBeVisible();
    await expect(page.getByText(/Hybrid \(RRF\)/i)).toBeVisible();

    await page.getByRole("button", { name: /switch to light mode/i }).click();
    await expect(page.locator("html")).toHaveAttribute("data-theme", "light");

    await page.screenshot({
      path: path.join(SCREENSHOT_DIR, "admin-light-tablet.png"),
      fullPage: true,
    });
  });

  test("explorer issues view, security redaction lab tab, and mobile responsive viewport", async ({
    page,
  }) => {
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto("/explorer");
    await expect(page.getByRole("heading", { name: /Bug Memory Explorer/i })).toBeVisible();
    await expect(page.getByText("#42")).toBeVisible();

    // Filter by issue search
    await page.getByLabel(/search indexed bugs/i).fill("TaxEngine");
    await expect(page.getByText("#91")).toBeVisible();
    await page.getByRole("button", { name: /clear/i }).click();

    await page.screenshot({
      path: path.join(SCREENSHOT_DIR, "explorer-dark.png"),
      fullPage: true,
      animations: "disabled",
    });

    // Security & Redaction Lab tab
    await page.goto("/admin");
    await page.getByRole("tab", { name: /Security & Redaction/i }).click();
    await expect(page.getByText(/Redaction & Canonical Frame Workbench/i)).toBeVisible();
    await page.screenshot({
      path: path.join(SCREENSHOT_DIR, "security-lab-dark.png"),
      fullPage: true,
    });

    // Mobile responsive check (zero horizontal overflow)
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto("/");
    await expect(page.getByRole("button", { name: /toggle navigation drawer/i })).toBeVisible();
    const hasOverflow = await page.evaluate(
      () => document.documentElement.scrollWidth > window.innerWidth + 1
    );
    expect(hasOverflow).toBe(false);
    await page.screenshot({
      path: path.join(SCREENSHOT_DIR, "search-mobile-dark.png"),
      fullPage: true,
    });
  });

  test("register page creates a new standard developer account and logs in cleanly", async ({
    page,
  }) => {
    await page.setViewportSize({ width: 1280, height: 850 });
    await page.goto("/register");

    await expect(page.getByRole("heading", { name: /Create Developer Account/i })).toBeVisible();
    await page.getByLabel(/username/i).fill("new.engineer");
    await page.getByLabel(/^password$/i).fill("StrongDevPass1!");
    await page.getByLabel(/confirm password/i).fill("StrongDevPass1!");
    await expect(page.getByText(/HARDENED/i)).toBeVisible();

    await page.screenshot({
      path: path.join(SCREENSHOT_DIR, "register-dark.png"),
      fullPage: true,
      animations: "disabled",
    });

    await page.getByRole("button", { name: /create account & sign in/i }).click();
    await expect(page).toHaveURL(/\/$/);
    await expect(page.getByRole("button", { name: /account menu/i })).toContainText("new.engineer");
    await expect(page.getByRole("link", { name: /ingest & security lab/i })).toHaveCount(0);
  });
});
