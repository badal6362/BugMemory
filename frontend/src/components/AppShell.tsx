import * as React from "react";
import { Link, useLocation, useNavigate } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import {
  Activity,
  AlertTriangle,
  ChevronLeft,
  ChevronRight,
  Clock,
  Command,
  Cpu,
  Database,
  FolderGit2,
  GitBranch,
  History,
  LogOut,
  Menu,
  Moon,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  Sun,
  Terminal,
  WifiOff,
  X,
} from "lucide-react";
import { bugMemoryApi } from "@/api/client";
import { CommandPalette } from "@/components/CommandPalette";
import { useTheme } from "@/context/ThemeContext";
import { useSession } from "@/context/SessionContext";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";

function resolveRouteTitle(pathname: string): string {
  if (pathname === "/") return "SEARCH // DIAGNOSE";
  if (pathname.startsWith("/explorer")) return "EXPLORER // ISSUES";
  if (pathname.startsWith("/admin")) return "LAB // INGEST & SECURITY";
  if (pathname.startsWith("/history")) return "TRACE // SESSION_HISTORY";
  if (pathname.startsWith("/bug/")) return "INSPECT // ISSUE_DETAIL";
  if (pathname.startsWith("/login")) return "AUTH // SIGN_IN";
  return "WORKSPACE";
}

function BugMemoryEmblem() {
  return (
    <svg
      viewBox="0 0 24 24"
      className="h-4 w-4 text-[var(--accent-primary)]"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      aria-hidden="true"
    >
      <polygon points="12 2 21 7 21 17 12 22 3 17 3 7 12 2" />
      <circle cx="12" cy="12" r="2.2" fill="currentColor" stroke="none" />
      <path d="M12 5.5v4M12 14.5v4M5.8 8.5l3.4 2M14.8 13.5l3.4 2M18.2 8.5l-3.4 2M9.2 13.5l-3.4 2" />
    </svg>
  );
}

