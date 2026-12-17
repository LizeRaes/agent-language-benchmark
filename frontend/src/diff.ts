export type DiffLine = {
  kind: "ctx" | "add" | "del";
  text: string;
  oldNo: number | null;
  newNo: number | null;
};

export type DiffHunk = {
  header: string;
  lines: DiffLine[];
};

export type DiffFile = {
  path: string;
  added: number;
  removed: number;
  binary: boolean;
  hunks: DiffHunk[];
};

export function isNoisePath(path: string): boolean {
  const normalized = path.replaceAll("\\", "/");
  return /(?:^|\/)(target|node_modules|dist|build|__pycache__|\.venv|surefire-reports|\.maven-cache|\.m2|\.gradle|\.npm|\.pytest_cache|\.ruff_cache)(?:\/|$)/.test(normalized)
      || /\.(class|pyc|jar|wasm)$/.test(normalized);
}

export function parseUnifiedDiff(raw: string): { files: DiffFile[]; hidden: number } {
  if (!raw.trim()) return { files: [], hidden: 0 };
  const chunks = raw.split(/(?=^diff --git )/m).filter((chunk) => chunk.trim());
  const files: DiffFile[] = [];
  let hidden = 0;
  for (const chunk of chunks) {
    const path = filePath(chunk);
    if (!path) continue;
    if (isNoisePath(path)) {
      hidden += 1;
      continue;
    }
    files.push(parseFile(chunk, path));
  }
  return { files, hidden };
}

export function pathParts(path: string): { dir: string; name: string } {
  const slash = path.lastIndexOf("/");
  if (slash < 0) return { dir: "", name: path };
  return { dir: path.slice(0, slash + 1), name: path.slice(slash + 1) };
}

function filePath(chunk: string): string {
  const git = chunk.match(/^diff --git a\/(.+?) b\/(.+)$/m);
  const plus = chunk.match(/^\+\+\+ (?:b\/)?(.+)$/m);
  const minus = chunk.match(/^--- (?:a\/)?(.+)$/m);
  let path = git?.[2] || "";
  if (plus && plus[1] !== "/dev/null") path = plus[1];
  else if (minus && minus[1] !== "/dev/null") path = minus[1];
  return path;
}

function parseFile(chunk: string, path: string): DiffFile {
  const binary = /Binary files /.test(chunk);
  const hunks: DiffHunk[] = [];
  let added = 0;
  let removed = 0;
  const hunkRe = /^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@.*$/gm;
  const matches = [...chunk.matchAll(hunkRe)];
  for (let i = 0; i < matches.length; i++) {
    const match = matches[i];
    const start = match.index ?? 0;
    const end = i + 1 < matches.length ? (matches[i + 1].index ?? chunk.length) : chunk.length;
    const header = match[0];
    let oldNo = Number(match[1]);
    let newNo = Number(match[2]);
    const body = chunk.slice(start + header.length, end);
    const lines: DiffLine[] = [];
    for (const rawLine of body.split("\n")) {
      if (rawLine === "" || rawLine.startsWith("diff --git") || rawLine.startsWith("index ")) continue;
      const prefix = rawLine[0];
      const text = rawLine.slice(1);
      if (prefix === "+") {
        lines.push({ kind: "add", text, oldNo: null, newNo: newNo++ });
        added += 1;
      } else if (prefix === "-") {
        lines.push({ kind: "del", text, oldNo: oldNo++, newNo: null });
        removed += 1;
      } else if (prefix === " ") {
        lines.push({ kind: "ctx", text, oldNo: oldNo++, newNo: newNo++ });
      }
    }
    hunks.push({ header, lines });
  }
  return { path, added, removed, binary, hunks };
}
