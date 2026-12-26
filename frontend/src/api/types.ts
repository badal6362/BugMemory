export type ThemeMode = "dark" | "light";

export type RetrievalMode =
  | "SIGNATURE_ONLY"
  | "KEYWORD_ONLY"
  | "VECTOR_ONLY"
  | "HYBRID";

export interface AuthUser {
  username: string;
  tenantId: number;
  role: "USER" | "ADMIN";
  sessionExpiresInSeconds: number;
}

export interface BugSummaryDto {
  bugRecordId: number;
  repositoryFullName: string;
  githubNumber: number;
  titleRedacted: string;
  exceptionType: string;
  traceSignature: string;
  commitSha: string | null;
}

export interface RepoSummary {
  id: number;
  fullName: string;
  lastSyncedAt: string | null;
  bugCount: number;
}

export interface StackFrameDto {
  className: string;
  simpleClassName: string;
  methodName: string;
  fileName: string | null;
  lineNumber: number | null;
  applicationFrame: boolean;
  qualifiedMethod: string;
}

export interface ParsedStackTraceDto {
  primaryException: string;
  primaryExceptionSimple: string;
  normalizedMessage: string;
  frames: StackFrameDto[];
  applicationFrames: StackFrameDto[];
  traceSignature: string;
}

export interface PreviewParseResponse {
  redactedText: string;
  hiddenCount: number;
  parsedTrace: ParsedStackTraceDto;
}

export interface MatchedSignalsDto {
  signatureRank: number | null;
  keywordRank: number | null;
  vectorRank: number | null;
  signatureStrength: number; // 0..100
  keywordStrength: number;   // 0..100
  vectorStrength: number;    // 0..100
  rrfScore: number;
  feedbackBoost: number;
  exactSignatureMatch: boolean;
}

export interface StaleFixInfoDto {
  stale: boolean;
  newerFixCount: number;
  overlappingFiles: string[];
  warningMessage: string;
}

export interface RetrievedChunkDto {
  chunkId: number;
  chunkType: "BUG_REPORT" | "FIX_DIFF" | "COMMIT_MSG";
  contentRedacted: string;
}

export interface BugMatchDto {
  bugRecordId: number;
  repoId: number;
  repositoryFullName: string;
  githubNumber: number;
  titleRedacted: string;
  exceptionType: string;
  traceSignature: string;
  fixedAt: string;
  fixStatus: "FIXED" | "STALE_FIX";
  commitSha: string;
  commitUrl: string;
  commitUrlVerified: boolean;
  commitMessageRedacted: string;
  changedFiles: string[];
  linkConfidence: number;
  linkSource: string;
  score: number;
  confidenceBand: "HIGH" | "MEDIUM" | "LOW";
  duplicateCount: number;
  duplicateBugNumbers: number[];
  matchedSignals: MatchedSignalsDto;
  staleFixInfo: StaleFixInfoDto;
  retrievedChunks: RetrievedChunkDto[];
}

export interface SearchRequestDto {
  stackTrace: string;
  repository?: string | null;
}

export interface SearchResponseDto {
  parsedTrace: ParsedStackTraceDto;
  matches: BugMatchDto[];
  collapsedDuplicates: number;
  weakMatch: boolean;
  confidenceThreshold: number;
  statusMessage: string;
}

export interface BugDetailDto {
  bugRecordId: number;
  repoId: number;
  repositoryFullName: string;
  githubNumber: number;
  titleRedacted: string;
  bodyRedacted: string;
  exceptionType: string;
  traceSignature: string;
  historicalFrames: StackFrameDto[];
  fixedAt: string;
  commitSha: string;
  commitUrl: string;
  commitUrlVerified: boolean;
  commitMessageRedacted: string;
  linkConfidence: number;
  linkSource: string;
  changedFiles: string[];
  diffRedacted: string;
  staleFixInfo: StaleFixInfoDto;
  retrievedChunks: RetrievedChunkDto[];
}

export interface ExplanationPayloadDto {
  summary: string;
  rootCause: string;
  fixApplied: string;
  citedChunkIds: number[];
  commitUrl: string;
  commitUrlVerified: boolean;
}

export interface VerifiedExplanationResultDto {
  verified: boolean;
  explanation: ExplanationPayloadDto | null;
  statusReason: string;
}

export interface FeedbackRequestDto {
  bugRecordId: number;
  helpful: boolean;
  reason?: string;
  stackTrace?: string;
}

export interface FeedbackResponseDto {
  bugRecordId: number;
  helpful: boolean;
  recorded: boolean;
  message: string;
}

export interface IngestionJobSummaryDto {
  jobId: number;
  repoFullName: string;
  status: "QUEUED" | "IN_PROGRESS" | "COMPLETED" | "FAILED";
  recordsProcessed: number;
  cursorUpdatedAt: string | null;
  errorRedacted: string | null;
}

export interface LinkConfidenceStatDto {
  source: string;
  count: number;
  avgConfidence: number;
}

export interface AuditLogEntryDto {
  id: number;
  createdAt: string;
  actorUsername: string;
  action: string;
  targetType: string;
  targetId: string;
  outcome: string;
}

export interface ModeMetricsDto {
  mode: RetrievalMode;
  totalQueries: number;
  top1Hits: number;
  top3Hits: number;
  top1Accuracy: number;
  top3Accuracy: number;
  selfLeakCount: number;
}

export interface EvaluationReportDto {
  datasetSize: number;
  metrics: ModeMetricsDto[];
}

export interface ObservabilitySnapshotDto {
  searchCount: number;
  weakMatchCount: number;
  searchMeanMs: number;
  llmCalls: number;
  promptTokens: number;
  completionTokens: number;
  estimatedCostUsd: number;
  verifierPassed: number;
  verifierRejected: number;
  verifierPassRate: number;
}

export interface AdminOverviewDto {
  jobs: IngestionJobSummaryDto[];
  rateLimit: {
    requestsRemaining: number;
    requestsLimit: number;
    llmTokensUsedToday: number;
    llmDailyTokenQuota: number;
  };
  linkConfidenceStats: LinkConfidenceStatDto[];
  auditLogs: AuditLogEntryDto[];
  latestEvaluation: EvaluationReportDto;
  observability?: ObservabilitySnapshotDto;
}

export class ApiHttpError extends Error {
  public readonly status: number;
  public readonly retryAfterSeconds?: number;

  constructor(message: string, status: number, retryAfterSeconds?: number) {
    super(message);
    this.name = "ApiHttpError";
    this.status = status;
    this.retryAfterSeconds = retryAfterSeconds;
  }
}

export interface InMemorySearchHistoryEntry {
  id: string;
  createdAt: string;
  repository: string | null;
  traceSignature: string;
  exceptionType: string;
  matchCount: number;
  weakMatch: boolean;
  redactedTraceSnippet: string;
}
