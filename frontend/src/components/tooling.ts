export type Tool = { name: string; version: string };

export type McpServer = {
  name: string;
  displayName?: string;
  transport: "stdio" | "http" | "sse" | "jar";
  command: string;
  arguments: string;
  url: string;
  environment: string;
  tools: Tool[];
  jar?: string;
  port?: number;
  path?: string;
};

export type LanguageTooling = { jdkVersions: string[]; mcpServers: McpServer[]; tools: Tool[] };

export type ToolingOptions = {
  jdkVersions: string[];
  mcpServers: (Pick<McpServer, "name" | "displayName" | "tools" | "port"> & { connectable: boolean })[];
  tools: Tool[];
};

export function toolLabel(tool: Tool) {
  return `${tool.name} · ${tool.version}`;
}
