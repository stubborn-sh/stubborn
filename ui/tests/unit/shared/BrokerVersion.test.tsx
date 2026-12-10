import { render, screen, waitFor } from "@testing-library/react";
import { describe, it, expect, beforeAll, afterAll, afterEach } from "vitest";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { setupServer } from "msw/node";
import { http, HttpResponse } from "msw";
import { Layout } from "@/shared/components";
import { SettingsPage } from "@/features/settings";

/**
 * The version in the sidebar footer and on the Settings page comes from the running
 * broker (GET /api/v1/broker/info), not from a string baked into the UI.
 */

let version: string | null = "1.2.3";

const server = setupServer(
  http.get("/api/v1/broker/info", () =>
    HttpResponse.json({
      edition: "community",
      proEnabled: false,
      activeFeatures: ["applications"],
      version,
    }),
  ),
);

beforeAll(() => {
  server.listen({ onUnhandledRequest: "bypass" });
});
afterEach(() => {
  server.resetHandlers();
  version = "1.2.3";
});
afterAll(() => {
  server.close();
});

function renderAt(path: string) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route element={<Layout />}>
            <Route path="dashboard" element={<div>Dashboard Content</div>} />
            <Route path="settings" element={<SettingsPage />} />
          </Route>
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("Broker version", () => {
  it("should show the running broker's version in the sidebar footer", async () => {
    // arrange & act
    renderAt("/dashboard");

    // assert
    expect(await screen.findByText("v1.2.3")).toBeInTheDocument();
    expect(screen.queryByText(/0\.1\.0-SNAPSHOT/)).not.toBeInTheDocument();
  });

  it("should show the running broker's version on the Settings page", async () => {
    // arrange & act
    renderAt("/settings");

    // assert
    expect(await screen.findByText("1.2.3")).toBeInTheDocument();
    expect(screen.queryByText(/0\.1\.0-SNAPSHOT/)).not.toBeInTheDocument();
  });

  it("should not invent a version when the broker doesn't report one", async () => {
    // arrange
    version = null;

    // act
    renderAt("/settings");

    // assert
    expect(await screen.findByText("unknown")).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.queryByText(/^v\d/)).not.toBeInTheDocument();
    });
    expect(screen.queryByText(/0\.1\.0-SNAPSHOT/)).not.toBeInTheDocument();
  });
});
