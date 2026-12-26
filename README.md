# BugMemory — AI-Powered Bug Intelligence & Deterministic Retrieval Platform

**BugMemory** is a security-hardened, evidence-first engineering memory built with **Java 21, Spring Boot 4.2.0, Spring AI 2.1.0, PostgreSQL + `pgvector`, Flyway, React 19, TypeScript, Tailwind CSS v4, and Playwright**.

> **Core Principle:** The LLM never decides what historical bugs or fixes exist. Deterministic Java pipelines parse stack traces, compute canonical trace signatures, run hybrid retrieval (`Signature + FTS tsvector + pgvector RRF`), and enforce a strict citation & commit-URL verifier gate before displaying any AI synthesis. Weak candidates return **"No similar bug found"** instead of hallucinating.

---

## Key Features & Workspaces

1. **Search & Diagnose IDE (`/app/` & `/`)**
   - Line-numbered Java stack trace buffer with real-time Java exception/frame syntax highlighting and client-side secret redaction preview (`tokens`, `JWTs`, `emails`, `IPs`, `JDBC passwords`).
   - 5-stage diagnostic **Execution Console**: `[01] Signature extraction` → `[02] Keyword retrieval` → `[03] Vector retrieval` → `[04] Reciprocal rank fusion` → `[05] Verifier gate`.
   - 3-column results workbench separating ranked matches, canonical trace signature & commit diffs, and retrieval signal evidence + stale-fix detection.
2. **Bug Memory Explorer (`/app/explorer`)**
   - Compact developer issues table for tenant-scoped bug records (`GET /api/bugs`), filterable by repository, exception type, verification/SHA state, issue number, title, and commit SHA.
3. **Ingest & Security Lab (`/app/admin` — `ROLE_ADMIN`)**
   - **Repository Ingestion**: Queue asynchronous GitHub sync jobs (`POST /api/ingest`) with optional AES-256-GCM encrypted read-only PATs, inspect job execution logs, track API/LLM quotas, and run retrieval accuracy benchmarks (`POST /api/evaluate`).
   - **Security & Redaction Workbench**: Interactive split-pane redaction tester backed by `POST /api/preview-parse` and searchable security audit log (`auditLogs`).
4. **Issue Investigation (`/app/bug/:id`)**
   - Side-by-side query vs historical frame alignment, lazy diff viewer, verified commit provenance, retrieved ground-truth chunks, streaming SSE root-cause synthesis (`POST /api/explain/stream`), and developer feedback boost (`POST /api/feedback`).
5. **Authentication & Self-Registration (`/app/login`, `/app/register`, `/login`, `/register`)**
   - HttpOnly cookie sessions (`JSESSIONID`) with BREACH/SPA CSRF protection (`XSRF-TOKEN`) and zero browser `localStorage` persistence.
   - Real user registration (`POST /api/auth/register` & `POST /register`) enforcing `^[A-Za-z0-9_.-]{3,32}$` usernames, `8–128` char BCrypt-hashed passwords, reserved admin username protection, least-privilege `ROLE_USER` + Tenant `#1` provisioning, and zero-secret audit logging.

---

## Architecture (Offline / Online Database Boundary)

```text
Offline Ingestion Worker (@Async / Scheduled)
  GitHub REST API (Allowlisted HTTPS + ETag 304 + Rate-limit backoff)
    -> FixLinker (explicit "fixes/closes #N" & timeline cross-refs ONLY)
    -> RedactionService (tokens, keys, emails, IPs, JDBC passwords)
    -> StackTraceParser (exception + top 3-5 app frames, no line numbers/JDK noise)
    -> ChunkingIndexer -> EmbeddingProvider -> PostgreSQL + pgvector
                                   |
                        [ Shared Boundary: Postgres RLS ]
                                   |
Online Query & Verification Path
  Client Stack Trace -> Client Redact -> Server Redact -> StackTraceParser
    -> [1. Signature] + [2. tsvector Keyword] + [3. pgvector Cosine]
    -> RRF Fusion -> Optional RerankerProvider -> Dedupe -> Threshold & Quality Gate
    -> StaleFixDetector -> Top Matches (or "No similar bug found")
    -> SSE Stream: PromptSanitizer -> LlmProvider (JSON) -> ExplanationVerifier
```

---

## Repository Structure

