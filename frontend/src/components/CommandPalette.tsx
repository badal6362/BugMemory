import * as React from "react";
import { useNavigate } from "react-router-dom";
import { Command, Database, History, Moon, Search, SlidersHorizontal, Sun, X } from "lucide-react";
import { useTheme } from "@/context/ThemeContext";
import { useSession } from "@/context/SessionContext";

interface CommandItem {
  id: string;
  label: string;
  hint: string;
  icon: React.ReactNode;
  action: () => void;
}

export function CommandPalette({
  open,
  onClose,
}: {
  open: boolean;
  onClose: () => void;
}) {
  const [query, setQuery] = React.useState("");
  const inputRef = React.useRef<HTMLInputElement>(null);
  const navigate = useNavigate();
  const { theme, toggleTheme } = useTheme();
  const { user, setActiveTrace } = useSession();

  React.useEffect(() => {
    if (open) {
      setQuery("");
      window.setTimeout(() => inputRef.current?.focus(), 0);
    }
  }, [open]);

  React.useEffect(() => {
    if (!open) return;
    function onKeyDown(e: KeyboardEvent) {
      if (e.key === "Escape") {
        e.preventDefault();
        onClose();
      }
    }
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, onClose]);

  const items: CommandItem[] = React.useMemo(() => {
    const list: CommandItem[] = [
      {
        id: "focus-search",
        label: "Go to Search & focus trace editor",
        hint: "/",
        icon: <Search className="h-4 w-4" aria-hidden="true" />,
        action: () => {
          navigate("/");
          onClose();
          window.setTimeout(() => {
            document.getElementById("stack-trace-input")?.focus();
          }, 50);
        },
      },
      {
        id: "clear-trace",
        label: "Clear current stack trace",
        hint: "Memory safe",
        icon: <X className="h-4 w-4" aria-hidden="true" />,
        action: () => {
          setActiveTrace("");
          navigate("/");
          onClose();
        },
      },
      {
        id: "toggle-theme",
        label: theme === "dark" ? "Switch to light mode" : "Switch to dark mode",
        hint: "Theme",
        icon:
          theme === "dark" ? (
            <Sun className="h-4 w-4" aria-hidden="true" />
          ) : (
            <Moon className="h-4 w-4" aria-hidden="true" />
          ),
        action: () => {
          toggleTheme();
          onClose();
        },
      },
      {
        id: "explorer",
        label: "Open Bug Memory Explorer",
        hint: "/explorer",
        icon: <Database className="h-4 w-4" aria-hidden="true" />,
        action: () => {
          navigate("/explorer");
          onClose();
        },
      },
      {
        id: "history",
        label: "Open opt-in session history",
        hint: "/history",
        icon: <History className="h-4 w-4" aria-hidden="true" />,
        action: () => {
          navigate("/history");
          onClose();
        },
      },
    ];

    if (user?.role === "ADMIN") {
      list.push({
        id: "admin",
        label: "Open Admin & Evaluation dashboard",
        hint: "/admin",
        icon: <SlidersHorizontal className="h-4 w-4" aria-hidden="true" />,
        action: () => {
          navigate("/admin");
          onClose();
        },
      });
    }
    return list;
  }, [navigate, onClose, setActiveTrace, theme, toggleTheme, user?.role]);

  if (!open) {
    return null;
  }

  const filtered = items.filter((item) =>
    item.label.toLowerCase().includes(query.trim().toLowerCase())
  );

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Command palette"
      data-testid="command-palette-dialog"
      className="fixed inset-0 z-50 flex items-start justify-center bg-black/60 px-4 pt-24"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div className="w-full max-w-lg overflow-hidden rounded-xl border border-[var(--border-strong)] bg-[var(--bg-surface)] shadow-2xl">
        <div className="flex items-center gap-2 border-b border-[var(--border-subtle)] px-3.5 py-2.5">
          <Command className="h-4 w-4 text-[var(--accent-primary)]" aria-hidden="true" />
          <input
            ref={inputRef}
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Type a command or destination..."
            aria-label="Filter commands"
            className="w-full bg-transparent text-sm text-[var(--text-primary)] placeholder:text-[var(--text-secondary)] focus:outline-none"
          />
          <button
            type="button"
            onClick={onClose}
            aria-label="Close command palette"
            className="rounded p-1 text-[var(--text-secondary)] hover:bg-[var(--bg-elevated)] cursor-pointer"
          >
            <X className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>

        <ul className="max-h-72 overflow-y-auto p-2" role="menu">
          {filtered.length === 0 ? (
            <li className="px-3 py-4 text-center text-xs text-[var(--text-secondary)]">
              No matching commands
            </li>
          ) : (
            filtered.map((item) => (
              <li key={item.id} role="none">
                <button
                  type="button"
                  role="menuitem"
                  onClick={item.action}
                  className="flex w-full items-center justify-between rounded-lg px-3 py-2 text-left text-sm text-[var(--text-primary)] hover:bg-[var(--bg-elevated)] cursor-pointer"
                >
                  <span className="flex items-center gap-2.5">
                    {item.icon}
                    <span>{item.label}</span>
                  </span>
                  <kbd className="rounded border border-[var(--border-subtle)] px-1.5 py-0.5 font-mono text-[11px] text-[var(--text-secondary)]">
                    {item.hint}
                  </kbd>
                </button>
              </li>
            ))
          )}
        </ul>
      </div>
    </div>
  );
}
