import { redactDisplaySecrets } from "@/lib/security";

interface SafeTextProps {
  text: string | null | undefined;
  className?: string;
  as?: "span" | "p" | "div" | "code" | "pre";
}

/**
 * Renders untrusted API or repository text safely as plain text
 * (zero dangerouslySetInnerHTML) after client-side secret redaction.
 */
export function SafeText({ text, className, as = "span" }: SafeTextProps) {
  const safe = redactDisplaySecrets(text ?? "");
  const Tag = as;
  return <Tag className={className}>{safe}</Tag>;
}