```text
BugMemory/
├── src/main/java/com/bugmemory/
│   ├── config/          # Properties, local zero-Docker demo store (LocalDemoStoreConfig)
│   ├── parse/           # Java stack trace parser, noise stripper, canonical trace signature
│   ├── redact/          # Zero-secret regex scrubber & RedactionService
│   ├── ingest/          # GitHub REST client, FixLinker, ChunkingIndexer, async sync worker
│   ├── search/          # HybridSearchService (Signature + FTS + pgvector RRF + Reranker + StaleFix)
│   ├── explain/         # PromptSanitizer, LlmProvider (OpenAI/Anthropic/Ollama), SSE streaming
│   ├── verify/          # ExplanationVerifier (strict chunk ID & verified commit URL gate)
│   ├── feedback/        # Positive/negative signal collection with bounded boost & rate limit
│   ├── eval/            # RetrievalEvaluationService benchmark runner
│   ├── security/        # SecurityConfig (CSP 'self'), TenantContextFilter, AppUserRepository, UserRegistrationService
│   ├── observability/   # Micrometer stage latency, token, cost & verifier counters
│   └── web/             # Spring MVC Thymeleaf controller, REST/SSE APIs, SPA forwarding
├── src/main/resources/
│   ├── db/migration/    # Flyway SQL migrations (V1 schema, V2 FORCE RLS, V3 feedback)
│   ├── static/          # Self-hosted CSS/JS & built React SPA bundle under /static/app
│   └── templates/       # Thymeleaf templates (index, login, register)
├── frontend/
│   ├── src/api/         # API client (live + mock mode), TypeScript DTOs, mock fixtures
│   ├── src/components/  # AppShell, CommandPalette, IDE editor, results, diff & AI panels
│   ├── src/pages/       # SearchPage, ExplorerPage, AdminPage, BugDetailPage, HistoryPage, LoginPage
│   ├── src/styles/      # Self-hosted fonts (Space Grotesk, IBM Plex Sans, JetBrains Mono) & tokens
│   └── tests/e2e/       # Playwright Chromium E2E & responsive visual test suite
├── docker/              # Container setup helpers
├── scripts/             # Guided demo runners (demo.ps1, demo.sh)
└── .github/workflows/   # CI pipeline (mvn verify, Vitest, Playwright, Gitleaks, Trivy)
```

---

## Quick Start

### Option A: Zero-Docker Local Run (Spring Boot `local` Profile + Bundled SPA)
Runs both the Spring Boot backend API and the built high-tech React UI immediately with an in-memory tenant demo store:
```bash
# Windows PowerShell (JDK 21 required)
mvn spring-boot:run "-Dspring-boot.run.profiles=local"
```
Then open:
- **Developer Platform SPA:** `http://localhost:8080/app/login` (or `/app/register` to create a new account)
- **Thymeleaf UI:** `http://localhost:8080/`

**Default `local` profile demo accounts** (configured in `application-local.yml` & `LocalDemoStoreConfig.java`):
- Admin (`ROLE_ADMIN` — access to all modules including Ingest & Security Lab): `admin` / `demo-admin-pass`
- Standard Developer (`ROLE_USER` — scoped to `acme/payments`): `alice` / `demo-user-pass`
- Or self-register a new developer account at `/app/register` or `/register` (`ROLE_USER`, Tenant `#1`).

### Option B: Frontend Dev Mode (Vite Hot Reload)
```bash
cd frontend
npm install
npm run dev                  # Mock API standalone preview on http://localhost:5173
# OR proxy /api requests to Spring Boot running on :8080:
npm run dev -- --mode spring
```
To rebuild the production React SPA into `src/main/resources/static/app`:
```bash
cd frontend && npm run build:spring
```

### Option C: Full Stack (Docker PostgreSQL + `pgvector` + Spring Boot)
1. Copy and configure secrets via environment variables:
   ```bash
   cp .env.example .env
   ```
2. Start PostgreSQL + `pgvector` (Flyway automatically applies `V1`, `V2`, `V3`):
   ```bash
   docker compose up -d postgres
   mvn spring-boot:run
   ```

---

## Threat Model (OWASP Top 10 for LLM Applications)

