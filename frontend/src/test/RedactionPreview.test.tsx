import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { scanAndRedactInput } from "@/lib/security";
import { RedactionPreviewPanel } from "@/components/search/RedactionPreviewPanel";

describe("RedactionPreviewPanel", () => {
  it("highlights masked tokens, emails, and IPs and shows exact hidden count", () => {
    const preview = scanAndRedactInput(
      "NullPointerException user=dev@acme.com token=ghp_1234567890abcdefghijklmnopqrstuvwx host=192.168.1.40"
    );
    render(<RedactionPreviewPanel preview={preview} />);

    expect(screen.getByTestId("redaction-count-badge")).toHaveTextContent("3 items hidden");
    const previewCode = screen.getByTestId("redaction-preview-code");
    expect(previewCode).toHaveTextContent("[REDACTED_EMAIL]");
    expect(previewCode).toHaveTextContent("[REDACTED_TOKEN]");
    expect(previewCode).toHaveTextContent("[REDACTED_IP]");
    expect(previewCode).not.toHaveTextContent("ghp_1234567890");
    expect(previewCode).not.toHaveTextContent("dev@acme.com");
  });

  it("shows 0 items hidden when trace contains no secrets and toggles preview on click", async () => {
    const preview = scanAndRedactInput("java.lang.NullPointerException\n\tat com.acme.App.run(App.java:10)");
    render(<RedactionPreviewPanel preview={preview} />);

    expect(screen.getByTestId("redaction-count-badge")).toHaveTextContent("0 items hidden");
    expect(screen.queryByTestId("redaction-preview-code")).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: /preview payload/i }));
    expect(screen.getByTestId("redaction-preview-code")).toHaveTextContent("com.acme.App.run");
  });
});
