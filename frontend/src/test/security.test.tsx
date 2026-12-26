import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import {
  isSafeCommitUrl,
  parseJavaTraceClient,
  redactDisplaySecrets,
  scanAndRedactInput,
} from "@/lib/security";
import { SafeText } from "@/components/SafeText";

describe("Security utilities & SafeText", () => {
  it("redacts tokens, emails, and IPs and counts hidden items accurately", () => {
    const raw =
      "Exception for alice@corp.com token=ghp_SecretToken1234567890abcdefghij12 ip=10.24.8.19 password=mysecret";
    const result = scanAndRedactInput(raw);

    expect(result.hiddenCount).toBe(4);
    expect(result.redactedText).toContain("[REDACTED_EMAIL]");
    expect(result.redactedText).toContain("[REDACTED_TOKEN]");
    expect(result.redactedText).toContain("[REDACTED_IP]");
    expect(result.redactedText).toContain("password=[REDACTED_SECRET]");
    expect(result.redactedText).not.toContain("ghp_SecretToken");
    expect(result.redactedText).not.toContain("mysecret");
  });

  it("never renders HTML tags as executable markup or leaks raw secrets in SafeText", () => {
    const xssTitle =
      "<script>alert('xss')</script><img src=x onerror=alert(1)> key AKIAIOSFODNN7EXAMPLE1";
    const { container } = render(<SafeText text={xssTitle} />);

    expect(container.querySelector("script")).toBeNull();
    expect(container.querySelector("img")).toBeNull();
    expect(screen.getByText(/<script>alert\('xss'\)<\/script>/)).toBeInTheDocument();
    expect(container.textContent).toContain("[REDACTED_KEY]");
    expect(container.textContent).not.toContain("AKIAIOSFODNN7EXAMPLE1");
    expect(redactDisplaySecrets(xssTitle)).not.toContain("AKIAIOSFODNN7EXAMPLE1");
  });

  it("enforces verified commit URL allowlist", () => {
    expect(isSafeCommitUrl("https://github.com/acme/pay/commit/a94f3c1e8b20", true)).toBe(true);
    expect(isSafeCommitUrl("https://github.com/acme/pay/commit/a94f3c1e8b20", false)).toBe(false);
    expect(isSafeCommitUrl("javascript:alert(1)", true)).toBe(false);
    expect(isSafeCommitUrl("https://evil.example/acme/pay/commit/a94f3c1e", true)).toBe(false);
  });

  it("auto-detects Java exception type and filters framework frames cleanly", () => {
    const parsed = parseJavaTraceClient(
      [
        'java.lang.NullPointerException: Cannot read "rule"',
        "\tat com.acme.checkout.PricingService.applyDiscount(PricingService.java:84)",
        "\tat org.springframework.web.servlet.FrameworkServlet.service(FrameworkServlet.java:885)",
      ].join("\n")
    );

    expect(parsed.detectedJavaTrace).toBe(true);
    expect(parsed.primaryException).toBe("NullPointerException");
    expect(parsed.applicationFrames.map((f) => f.qualifiedMethod)).toEqual([
      "PricingService.applyDiscount",
    ]);
    expect(parsed.libraryFramesCount).toBe(1);
    expect(parsed.traceSignature).toBe("NullPointerException|PricingService.applyDiscount");
  });
});
