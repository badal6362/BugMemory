import { Navigate, Route, Routes } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ThemeProvider } from "@/context/ThemeContext";
import { SessionProvider, useSession } from "@/context/SessionContext";
import { AppShell } from "@/components/AppShell";
import { SearchPage } from "@/pages/SearchPage";
import { ExplorerPage } from "@/pages/ExplorerPage";
import { BugDetailPage } from "@/pages/BugDetailPage";
import { AdminPage } from "@/pages/AdminPage";
import { HistoryPage } from "@/pages/HistoryPage";
import { LoginPage } from "@/pages/LoginPage";

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: false,
      refetchOnWindowFocus: false,
    },
  },
});

function AdminRouteGuard({ children }: { children: React.ReactNode }) {
  const { user, loadingUser } = useSession();
  if (loadingUser) {
    return <div className="p-6 text-sm text-[var(--text-secondary)]">Checking authorization...</div>;
  }
  if (!user || user.role !== "ADMIN") {
    return (
      <div
        role="alert"
        className="rounded-xl border border-[var(--status-danger-border)] bg-[var(--status-danger-bg)] p-6 text-sm text-[var(--status-danger-fg)]"
      >
        Administrator privileges (`ROLE_ADMIN`) are required to access the operations console.
      </div>
    );
  }
  return <>{children}</>;
}

export function AppRoutes() {
  return (
    <AppShell>
      <Routes>
        <Route path="/" element={<SearchPage />} />
        <Route path="/explorer" element={<ExplorerPage />} />
        <Route path="/bug/:id" element={<BugDetailPage />} />
        <Route path="/history" element={<HistoryPage />} />
        <Route path="/login" element={<LoginPage initialMode="login" />} />
        <Route path="/register" element={<LoginPage initialMode="register" />} />
        <Route
          path="/admin"
          element={
            <AdminRouteGuard>
              <AdminPage />
            </AdminRouteGuard>
          }
        />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </AppShell>
  );
}

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <ThemeProvider>
        <SessionProvider>
          <AppRoutes />
        </SessionProvider>
      </ThemeProvider>
    </QueryClientProvider>
  );
}

export default App;
