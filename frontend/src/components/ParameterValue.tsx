const tones = ["blue", "green", "gold", "violet", "pink", "cyan"] as const;
const known: Record<string, (typeof tones)[number]> = {
  java: "blue", python: "green", typescript: "violet", codex: "cyan", "codex-cli": "cyan",
  "claude-code": "gold", "claude-code-cli": "gold", cursor: "pink", "cursor-agent-cli": "pink",
  gemini: "violet", "gemini-cli": "violet"
};

export function parameterTone(value: string) {
  const key = value.trim().toLowerCase().replace(/\s+/g, "-");
  let hash = 0;
  for (const char of key) hash = (Math.imul(hash, 31) + char.charCodeAt(0)) >>> 0;
  return known[key] ?? tones[hash % tones.length];
}

export default function ParameterValue({ label, value = label }: { label: string; value?: string }) {
  return <span className="parameter-value" data-parameter-tone={parameterTone(value || label)}>{label}</span>;
}
