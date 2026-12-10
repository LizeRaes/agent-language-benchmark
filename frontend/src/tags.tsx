import type { CSSProperties } from "react";

export function taskHue(id: string): number {
  return hash(id) % 360;
}

export function TaskChip({ id, title }: { id: string; title?: string }) {
  const hue = taskHue(id);
  return (
    <span className="chip task" style={{ ["--h" as string]: String(hue) } as CSSProperties} title={id}>
      {title || id}
    </span>
  );
}

export function LanguageChip({ id, label }: { id: string; label?: string }) {
  return <span className={`chip lang lang-${safe(languageBase(id))}`}>{label || shortLanguage(id)}</span>;
}

export function AgentChip({ id, label }: { id: string; label?: string }) {
  return <span className={`chip agent agent-${safe(id)}`}>{label || shortAgent(id)}</span>;
}

export function languageBase(id: string): string {
  if (!id) return "";
  const plus = id.indexOf("+");
  return plus < 0 ? id : id.slice(0, plus);
}

export function languageName(id: string): string {
  if (!id) return "";
  const plus = id.indexOf("+");
  if (plus >= 0) {
    return `${languageName(id.slice(0, plus))} + ${prettySkill(id.slice(plus + 1))}`;
  }
  if (id === "java") return "Java";
  if (id === "python") return "Python";
  if (id === "typescript") return "TypeScript";
  return id;
}

function prettySkill(id: string): string {
  return id.replace(/-/g, " ");
}

export function shortLanguage(id: string): string {
  return languageName(id);
}

export function shortAgent(id: string): string {
  if (id === "claude-code") return "Claude";
  if (id === "gemini") return "Gemini";
  if (id === "codex") return "Codex";
  if (id === "cursor") return "Cursor";
  return id;
}

export function languageClass(id: string): string {
  return `lang-${safe(id)}`;
}

export function agentClass(id: string): string {
  return `agent-${safe(id)}`;
}

export function ModelChip({ model }: { model?: string | null }) {
  if (!model) return <span className="chip model">default model</span>;
  return <span className="chip model">{model}</span>;
}

function safe(value: string): string {
  return value.toLowerCase().replace(/[^a-z0-9-]+/g, "-");
}

function hash(value: string): number {
  let h = 0;
  for (let i = 0; i < value.length; i++) {
    h = (h * 31 + value.charCodeAt(i)) | 0;
  }
  return Math.abs(h);
}
