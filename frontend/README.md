# BugMemory Frontend

Developer-grade, evidence-first React + TypeScript UI for **BugMemory**. Engineers paste a Java stack trace, inspect masked secrets before any network call, review Top 3 matching historical fixes with signal breakdowns and stale-fix warnings, inspect lazy-loaded commit diffs, and read strictly citation-verified AI summaries.

---

## Stack
- **Framework:** React 19 + TypeScript + Vite 6
- **Styling & UI:** Tailwind CSS v4 + `shadcn/ui` primitives (`Radix Slot`, `CVA`, `lucide-react`)
- **State & Streaming:** TanStack Query v5 + `fetch` `ReadableStream` SSE client
- **Code Splitting:** `React.lazy()` lazy-loaded unified diff viewer (`DiffViewer`)
- **Testing:** Vitest + React Testing Library (`25` unit/component tests) + Playwright Chromium E2E (`5` E2E & XSS tests)

---

## Security & Design Principles
- **Zero `dangerouslySetInnerHTML`:** Untrusted repository text, commit messages, diffs, and streamed summaries render via [`SafeText`](src/components/SafeText.tsx) with an extra client-side redaction pass (`redactDisplaySecrets`).
- **Pre-Submit Redaction Preview:** [`RedactionPreviewPanel`](src/components/search/RedactionPreviewPanel.tsx) scans tokens (`ghp_`, `github_pat_`, JWT, AWS `AKIA`, Bearer, JDBC passwords), emails, and IPs in the browser, highlights masked values, and displays `"N items hidden"` before submit.
- **Verified Commit Links Only:** [`isSafeCommitUrl`](src/lib/security.ts) blocks rendering links unless both `commitUrlVerified === true` and the URL matches `https://github.com/<owner>/<repo>/commit/<sha>`, opening only with `rel="noopener noreferrer"`.
- **Verifier-Gated AI Summary:** [`AiSummaryPanel`](src/components/ai/AiSummaryPanel.tsx) renders **"Verified"** *only* when the verification gate passes; otherwise it discards ungrounded text and displays `"Explanation unavailable, showing evidence only"`.
- **Zero `localStorage` Persistence & Strict CSP:** Auth uses `httpOnly` session cookies (`credentials: "include"`) + CSRF headers (`X-XSRF-TOKEN`); opt-in history lives strictly in volatile in-memory state. Zero inline `<script>` or `eval`.
- **WCAG AA Dark Default + Light Mode:** Design tokens defined in [`src/styles/tokens.css`](src/styles/tokens.css), with skip-link, keyboard shortcuts (`/` or `Ctrl/Cmd+K` focus, `Ctrl/Cmd+Enter` search), and full landmark roles.

---

## Quick Start

### Develop Against Mock API (Default)
```bash
cd frontend
npm install
npm run dev
```
Mock fixtures in [`src/api/mockFixtures.ts`](src/api/mockFixtures.ts) simulate verified matches, stale-fix warnings (`#88`), failed verification fallback (`#91`), `"No similar bug found"`, XSS/raw-secret sanitization (`xss-fixture`), `429` rate limits, `401` session expiration, and `IN_PROGRESS` background syncs.

### Build Static Bundle for Spring Boot
```bash
npm run build           # Outputs standalone static dist/
npm run build:spring    # Outputs static SPA bundle into ../src/main/resources/static/app
```
To point the frontend at a live Spring Boot backend (`/api/*`), set `VITE_USE_MOCK_API=false`.

---

## Running Tests
```bash
npm run typecheck       # TypeScript strict check
npm test                # Vitest + React Testing Library (25 tests)
npm run build           # Production TypeScript + Vite build
npx playwright test     # Playwright Chromium E2E + XSS + screenshots (5 tests)
```
*(Note: On proxied hosts, set `NO_PROXY=127.0.0.1,localhost` before running `npx playwright test` so Chromium connects directly to local Vite preview.)*

---

## Screenshots (Captured Live via Playwright Chromium)

- Search, Redaction Preview (`3 items hidden`), Confidence Meter & Why-Matched Breakdown (Dark Mode):
  ![Search Results](screenshots/search-results-dark.png)

- Bug Detail, Side-by-Side Matched Frames, Lazy Diff Viewer & Verified AI Summary:
  ![Bug Detail Verified](screenshots/bug-detail-verified.png)

- First-Class `"No similar bug found"` Threshold State:
  ![No Match State](screenshots/no-match-state.png)

- Failed Verification Fallback (`"Explanation unavailable, showing evidence only"`):
  ![Verification Failed](screenshots/verification-failed.png)

- Admin & Evaluation Console on Tablet Viewport (Light Mode):
  ![Admin Evaluation Tablet Light](screenshots/admin-light-tablet.png)