export function AppShell({ children }: { children: React.ReactNode }) {
  const { theme, toggleTheme } = useTheme();
  const {
    user,
    offline,
    rateLimitSecondsRemaining,
    sessionExpired,
    secondsUntilIdleTimeout,
    history,
    selectedRepo,
    setSelectedRepo,
    logout,
  } = useSession();
  const location = useLocation();
  const navigate = useNavigate();
  const [paletteOpen, setPaletteOpen] = React.useState(false);
  const [sidebarCollapsed, setSidebarCollapsed] = React.useState(false);
  const [mobileNavOpen, setMobileNavOpen] = React.useState(false);
  const [accountMenuOpen, setAccountMenuOpen] = React.useState(false);

  const reposQuery = useQuery({
    queryKey: ["repos", user?.username ?? "anon"],
    queryFn: () => bugMemoryApi.listRepos(),
    enabled: Boolean(user),
  });
  const repos = reposQuery.data ?? [];

  React.useEffect(() => {
    function onKeyDown(e: KeyboardEvent) {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        setPaletteOpen((prev) => !prev);
      }
    }
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, []);

  React.useEffect(() => {
    setMobileNavOpen(false);
    setAccountMenuOpen(false);
  }, [location.pathname]);

  const minutesLeft = Math.max(0, Math.ceil(secondsUntilIdleTimeout / 60));
  const routeTitle = resolveRouteTitle(location.pathname);
  const isAuthRoute = location.pathname === "/login" || location.pathname === "/register";

  async function handleLogout() {
    setAccountMenuOpen(false);
    await logout();
    navigate("/login");
  }

  function handleSelectRepo(fullName: string) {
    setSelectedRepo(fullName);
    if (location.pathname !== "/" && location.pathname !== "/explorer") {
      navigate("/");
    }
    setMobileNavOpen(false);
  }

  return (
    <div className="min-h-screen bg-[var(--bg-canvas)] text-[var(--text-primary)] flex flex-col">
      <div className="tech-top-accent h-[2px] w-full shrink-0" aria-hidden="true" />
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-50 focus:rounded-[3px] focus:bg-[var(--accent-primary)] focus:px-3 focus:py-1.5 focus:text-[var(--accent-primary-fg)]"
      >
        Skip to main content
      </a>

      {/* Top Instrument Bar */}
      <header className="sticky top-0 z-30 h-11 border-b border-[var(--border-subtle)] bg-[var(--bg-sidebar)] px-3 flex items-center justify-between gap-3">
        {/* Left: Sidebar toggle + Geometric Brand + Telemetry Breadcrumb */}
        <div className="flex items-center gap-2 min-w-0">
          {user && !isAuthRoute && (
            <>
              <button
                type="button"
                onClick={() => setMobileNavOpen((v) => !v)}
                aria-label="Toggle navigation drawer"
                className="inline-flex md:hidden h-7 w-7 items-center justify-center rounded-[3px] border border-[var(--border-subtle)] bg-[var(--bg-surface)] text-[var(--text-secondary)] hover:text-[var(--text-primary)] cursor-pointer"
              >
                {mobileNavOpen ? <X className="h-3.5 w-3.5" /> : <Menu className="h-3.5 w-3.5" />}
              </button>
              <button
                type="button"
                onClick={() => setSidebarCollapsed((v) => !v)}
                aria-label={sidebarCollapsed ? "Expand sidebar" : "Collapse sidebar"}
                title={sidebarCollapsed ? "Expand sidebar" : "Collapse sidebar"}
                className="hidden md:inline-flex h-7 w-7 items-center justify-center rounded-[3px] border border-[var(--border-subtle)] bg-[var(--bg-surface)] text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:border-[var(--accent-primary)]/60 cursor-pointer"
              >
                {sidebarCollapsed ? <ChevronRight className="h-3.5 w-3.5" /> : <ChevronLeft className="h-3.5 w-3.5" />}
              </button>
            </>
          )}

          <Link
            to="/"
            className="flex items-center gap-2 font-display text-sm font-bold tracking-tight text-[var(--text-primary)] no-underline shrink-0"
          >
            <span className="inline-flex h-7 w-7 items-center justify-center rounded-[3px] border border-[var(--accent-primary)]/40 bg-[var(--accent-primary)]/10">
              <BugMemoryEmblem />
            </span>
            <span>BUGMEMORY</span>
          </Link>

          <nav aria-label="Breadcrumb" className="hidden sm:flex items-center gap-1.5 font-mono text-[11px] text-[var(--text-secondary)] min-w-0">
            <span className="text-[var(--border-strong)]">/</span>
            {selectedRepo && (
              <>
                <span className="inline-flex items-center gap-1 text-[var(--accent-primary)] truncate max-w-[160px]">
                  <GitBranch className="h-3 w-3 shrink-0" aria-hidden="true" />
                  {selectedRepo}
                </span>
                <span className="text-[var(--border-strong)]">/</span>
              </>
            )}
            <span className="text-[var(--text-primary)] truncate">{routeTitle}</span>
          </nav>
        </div>

        {/* Center: Command Launcher */}
        <div className="hidden lg:flex flex-1 max-w-md justify-center">
          <button
            type="button"
            onClick={() => setPaletteOpen(true)}
            aria-label="Open command palette"
            title="Command palette (Ctrl+K)"
            className="flex w-full items-center justify-between rounded-[3px] border border-[var(--border-subtle)] bg-[var(--bg-inset)] px-2.5 py-1 text-[11.5px] text-[var(--text-secondary)] hover:border-[var(--accent-primary)]/60 hover:text-[var(--text-primary)] cursor-pointer transition-colors"
          >
            <span className="flex items-center gap-2 truncate font-mono">
              <Search className="h-3.5 w-3.5 text-[var(--accent-primary)] shrink-0" aria-hidden="true" />
              <span className="truncate">cmd:// jump to trace, explorer, or lab...</span>
            </span>
            <kbd className="rounded-[2px] border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-1.5 py-0.5 font-mono text-[10px] text-[var(--text-secondary)] shrink-0">
              Ctrl+K
            </kbd>
          </button>
        </div>

        {/* Right: Telemetry Chips, Tenant, Theme, Operator */}
        <div className="flex items-center gap-1.5 shrink-0">
          <Button
            type="button"
            variant="ghost"
            size="sm"
            onClick={() => setPaletteOpen(true)}
            aria-label="Open command palette"
            className="lg:hidden px-2"
          >
            <Command className="h-3.5 w-3.5" aria-hidden="true" />
            <span className="hidden sm:inline font-mono text-xs">Ctrl+K</span>
          </Button>

          <span
            className="hidden xl:inline-flex items-center gap-1.5 rounded-[2px] border border-[var(--status-verified-border)] bg-[var(--status-verified-bg)] px-2 py-0.5 font-mono text-[10.5px] text-[var(--status-verified-fg)]"
            title="Evidence-first verification active; zero localStorage persistence"
          >
            <span className="h-1.5 w-1.5 rounded-full bg-[var(--status-verified-fg)]" aria-hidden="true" />
            <span>GATE:STRICT</span>
          </span>

          {user && !isAuthRoute && (
            <span
              className="hidden md:inline-flex items-center rounded-[2px] border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-2 py-0.5 font-mono text-[10.5px] text-[var(--text-secondary)]"
              title="Tenant isolation active"
            >
              T#{user.tenantId}
            </span>
          )}

          <Button
            type="button"
            variant="ghost"
            size="icon"
            className="h-7 w-7 border border-[var(--border-subtle)] bg-[var(--bg-surface)]"
            onClick={toggleTheme}
            aria-label={theme === "dark" ? "Switch to light mode" : "Switch to dark mode"}
            title={theme === "dark" ? "Switch to light mode" : "Switch to dark mode"}
          >
            {theme === "dark" ? (
              <Sun className="h-3.5 w-3.5" aria-hidden="true" />
            ) : (
              <Moon className="h-3.5 w-3.5" aria-hidden="true" />
            )}
          </Button>

          {user ? (
            <div className="relative">
              <button
                type="button"
                onClick={() => setAccountMenuOpen((o) => !o)}
                aria-expanded={accountMenuOpen}
                aria-label="Account menu"
                className="flex items-center gap-2 rounded-[3px] border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-2 py-1 font-mono text-[11px] text-[var(--text-primary)] hover:border-[var(--accent-primary)]/60 cursor-pointer"
              >
                <span className="inline-flex h-4 w-4 items-center justify-center rounded-[2px] bg-[var(--accent-primary)]/15 border border-[var(--accent-primary)]/40 text-[9px] font-bold text-[var(--accent-primary)] uppercase">
                  {user.username.slice(0, 2)}
                </span>
                <span className="hidden sm:inline">{user.username}</span>
                <span className="hidden md:inline text-[10px] text-[var(--text-secondary)]">
                  {minutesLeft}m
                </span>
              </button>

              {accountMenuOpen && (
                <div
                  role="menu"
                  className="absolute right-0 mt-1.5 w-56 rounded-[3px] border border-[var(--border-strong)] bg-[var(--bg-surface)] py-1.5 shadow-xl z-40"
                >
                  <div className="border-b border-[var(--border-subtle)] px-3 py-2 text-xs">
                    <div className="font-mono font-semibold text-[var(--text-primary)]">{user.username}</div>
                    <div className="mt-0.5 flex items-center justify-between text-[var(--text-secondary)] font-mono text-[10.5px]">
                      <span>ROLE:{user.role}</span>
                      <span>TENANT:#{user.tenantId}</span>
                    </div>
                  </div>
                  <div className="px-3 py-1.5 font-mono text-[10.5px] text-[var(--text-secondary)] flex items-center gap-1.5">
                    <Clock className="h-3 w-3" aria-hidden="true" />
                    <span>TTL {minutesLeft}m remaining</span>
                  </div>
                  <div className="border-t border-[var(--border-subtle)] mt-1 pt-1 px-1.5">
                    <button
                      type="button"
                      role="menuitem"
                      onClick={() => void handleLogout()}
                      className="flex w-full items-center gap-2 rounded-[2px] px-2 py-1.5 font-mono text-[11px] text-[var(--status-danger-fg)] hover:bg-[var(--status-danger-bg)] cursor-pointer"
                    >
                      <LogOut className="h-3.5 w-3.5" aria-hidden="true" />
                      <span>Sign out</span>
                    </button>
                  </div>
                </div>
              )}
            </div>
          ) : (
            <div className="flex items-center gap-1.5">
              <Button asChild variant="outline" size="sm" className="h-7 font-mono">
                <Link to="/login">Sign in</Link>
              </Button>
              <Button asChild variant="default" size="sm" className="h-7 font-mono">
                <Link to="/register">Create account</Link>
              </Button>
            </div>
          )}
        </div>
      </header>

      {/* Main Split Workspace */}
      <div className="flex flex-1 min-h-0">
        {user && !isAuthRoute && (
          <>
            {mobileNavOpen && (
              <div
                className="fixed inset-0 z-20 bg-black/70 md:hidden"
                onClick={() => setMobileNavOpen(false)}
                aria-hidden="true"
              />
            )}

            <aside
              aria-label="Primary Sidebar"
              className={cn(
                "border-r border-[var(--border-subtle)] bg-[var(--bg-sidebar)] flex flex-col justify-between transition-all duration-150 shrink-0",
                "fixed inset-y-11 left-0 z-30 md:static",
                mobileNavOpen ? "translate-x-0" : "-translate-x-full md:translate-x-0",
                sidebarCollapsed ? "md:w-12" : "w-60"
              )}
            >
              <div className="overflow-y-auto p-2.5 space-y-5">
                {/* 01 // WORKSPACE */}
                <div>
                  {!sidebarCollapsed && (
                    <div className="px-2 pb-1.5 font-mono text-[10px] font-semibold uppercase tracking-widest text-[var(--text-muted)]">
                      01 // WORKSPACE
                    </div>
                  )}
                  <nav aria-label="Primary" className="space-y-0.5">
                    <SidebarLink
                      to="/"
                      active={location.pathname === "/"}
                      collapsed={sidebarCollapsed}
                      icon={<Terminal className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />}
                      label="Search & Diagnose"
                    />
                    <SidebarLink
                      to="/explorer"
                      active={location.pathname === "/explorer"}
                      collapsed={sidebarCollapsed}
                      icon={<Database className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />}
                      label="Bug Memory Explorer"
                    />
                    {user.role === "ADMIN" && (
                      <SidebarLink
                        to="/admin"
                        active={location.pathname === "/admin"}
                        collapsed={sidebarCollapsed}
                        icon={<SlidersHorizontal className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />}
                        label="Ingest & Security Lab"
                      />
                    )}
                    <SidebarLink
                      to="/history"
                      active={location.pathname === "/history"}
                      collapsed={sidebarCollapsed}
                      icon={<History className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />}
                      label={`History (${history.length})`}
                    />
                  </nav>
                </div>

                {/* 02 // REPOSITORIES */}
                {!sidebarCollapsed && (
                  <div>
                    <div className="px-2 pb-1.5 flex items-center justify-between font-mono text-[10px] font-semibold uppercase tracking-widest text-[var(--text-muted)]">
                      <span>02 // REPOS</span>
                      <span>[{repos.length}]</span>
                    </div>
                    <div className="space-y-0.5">
                      <button
                        type="button"
                        onClick={() => handleSelectRepo("")}
                        className={cn(
                          "flex w-full items-center justify-between rounded-[3px] px-2 py-1.5 text-xs transition-colors cursor-pointer text-left",
                          selectedRepo === ""
                            ? "bg-[var(--bg-elevated)] text-[var(--accent-primary)] font-medium border-l-2 border-[var(--accent-primary)]"
                            : "text-[var(--text-secondary)] hover:bg-[var(--bg-surface)] hover:text-[var(--text-primary)]"
                        )}
                      >
                        <span className="flex items-center gap-2 truncate font-mono text-[11px]">
                          <FolderGit2 className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                          <span className="truncate">ALL_AUTHORIZED</span>
                        </span>
                      </button>
                      {repos.map((repo) => (
                        <button
                          key={repo.id}
                          type="button"
                          onClick={() => handleSelectRepo(repo.fullName)}
                          className={cn(
                            "flex w-full items-center justify-between rounded-[3px] px-2 py-1.5 text-xs transition-colors cursor-pointer text-left",
                            selectedRepo === repo.fullName
                              ? "bg-[var(--bg-elevated)] text-[var(--accent-primary)] font-medium border-l-2 border-[var(--accent-primary)]"
                              : "text-[var(--text-secondary)] hover:bg-[var(--bg-surface)] hover:text-[var(--text-primary)]"
                          )}
                        >
                          <span className="truncate font-mono text-[11px]">{repo.fullName}</span>
                          <span className="ml-1.5 rounded-[2px] bg-[var(--bg-inset)] px-1.5 py-0.5 font-mono text-[10px] text-[var(--text-secondary)] border border-[var(--border-subtle)]">
                            {repo.bugCount}
                          </span>
                        </button>
                      ))}
                    </div>
                  </div>
                )}

                {/* 03 // SYSTEM TELEMETRY */}
                {!sidebarCollapsed && (
                  <div>
                    <div className="px-2 pb-1.5 font-mono text-[10px] font-semibold uppercase tracking-widest text-[var(--text-muted)]">
                      03 // TELEMETRY
                    </div>
                    <div className="space-y-1.5 rounded-[3px] border border-[var(--border-subtle)] bg-[var(--bg-inset)] p-2.5 font-mono text-[10.5px]">
                      <div className="flex items-center justify-between">
                        <span className="text-[var(--text-secondary)]">CITATION_GATE</span>
                        <span className="inline-flex items-center gap-1 text-[var(--status-verified-fg)]">
                          <ShieldCheck className="h-3 w-3" aria-hidden="true" />
                          ENFORCED
                        </span>
                      </div>
                      <div className="flex items-center justify-between">
                        <span className="text-[var(--text-secondary)]">RETRIEVAL</span>
                        <span className="inline-flex items-center gap-1 text-[var(--accent-primary)]">
                          <Cpu className="h-3 w-3" aria-hidden="true" />
                          RRF_HYBRID
                        </span>
                      </div>
                      <div className="flex items-center justify-between">
                        <span className="text-[var(--text-secondary)]">SANDBOX_CSP</span>
                        <span className="text-[var(--text-primary)]">&apos;self&apos;</span>
                      </div>
                    </div>
                  </div>
                )}
              </div>

              {!sidebarCollapsed && (
                <div className="border-t border-[var(--border-subtle)] px-2.5 py-2 flex items-center justify-between font-mono text-[10.5px] text-[var(--text-muted)]">
                  <span className="inline-flex items-center gap-1">
                    <Activity className="h-3 w-3 text-[var(--status-verified-fg)]" aria-hidden="true" />
                    ZERO_LOCALSTORE
                  </span>
                  <button
                    type="button"
                    onClick={() => void handleLogout()}
                    className="inline-flex items-center gap-1 text-[var(--text-secondary)] hover:text-[var(--status-danger-fg)] cursor-pointer"
                  >
                    <LogOut className="h-3 w-3" aria-hidden="true" />
                    <span>EXIT</span>
                  </button>
                </div>
              )}
            </aside>
          </>
        )}

        <div className="flex-1 min-w-0 flex flex-col">
          {(offline || rateLimitSecondsRemaining !== null || (sessionExpired && location.pathname !== "/login")) && (
            <div className="space-y-2 px-4 pt-3" aria-live="polite">
              {offline && (
                <div
                  role="alert"
                  className="flex items-center gap-2 rounded-[3px] border border-[var(--status-danger-border)] bg-[var(--status-danger-bg)] px-3.5 py-2 font-mono text-xs text-[var(--status-danger-fg)]"
                >
                  <WifiOff className="h-4 w-4 shrink-0" aria-hidden="true" />
                  <span>NET_OFFLINE: Reconnect to query bug memory or verify citations.</span>
                </div>
              )}

              {rateLimitSecondsRemaining !== null && (
                <div
                  role="alert"
                  className="flex items-center gap-2 rounded-[3px] border border-[var(--status-warn-border)] bg-[var(--status-warn-bg)] px-3.5 py-2 font-mono text-xs text-[var(--status-warn-fg)]"
                >
                  <AlertTriangle className="h-4 w-4 shrink-0" aria-hidden="true" />
                  <span>
                    RATE_LIMIT: Retry window opens in{" "}
                    <strong>{rateLimitSecondsRemaining}s</strong>.
                  </span>
                </div>
              )}

              {sessionExpired && location.pathname !== "/login" && (
                <div
                  role="alert"
                  className="flex flex-wrap items-center justify-between gap-2 rounded-[3px] border border-[var(--status-warn-border)] bg-[var(--status-warn-bg)] px-3.5 py-2 text-xs text-[var(--status-warn-fg)]"
                >
                  <span>Your session expired. Sign back in without losing your current draft.</span>
                  <Button asChild size="sm" variant="outline">
                    <Link to="/login">Re-authenticate</Link>
                  </Button>
                </div>
              )}
            </div>
          )}

          <main id="main-content" className="flex-1 min-w-0 px-4 py-4 md:px-5 md:py-4">
            {children}
          </main>
        </div>
      </div>

      <CommandPalette open={paletteOpen} onClose={() => setPaletteOpen(false)} />
    </div>
  );
}

function SidebarLink({
  to,
  active,
  collapsed,
  icon,
  label,
}: {
  to: string;
  active: boolean;
  collapsed: boolean;
  icon: React.ReactNode;
  label: string;
}) {
  return (
    <Link
      to={to}
      title={collapsed ? label : undefined}
      className={cn(
        "flex items-center gap-2.5 rounded-[3px] px-2.5 py-1.5 text-xs font-medium no-underline transition-colors border-l-2",
        collapsed && "justify-center px-1.5",
        active
          ? "border-[var(--accent-primary)] bg-[var(--bg-elevated)] text-[var(--text-primary)]"
          : "border-transparent text-[var(--text-secondary)] hover:bg-[var(--bg-surface)] hover:text-[var(--text-primary)]"
      )}
    >
      <span className={cn(active && "text-[var(--accent-primary)]")}>{icon}</span>
      {!collapsed && <span className="truncate">{label}</span>}
    </Link>
  );
}
