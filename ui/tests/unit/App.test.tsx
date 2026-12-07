import { render, screen } from "@testing-library/react";
import { describe, it, expect, vi, beforeEach } from "vitest";
import { MemoryRouter, useLocation } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import App from "@/App";

/**
 * Routing at the top level: an authenticated user must never land on a blank page,
 * whatever URL they open (a stale bookmark, /login, a typo).
 */

const auth = vi.hoisted(() => ({ isAuthenticated: true }));

vi.mock("@/shared/auth/useAuth", () => ({
  useAuth: () => ({
    isAuthenticated: auth.isAuthenticated,
    username: auth.isAuthenticated ? "admin" : null,
    authHeader: null,
    login: vi.fn(),
    logout: vi.fn(),
  }),
}));

vi.mock("@/features/dashboard/DashboardPage", () => ({
  default: () => <div>Dashboard Content</div>,
}));

vi.mock("@/features/settings", () => ({
  SettingsPage: () => <div>Settings Content</div>,
}));

function CurrentPath() {
  return <div data-testid="current-path">{useLocation().pathname}</div>;
}

function renderAppAt(path: string) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[path]}>
        <App />
        <CurrentPath />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("App routing", () => {
  beforeEach(() => {
    auth.isAuthenticated = true;
  });

  it.each(["/login", "/does-not-exist", "/applications/unknown/deeper"])(
    "should redirect an authenticated user from %s to the dashboard",
    async (path) => {
      // arrange & act
      renderAppAt(path);

      // assert
      expect(await screen.findByText("Dashboard Content")).toBeInTheDocument();
      expect(screen.getByTestId("current-path")).toHaveTextContent("/dashboard");
    },
  );

  it("should keep rendering known routes", async () => {
    // arrange & act
    renderAppAt("/settings");

    // assert
    expect(await screen.findByText("Settings Content")).toBeInTheDocument();
    expect(screen.getByTestId("current-path")).toHaveTextContent("/settings");
  });

  it("should show the login form to an unauthenticated user on any route", () => {
    // arrange
    auth.isAuthenticated = false;

    // act
    renderAppAt("/does-not-exist");

    // assert
    expect(screen.queryByText("Dashboard Content")).not.toBeInTheDocument();
    expect(screen.getByLabelText(/password/i)).toBeInTheDocument();
  });
});
