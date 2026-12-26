import * as React from "react";
import { useNavigate } from "react-router-dom";
import {
  CheckCircle2,
  Cpu,
  Eye,
  EyeOff,
  Lock,
  ShieldCheck,
  Terminal,
  UserPlus,
} from "lucide-react";
import { bugMemoryApi, isMockModeEnabled } from "@/api/client";
import { useSession } from "@/context/SessionContext";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";

type AuthMode = "login" | "register";

function computePasswordStrength(password: string): { score: number; label: string } {
  if (!password) return { score: 0, label: "EMPTY" };
  let score = 0;
  if (password.length >= 8) score++;
  if (password.length >= 12) score++;
  if (/[A-Z]/.test(password) && /[a-z]/.test(password)) score++;
  if (/[0-9]/.test(password) && /[^A-Za-z0-9]/.test(password)) score++;
  const labels = ["WEAK", "FAIR", "GOOD", "STRONG", "HARDENED"];
  return { score, label: labels[score] ?? "WEAK" };
}

export function LoginPage({ initialMode = "login" }: { initialMode?: AuthMode }) {
  const [mode, setMode] = React.useState<AuthMode>(initialMode);
  const [username, setUsername] = React.useState("");
  const [password, setPassword] = React.useState("");
  const [confirmPassword, setConfirmPassword] = React.useState("");
  const [showPassword, setShowPassword] = React.useState(false);
  const [error, setError] = React.useState<string | null>(null);
  const [submitting, setSubmitting] = React.useState(false);
  const { refreshSession, sessionExpired } = useSession();
  const navigate = useNavigate();

  React.useEffect(() => {
    setMode(initialMode);
    setError(null);
  }, [initialMode]);

  function switchMode(next: AuthMode) {
    setMode(next);
    setError(null);
    setPassword("");
    setConfirmPassword("");
    navigate(next === "register" ? "/register" : "/login", { replace: true });
  }

  const strength = React.useMemo(() => computePasswordStrength(password), [password]);
  const usernameValid = /^[A-Za-z0-9_.-]{3,32}$/.test(username.trim());

  async function onSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);

    if (mode === "register") {
      if (!usernameValid) {
        setError("Username must be 3-32 characters (letters, numbers, '.', '-', '_').");
        return;
      }
      if (password.length < 8) {
        setError("Password must be at least 8 characters.");
        return;
      }
      if (password !== confirmPassword) {
        setError("Passwords do not match.");
        return;
      }
    }

    setSubmitting(true);
    try {
      if (mode === "register") {
        await bugMemoryApi.register(username.trim(), password);
      } else {
        await bugMemoryApi.login(username.trim(), password);
      }
      await refreshSession();
      navigate("/");
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : mode === "register"
            ? "Account creation failed"
            : "Authentication failed"
      );
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="mx-auto max-w-5xl py-6 md:py-10">
      <div className="grid overflow-hidden rounded-[3px] border border-[var(--border-strong)] bg-[var(--bg-surface)] lg:grid-cols-[1.05fr_1fr]">
        {/* Left High-Tech Telemetry & Architecture Panel */}
        <section
          aria-label="Platform capabilities"
          className="tech-grid-surface flex flex-col justify-between border-b border-[var(--border-subtle)] bg-[var(--bg-sidebar)] p-6 lg:border-b-0 lg:border-r"
        >
          <div className="space-y-5">
            <div className="inline-flex items-center gap-2 rounded-[2px] border border-[var(--accent-primary)]/40 bg-[var(--accent-primary)]/10 px-2.5 py-1 font-mono text-[10.5px] font-semibold tracking-widest text-[var(--accent-primary)]">
              <Cpu className="h-3.5 w-3.5" aria-hidden="true" />
              <span>DETERMINISTIC BUG INTELLIGENCE</span>
            </div>

            <div className="space-y-2">
              <h2 className="font-display text-2xl font-bold tracking-tight text-[var(--text-primary)]">
                Trace memory built for production engineering teams.
              </h2>
              <p className="text-xs leading-relaxed text-[var(--text-secondary)]">
                Match incoming Java exceptions against verified historical fix commits using signature hashing, full-text rank fusion, and zero-hallucination citation gates.
              </p>
            </div>

            <div className="space-y-2.5 pt-2 font-mono text-[11px]">
              {[
                {
                  id: "01",
                  title: "RRF_HYBRID_RETRIEVAL",
                  desc: "Canonical stack signature + BM25 + semantic embeddings",
                },
                {
                  id: "02",
                  title: "CLIENT_SECRET_SCRUB",
                  desc: "Masks tokens, JWTs, emails & IPs before server persistence",
                },
                {
                  id: "03",
                  title: "CITATION_VERIFIER_GATE",
                  desc: "Suppresses unverified SHAs & hallucinated root-cause claims",
                },
                {
                  id: "04",
                  title: "TENANT_ISOLATION",
                  desc: "HttpOnly session cookies + PostgreSQL row-level isolation",
                },
              ].map((item) => (
                <div
                  key={item.id}
                  className="flex items-start gap-2.5 rounded-[2px] border border-[var(--border-subtle)] bg-[var(--bg-inset)]/80 px-3 py-2"
                >
                  <span className="text-[var(--accent-primary)] font-semibold">{item.id}</span>
                  <div className="min-w-0">
                    <div className="font-semibold text-[var(--text-primary)]">{item.title}</div>
                    <div className="font-sans text-[11px] text-[var(--text-secondary)]">
                      {item.desc}
                    </div>
                  </div>
                </div>
              ))}
            </div>
          </div>

          <div className="mt-6 flex flex-wrap items-center justify-between gap-2 border-t border-[var(--border-subtle)] pt-3 font-mono text-[10.5px] text-[var(--text-secondary)]">
            <span className="inline-flex items-center gap-1.5 text-[var(--status-verified-fg)]">
              <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
              <span>ZERO_LOCALSTORAGE</span>
            </span>
            <span>CSP &apos;self&apos; &middot; BCRYPT &middot; RLS</span>
          </div>
        </section>

        {/* Right Authentication & Registration Terminal */}
        <section aria-label="Authentication form" className="p-6 flex flex-col justify-between">
          <div className="space-y-5">
            {/* Mode Switcher Tabs */}
            <div
              role="tablist"
              aria-label="Authentication mode"
              className="grid grid-cols-2 rounded-[3px] border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-1 font-mono text-xs"
            >
              <button
                type="button"
                role="tab"
                aria-selected={mode === "login"}
                onClick={() => switchMode("login")}
                className={cn(
                  "flex items-center justify-center gap-1.5 rounded-[2px] py-1.5 font-medium transition-colors cursor-pointer",
                  mode === "login"
                    ? "bg-[var(--bg-elevated)] text-[var(--accent-primary)] border border-[var(--accent-primary)]/40"
                    : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
                )}
              >
                <Terminal className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Sign In</span>
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={mode === "register"}
                onClick={() => switchMode("register")}
                className={cn(
                  "flex items-center justify-center gap-1.5 rounded-[2px] py-1.5 font-medium transition-colors cursor-pointer",
                  mode === "register"
                    ? "bg-[var(--bg-elevated)] text-[var(--accent-primary)] border border-[var(--accent-primary)]/40"
                    : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
                )}
              >
                <UserPlus className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Create Account</span>
              </button>
            </div>

            <div>
              <div className="flex items-center justify-between gap-2">
                <h1 className="font-display text-xl font-bold tracking-tight text-[var(--text-primary)]">
                  {mode === "register" ? "Create Developer Account" : "Sign in to BugMemory"}
                </h1>
                <span className="inline-flex items-center gap-1 rounded-[2px] border border-[var(--status-verified-border)] bg-[var(--status-verified-bg)] px-1.5 py-0.5 font-mono text-[10px] text-[var(--status-verified-fg)]">
                  <ShieldCheck className="h-3 w-3" aria-hidden="true" />
                  TLS/SESSION
                </span>
              </div>
              <p className="mt-1 font-mono text-[11px] text-[var(--text-secondary)]">
                {mode === "register"
                  ? "PROVISION // Assigns ROLE_USER under Tenant #1 with read-only repo access."
                  : "AUTH_GATE // Authenticate with your developer or admin credentials."}
              </p>
            </div>

            {sessionExpired && !error && mode === "login" && (
              <div
                role="status"
                className="rounded-[3px] border border-[var(--status-warn-border)] bg-[var(--status-warn-bg)] p-2.5 font-mono text-xs text-[var(--status-warn-fg)]"
              >
                SESSION_EXPIRED: Sign back in to resume without losing your active trace draft.
              </div>
            )}

            {error && (
              <div
                role="alert"
                className="rounded-[3px] border border-[var(--status-danger-border)] bg-[var(--status-danger-bg)] p-2.5 font-mono text-xs text-[var(--status-danger-fg)]"
              >
                {error}
              </div>
            )}

            <form onSubmit={(e) => void onSubmit(e)} className="space-y-3.5">
              <div className="space-y-1">
                <div className="flex items-center justify-between">
                  <label
                    htmlFor="username"
                    className="block font-mono text-[11px] uppercase tracking-wider text-[var(--text-secondary)]"
                  >
                    Username
                  </label>
                  {mode === "register" && username.trim().length > 0 && (
                    <span
                      className={cn(
                        "font-mono text-[10px]",
                        usernameValid ? "text-[var(--status-verified-fg)]" : "text-[var(--status-warn-fg)]"
                      )}
                    >
                      {usernameValid ? "FORMAT_OK" : "3-32 CHARS (A-Z 0-9 . - _)"}
                    </span>
                  )}
                </div>
                <input
                  id="username"
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  required
                  autoComplete="username"
                  placeholder={mode === "register" ? "e.g. dev.engineer" : "e.g. alice or admin"}
                  className="w-full rounded-[3px] border border-[var(--border-strong)] bg-[var(--bg-inset)] px-3 py-2 font-mono text-xs text-[var(--text-primary)] placeholder:text-[var(--text-muted)]"
                />
              </div>

              <div className="space-y-1">
                <label
                  htmlFor="password"
                  className="block font-mono text-[11px] uppercase tracking-wider text-[var(--text-secondary)]"
                >
                  Password
                </label>
                <div className="relative">
                  <input
                    id="password"
                    type={showPassword ? "text" : "password"}
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    required
                    minLength={mode === "register" ? 8 : undefined}
                    autoComplete={mode === "register" ? "new-password" : "current-password"}
                    placeholder={mode === "register" ? "Minimum 8 characters" : "Enter password"}
                    className="w-full rounded-[3px] border border-[var(--border-strong)] bg-[var(--bg-inset)] py-2 pl-3 pr-9 font-mono text-xs text-[var(--text-primary)] placeholder:text-[var(--text-muted)]"
                  />
                  <button
                    type="button"
                    onClick={() => setShowPassword((v) => !v)}
                    aria-label={showPassword ? "Hide password" : "Show password"}
                    className="absolute right-2 top-1/2 -translate-y-1/2 p-1 text-[var(--text-secondary)] hover:text-[var(--text-primary)] cursor-pointer"
                  >
                    {showPassword ? <EyeOff className="h-3.5 w-3.5" /> : <Eye className="h-3.5 w-3.5" />}
                  </button>
                </div>

                {mode === "register" && (
                  <div className="pt-1 space-y-1">
                    <div className="grid grid-cols-4 gap-1">
                      {[1, 2, 3, 4].map((step) => (
                        <span
                          key={step}
                          className={cn(
                            "h-1 rounded-[1px]",
                            strength.score >= step
                              ? strength.score >= 3
                                ? "bg-[var(--status-verified-fg)]"
                                : "bg-[var(--status-warn-fg)]"
                              : "bg-[var(--border-subtle)]"
                          )}
                        />
                      ))}
                    </div>
                    <div className="flex justify-between font-mono text-[10px] text-[var(--text-secondary)]">
                      <span>PASSWORD_STRENGTH</span>
                      <span>{strength.label}</span>
                    </div>
                  </div>
                )}
              </div>

              {mode === "register" && (
                <div className="space-y-1">
                  <label
                    htmlFor="confirm-password"
                    className="block font-mono text-[11px] uppercase tracking-wider text-[var(--text-secondary)]"
                  >
                    Confirm Password
                  </label>
                  <input
                    id="confirm-password"
                    type={showPassword ? "text" : "password"}
                    value={confirmPassword}
                    onChange={(e) => setConfirmPassword(e.target.value)}
                    required
                    autoComplete="new-password"
                    placeholder="Re-enter password"
                    className="w-full rounded-[3px] border border-[var(--border-strong)] bg-[var(--bg-inset)] px-3 py-2 font-mono text-xs text-[var(--text-primary)] placeholder:text-[var(--text-muted)]"
                  />
                </div>
              )}

              <Button type="submit" disabled={submitting} className="w-full font-mono uppercase tracking-wider">
                <Lock className="h-3.5 w-3.5" aria-hidden="true" />
                <span>
                  {submitting
                    ? mode === "register"
                      ? "PROVISIONING..."
                      : "AUTHENTICATING..."
                    : mode === "register"
                      ? "Create Account & Sign In"
                      : "Sign In"}
                </span>
              </Button>
            </form>
          </div>

          <div className="mt-5 border-t border-[var(--border-subtle)] pt-3 space-y-2">
            {mode === "login" ? (
              <p className="text-center font-mono text-[11px] text-[var(--text-secondary)]">
                New engineer?{" "}
                <button
                  type="button"
                  onClick={() => switchMode("register")}
                  className="text-[var(--accent-primary)] hover:underline cursor-pointer"
                >
                  Create an account
                </button>
              </p>
            ) : (
              <p className="text-center font-mono text-[11px] text-[var(--text-secondary)]">
                Already have an account?{" "}
                <button
                  type="button"
                  onClick={() => switchMode("login")}
                  className="text-[var(--accent-primary)] hover:underline cursor-pointer"
                >
                  Sign in instead
                </button>
              </p>
            )}

            {isMockModeEnabled() && mode === "login" && (
              <p className="text-center font-mono text-[10.5px] text-[var(--text-muted)]">
                Mock mode: enter any password for <code>admin</code> (Admin) or <code>alice</code> (Developer).
              </p>
            )}
          </div>
        </section>
      </div>
    </div>
  );
}
