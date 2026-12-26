import type { RepoSummary } from "@/api/types";

interface RepositorySelectorProps {
  id?: string;
  repos: RepoSummary[];
  value: string;
  onChange: (value: string) => void;
  loading?: boolean;
}

export function RepositorySelector({
  id = "repo-selector",
  repos,
  value,
  onChange,
  loading = false,
}: RepositorySelectorProps) {
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="text-xs font-medium text-[var(--text-secondary)]">
        Repository scope
      </label>
      <select
        id={id}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        disabled={loading}
        aria-label="Repository scope"
        className="h-9 rounded-md border border-[var(--border-strong)] bg-[var(--bg-inset)] px-3 text-sm text-[var(--text-primary)]"
      >
        <option value="">All authorized repositories</option>
        {repos.map((repo) => (
          <option key={repo.id} value={repo.fullName}>
            {repo.fullName} ({repo.bugCount} bugs)
          </option>
        ))}
      </select>
    </div>
  );
}
