import {
  ApiHttpError,
  type AdminOverviewDto,
  type AuthUser,
  type BugDetailDto,
  type BugSummaryDto,
  type EvaluationReportDto,
  type FeedbackRequestDto,
  type FeedbackResponseDto,
  type IngestionJobSummaryDto,
  type PreviewParseResponse,
  type RepoSummary,
  type SearchRequestDto,
  type SearchResponseDto,
  type VerifiedExplanationResultDto,
} from "./types";
import { isSafeCommitUrl, parseJavaTraceClient, scanAndRedactInput } from "@/lib/security";

const delay = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

const DEFAULT_MOCK_ADMIN: AuthUser = {
  username: "admin",
  tenantId: 1,
  role: "ADMIN",
  sessionExpiresInSeconds: 1800,
};

let mockSessionUser: AuthUser | null = DEFAULT_MOCK_ADMIN;
let mockFeedbackVotes = 0;
const mockRegisteredUsers = new Map<string, { username: string; password: string }>();

export function isMockModeEnabled(): boolean {
  return import.meta.env.VITE_USE_MOCK_API !== "false";
}

export function setMockSessionUser(user: AuthUser | null): void {
  mockSessionUser = user;
}

export function resetMockCounters(): void {
  mockFeedbackVotes = 0;
  mockSessionUser = DEFAULT_MOCK_ADMIN;
  mockRegisteredUsers.clear();
}

function readCsrfCookie(): string | null {
  if (typeof document === "undefined") {
    return null;
  }
  const cookies = document.cookie ? document.cookie.split(";") : [];
  for (const raw of cookies) {
    const [k, ...rest] = raw.trim().split("=");
    if (k === "XSRF-TOKEN" && rest.length > 0) {
      return decodeURIComponent(rest.join("="));
    }
  }
  const meta = document.querySelector('meta[name="_csrf"]')?.getAttribute("content");
  return meta || null;
}

async function httpJson<T>(url: string, init: RequestInit = {}): Promise<T> {
  if (typeof navigator !== "undefined" && navigator.onLine === false) {
    throw new ApiHttpError("You appear to be offline. Reconnect and try again.", 0);
  }
  const headers = new Headers(init.headers);
  if (init.body && !headers.has("Content-Type")) {
    headers.set("Content-Type", "application/json");
  }
  const csrf = readCsrfCookie();
  if (csrf && init.method && init.method !== "GET") {
    headers.set("X-XSRF-TOKEN", csrf);
  }

  const resp = await fetch(url, {
    ...init,
    credentials: "include",
    headers,
  });

  if (resp.status === 401) {
    throw new ApiHttpError("Session expired. Sign in again to continue.", 401);
  }
  if (resp.status === 429) {
    const retryAfter = Number.parseInt(resp.headers.get("Retry-After") || "30", 10);
    throw new ApiHttpError(
      "Rate limit reached. Please wait before trying again.",
      429,
      Number.isFinite(retryAfter) ? retryAfter : 30
    );
  }
  if (!resp.ok) {
    const body = await resp.json().catch(() => ({ error: `HTTP ${resp.status}` }));
    throw new ApiHttpError(body.error || `Request failed (${resp.status})`, resp.status);
  }
  if (resp.status === 204) {
    return undefined as T;
  }
  return (await resp.json()) as T;
}

function rankToStrength(rank: number | null | undefined, exact = false): number {
  if (rank === null || rank === undefined) return 0;
  if (exact) return 98;
  return Math.max(20, Math.round(100 - (rank - 1) * 14));
}

