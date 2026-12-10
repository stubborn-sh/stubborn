import { render, screen } from "@testing-library/react";
import { describe, it, expect } from "vitest";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { SettingsPage } from "../../../src/features/settings";

function renderSettings() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <SettingsPage />
    </QueryClientProvider>,
  );
}

describe("Settings", () => {
  it("should render settings heading", () => {
    renderSettings();
    expect(screen.getByText("Settings")).toBeInTheDocument();
  });

  it("should show a version label", () => {
    // the value itself comes from the broker, see BrokerVersion.test.tsx
    renderSettings();
    expect(screen.getByText("Version")).toBeInTheDocument();
  });
});