| Risk / OWASP LLM Mapping | Control Implemented | Automated Test |
|---|---|---|
| **Prompt Injection (`LLM01`)** | XML tag escaping via `PromptSanitizer` (`<untrusted_stack_trace>`, `<untrusted_chunks>`), tool-less LLM calls, strict JSON schema (`FAIL_ON_UNKNOWN_PROPERTIES`) | `PromptSanitizerTest`, `SecurityEndToEndTest` |
| **Secret & PII Disclosure (`LLM02`)** | Client pre-submit scanner + server `RedactionService` before DB, embeddings, LLM, or logs; AES-256-GCM encrypted GitHub tokens; zero `localStorage` | `RedactionPreview.test.tsx`, `RedactionServiceTest`, `SecurityEndToEndTest` |
| **Improper Output Handling & Hallucinations (`LLM05`, `LLM09`)** | `ExplanationVerifier` rejects unknown `chunk_id` citations and unverified commit URLs; React `SafeText` rendering; strict `'self'` CSP; `rel="noopener noreferrer"` | `ExplanationVerifierTest`, `AiSummary.test.tsx`, Playwright XSS E2E |
| **Unbounded Consumption & DoS (`LLM06`, `LLM10`)** | 32 KB trace cap; bounded GitHub paging/body/diff sizes; per-IP RPM limits (`429`); per-user daily LLM token quota + token caps; feedback rate limiting | `RateLimitFilterTest`, `ExplainerServiceTest`, `FeedbackWidget.test.tsx` |
| **Cross-Tenant Leakage (`API1` BOLA)** | `TenantRlsExecutor` (`SET LOCAL app.current_tenant_id`), PostgreSQL `FORCE ROW LEVEL SECURITY` on `bugmemory_app`, `RepoAuthorizationService` | `BugMemoryPostgresIntegrationTest`, `SecurityEndToEndTest` |
| **Forged Webhooks & SSRF** | Constant-time HMAC-SHA256 `X-Hub-Signature-256`; strict host allowlist (`api.github.com`, `github.com`) | `GitHubWebhookControllerTest`, `GitHubHostValidatorTest` |
| **Supply Chain & CI Scanning (`LLM03`)** | Never executes ingested repo code; CI runs `mvn verify`, Vitest/Playwright, **Gitleaks**, and **Trivy** (`CRITICAL,HIGH`) | [ci.yml](.github/workflows/ci.yml) |

---

## Observability & Evaluation Benchmarks

- **Actuator Telemetry:** `/actuator/health` (public readiness summary); `/actuator/metrics`, `/actuator/info`, and `/api/admin/overview` gated by `ROLE_ADMIN`.
- [BugMemoryMetricsService.java](src/main/java/com/bugmemory/observability/BugMemoryMetricsService.java) records per-stage retrieval timers (`parse`, `signature`, `keyword`, `vector`, `rerank`, `total`), `bugmemory.llm.tokens`, estimated cost, and `bugmemory.verify.outcome` (`PASS`/`REJECT`).

Executed via `RetrievalEvaluationBenchmarkTest` (`24` held-out fixed-bug queries across `8` clusters, `6` negative out-of-distribution traces, and `4` adversarial citation checks) and `SearchLoadBenchmarkTest` (`n = 200` concurrent queries across `8` threads):

| Mode | Top-1 Hits | Top-1 Accuracy | Top-3 Hits | Top-3 Accuracy | Self Leaks |
|---|---:|---:|---:|---:|---:|
| `SIGNATURE_ONLY` | 19/24 | 79.2% | 20/24 | 83.3% | 0 |
| `KEYWORD_ONLY` | 23/24 | 95.8% | 24/24 | 100.0% | 0 |
| `VECTOR_ONLY` | 24/24 | 100.0% | 24/24 | 100.0% | 0 |
| `HYBRID` (with quality gate & `LexicalOverlapRerankerProvider`) | 23/24 | 95.8% | 24/24 | 100.0% | 0 |

---

## Running Tests

- **Backend (Java 21):** `mvn test` — **55 tests run** (`54` passed, `0` failed, `1` skipped `BugMemoryPostgresIntegrationTest` when Docker is absent).
- **Frontend Unit & Build Checks:**
  ```bash
  cd frontend
  npm run typecheck    # tsc --noEmit
  npm test             # 26 Vitest tests across 11 suites
  npm run build:spring # builds SPA into src/main/resources/static/app
  ```
- **End-to-End Browser Tests:**
  ```bash
  cd frontend
  npx playwright test --reporter=list # 7 Playwright Chromium E2E tests
  ```