function adaptLiveSearchResponse(raw: Record<string, unknown>): SearchResponseDto {
  const rawMatches = Array.isArray(raw.matches) ? raw.matches : [];
  return {
    parsedTrace: raw.parsedTrace as SearchResponseDto["parsedTrace"],
    collapsedDuplicates: Number(raw.collapsedDuplicates ?? 0),
    weakMatch: Boolean(raw.weakMatch),
    confidenceThreshold: Number(raw.confidenceThreshold ?? 0.012),
    statusMessage: String(raw.statusMessage ?? ""),
    matches: rawMatches.map((item) => {
      const m = item as Record<string, unknown>;
      const sig = (m.matchedSignals ?? {}) as Record<string, unknown>;
      const score = Number(m.score ?? 0);
      const staleInfo = (m.staleFixInfo ?? {
        stale: false,
        newerFixCount: 0,
        overlappingFiles: [],
        warningMessage: "",
      }) as SearchResponseDto["matches"][number]["staleFixInfo"];
      const commitUrl = String(m.commitUrl ?? "");
      const exact = Boolean(sig.exactSignatureMatch);
      const sigRank = (sig.signatureRank as number | null | undefined) ?? null;
      const kwRank = (sig.keywordRank as number | null | undefined) ?? null;
      const vecRank = (sig.vectorRank as number | null | undefined) ?? null;
      return {
        bugRecordId: Number(m.bugRecordId),
        repoId: Number(m.repoId),
        repositoryFullName: String(m.repositoryFullName ?? ""),
        githubNumber: Number(m.githubNumber),
        titleRedacted: String(m.titleRedacted ?? ""),
        exceptionType: String(
          m.exceptionType ?? String(m.traceSignature ?? "").split("|")[0] ?? "Exception"
        ),
        traceSignature: String(m.traceSignature ?? ""),
        fixedAt: String(m.fixedAt ?? new Date().toISOString()),
        fixStatus: staleInfo.stale ? "STALE_FIX" : "FIXED",
        commitSha: String(m.commitSha ?? ""),
        commitUrl,
        commitUrlVerified:
          typeof m.commitUrlVerified === "boolean"
            ? m.commitUrlVerified
            : isSafeCommitUrl(commitUrl, true),
        commitMessageRedacted: String(m.commitMessageRedacted ?? ""),
        changedFiles: Array.isArray(m.changedFiles) ? (m.changedFiles as string[]) : [],
        linkConfidence: Number(m.linkConfidence ?? 0.9),
        linkSource: String(m.linkSource ?? "PR_CLOSING_KEYWORD"),
        score,
        confidenceBand: score >= 0.045 ? "HIGH" : score >= 0.025 ? "MEDIUM" : "LOW",
        duplicateCount: Number(m.duplicateCount ?? 0),
        duplicateBugNumbers: Array.isArray(m.duplicateBugNumbers)
          ? (m.duplicateBugNumbers as number[])
          : [],
        matchedSignals: {
          signatureRank: sigRank,
          keywordRank: kwRank,
          vectorRank: vecRank,
          signatureStrength: Number(sig.signatureStrength ?? rankToStrength(sigRank, exact)),
          keywordStrength: Number(sig.keywordStrength ?? rankToStrength(kwRank)),
          vectorStrength: Number(sig.vectorStrength ?? rankToStrength(vecRank)),
          rrfScore: Number(sig.rrfScore ?? score),
          feedbackBoost: Number(sig.feedbackBoost ?? 0),
          exactSignatureMatch: exact,
        },
        staleFixInfo: staleInfo,
        retrievedChunks: Array.isArray(m.retrievedChunks)
          ? (m.retrievedChunks as SearchResponseDto["matches"][number]["retrievedChunks"])
          : [],
      };
    }),
  };
}

export const bugMemoryApi = {
  async getMe(): Promise<AuthUser> {
    if (isMockModeEnabled()) {
      await delay(30);
      if (!mockSessionUser) {
        throw new ApiHttpError("Authentication required", 401);
      }
      return mockSessionUser;
    }
    return httpJson<AuthUser>("/api/auth/me");
  },

  async login(username: string, password: string): Promise<AuthUser> {
    if (import.meta.env.VITE_USE_MOCK_API !== "false") {
      const { MOCK_USER_ADMIN, MOCK_USER_DEV } = await import("./mockFixtures");
      await delay(60);
      if (!password.trim()) {
        throw new ApiHttpError("Invalid username or password", 401);
      }
      const lower = username.trim().toLowerCase();
      const registered = mockRegisteredUsers.get(lower);
      if (registered) {
        if (registered.password !== password) {
          throw new ApiHttpError("Invalid username or password", 401);
        }
        mockSessionUser = { ...MOCK_USER_DEV, username: registered.username };
        return mockSessionUser;
      }
      mockSessionUser = lower === "admin" ? { ...MOCK_USER_ADMIN } : { ...MOCK_USER_DEV, username };
      return mockSessionUser;
    }
    return httpJson<AuthUser>("/api/auth/login", {
      method: "POST",
      body: JSON.stringify({ username, password }),
    });
  },

  async register(username: string, password: string): Promise<AuthUser> {
    if (import.meta.env.VITE_USE_MOCK_API !== "false") {
      const { MOCK_USER_DEV } = await import("./mockFixtures");
      await delay(80);
      const clean = username.trim();
      if (!/^[A-Za-z0-9_.-]{3,32}$/.test(clean)) {
        throw new ApiHttpError("Username must be 3-32 chars (letters, digits, '.', '-', '_').", 400);
      }
      if (password.length < 8) {
        throw new ApiHttpError("Password must be at least 8 characters.", 400);
      }
      const lower = clean.toLowerCase();
      if (lower === "admin" || lower === "alice" || mockRegisteredUsers.has(lower)) {
        throw new ApiHttpError("An account with that username already exists.", 409);
      }
      mockRegisteredUsers.set(lower, { username: clean, password });
      mockSessionUser = { ...MOCK_USER_DEV, username: clean };
      return mockSessionUser;
    }
    return httpJson<AuthUser>("/api/auth/register", {
      method: "POST",
      body: JSON.stringify({ username, password }),
    });
  },

  async logout(): Promise<void> {
    if (import.meta.env.VITE_USE_MOCK_API !== "false") {
      mockSessionUser = null;
      return;
    }
    await httpJson<void>("/api/auth/logout", { method: "POST" });
  },

  async listRepos(): Promise<RepoSummary[]> {
    if (import.meta.env.VITE_USE_MOCK_API !== "false") {
      const { MOCK_REPOS } = await import("./mockFixtures");
      await delay(25);
      return MOCK_REPOS;
    }
    return httpJson<RepoSummary[]>("/api/repos");
  },

  async listBugs(): Promise<BugSummaryDto[]> {
    if (import.meta.env.VITE_USE_MOCK_API !== "false") {
      const { MOCK_BUG_SUMMARIES } = await import("./mockFixtures");
      await delay(25);
      return MOCK_BUG_SUMMARIES;
    }
    return httpJson<BugSummaryDto[]>("/api/bugs");
  },

  async previewParse(stackTrace: string): Promise<PreviewParseResponse> {
    if (isMockModeEnabled()) {
      const scan = scanAndRedactInput(stackTrace);
      const parsed = parseJavaTraceClient(scan.redactedText);
      return {
        redactedText: scan.redactedText,
        hiddenCount: scan.hiddenCount,
        parsedTrace: {
          primaryException: parsed.primaryException ?? "UnknownException",
          primaryExceptionSimple: parsed.primaryException ?? "UnknownException",
          normalizedMessage: scan.redactedText.split(/\r?\n/)[0] ?? "",
          frames: [],
          applicationFrames: parsed.applicationFrames.map((f) => ({
            className: f.rawClass,
            simpleClassName: f.simpleClass,
            methodName: f.methodName,
            fileName: `${f.simpleClass}.java`,
            lineNumber: 0,
            applicationFrame: true,
            qualifiedMethod: f.qualifiedMethod,
          })),
          traceSignature: parsed.traceSignature ?? "",
        },
      };
    }
    return httpJson<PreviewParseResponse>("/api/preview-parse", {
      method: "POST",
      body: JSON.stringify({ stackTrace }),
    });
  },

  async search(req: SearchRequestDto): Promise<SearchResponseDto> {
    if (import.meta.env.VITE_USE_MOCK_API !== "false") {
      const { mockSearchResponse } = await import("./mockFixtures");
      await delay(90);
      const lower = req.stackTrace.toLowerCase();
      if (lower.includes("simulate-429")) {
        throw new ApiHttpError("Search rate limit reached. Try again in 30s.", 429, 30);
      }
      if (lower.includes("simulate-401")) {
        mockSessionUser = null;
        throw new ApiHttpError("Session expired. Sign in again.", 401);
      }
      if (lower.includes("simulate-offline")) {
        throw new ApiHttpError("Network unavailable (offline).", 0);
      }
      return mockSearchResponse(req);
    }
    const raw = await httpJson<Record<string, unknown>>("/api/search", {
      method: "POST",
      body: JSON.stringify(req),
    });
    return adaptLiveSearchResponse(raw);
  },

  async getBugDetail(bugRecordId: number): Promise<BugDetailDto> {
    if (import.meta.env.VITE_USE_MOCK_API !== "false") {
      const { mockBugDetail } = await import("./mockFixtures");
      await delay(50);
      return mockBugDetail(bugRecordId);
    }
    return httpJson<BugDetailDto>(`/api/bugs/${bugRecordId}`);
  },

  async streamExplanation(
    params: { stackTrace: string; bugRecordId: number; repository?: string | null },
    callbacks: {
      onProgress?: (msg: string) => void;
      onResult: (res: VerifiedExplanationResultDto) => void;
    },
    signal?: AbortSignal
  ): Promise<void> {
    if (import.meta.env.VITE_USE_MOCK_API !== "false") {
      const { mockVerifiedExplanation } = await import("./mockFixtures");
      callbacks.onProgress?.("Retrieving chunk evidence...");
      await delay(80);
      if (signal?.aborted) return;
      callbacks.onProgress?.("Generating grounded AI summary...");
      await delay(80);
      if (signal?.aborted) return;
      callbacks.onProgress?.("Verifying citations & commit URL...");
      await delay(60);
      if (signal?.aborted) return;
      callbacks.onResult(mockVerifiedExplanation(params.bugRecordId));
      return;
    }

    const headers = new Headers({
      "Content-Type": "application/json",
      Accept: "text/event-stream",
    });
    const csrf = readCsrfCookie();
    if (csrf) {
      headers.set("X-XSRF-TOKEN", csrf);
    }

    const resp = await fetch("/api/explain/stream", {
      method: "POST",
      credentials: "include",
      headers,
      body: JSON.stringify(params),
      signal,
    });

    if (resp.status === 401) {
      throw new ApiHttpError("Session expired.", 401);
    }
    if (resp.status === 429) {
      throw new ApiHttpError("LLM quota or rate limit exceeded.", 429, 60);
    }
    if (!resp.ok || !resp.body) {
      callbacks.onResult({
        verified: false,
        explanation: null,
        statusReason: `HTTP ${resp.status}`,
      });
      return;
    }

    const reader = resp.body.getReader();
    const decoder = new TextDecoder();
    let buffer = "";
    let currentEvent = "message";

    while (true) {
      const chunk = await reader.read();
      if (chunk.done) break;
      buffer += decoder.decode(chunk.value, { stream: true });
      const lines = buffer.split(/\r?\n/);
      buffer = lines.pop() ?? "";

      for (const line of lines) {
        if (line.startsWith("event:")) {
          currentEvent = line.slice(6).trim();
        } else if (line.startsWith("data:")) {
          const payloadStr = line.slice(5).trim();
          if (!payloadStr) continue;
          const data = JSON.parse(payloadStr);
          if (currentEvent === "progress" && data.message) {
            callbacks.onProgress?.(String(data.message));
          } else if (currentEvent === "result") {
            callbacks.onResult(data as VerifiedExplanationResultDto);
          }
        } else if (line.trim() === "") {
          currentEvent = "message";
        }
      }
    }
  },

  async submitFeedback(req: FeedbackRequestDto): Promise<FeedbackResponseDto> {
    if (import.meta.env.VITE_USE_MOCK_API !== "false") {
      const { mockFeedbackSubmit } = await import("./mockFixtures");
      await delay(50);
      mockFeedbackVotes++;
      if (mockFeedbackVotes > 5) {
        throw new ApiHttpError("Feedback rate limit reached. Try again shortly.", 429, 60);
      }
      return mockFeedbackSubmit(req);
    }
    return httpJson<FeedbackResponseDto>("/api/feedback", {
      method: "POST",
      body: JSON.stringify(req),
    });
  },

  async getAdminOverview(): Promise<AdminOverviewDto> {
    if (import.meta.env.VITE_USE_MOCK_API !== "false") {
      const { MOCK_ADMIN_OVERVIEW } = await import("./mockFixtures");
      await delay(50);
      if (mockSessionUser?.role !== "ADMIN") {
        throw new ApiHttpError("Admin role required.", 403);
      }
      return MOCK_ADMIN_OVERVIEW;
    }
    return httpJson<AdminOverviewDto>("/api/admin/overview");
  },

  async triggerIngest(repository: string, readOnlyToken?: string): Promise<IngestionJobSummaryDto> {
    if (import.meta.env.VITE_USE_MOCK_API !== "false") {
      const { mockQueueIngest } = await import("./mockFixtures");
      await delay(70);
      if (mockSessionUser?.role !== "ADMIN") {
        throw new ApiHttpError("Admin role required.", 403);
      }
      return mockQueueIngest(repository);
    }
    return httpJson<IngestionJobSummaryDto>("/api/ingest", {
      method: "POST",
      body: JSON.stringify({ repository, readOnlyToken: readOnlyToken || null }),
    });
  },

  async runEvaluation(repository?: string): Promise<EvaluationReportDto> {
    if (import.meta.env.VITE_USE_MOCK_API !== "false") {
      const { mockEvaluateReport } = await import("./mockFixtures");
      await delay(100);
      return mockEvaluateReport();
    }
    const qs = repository ? `?repository=${encodeURIComponent(repository)}` : "";
    return httpJson<EvaluationReportDto>(`/api/evaluate${qs}`, { method: "POST" });
  },
};
