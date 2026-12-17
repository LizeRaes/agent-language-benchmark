# Local MCP server JARs

Put trusted executable JARs in this folder, next to `skills/`. JARs are ignored by Git.

Open **Skills / MCP / Tools** and choose the language. Choose the discovered JAR in the **MCP server** dropdown. You can edit its display name and configuration there. To register an existing server, select **Add an HTTP or HTTPS endpoint** in the same dropdown. Use port **8086** for MCP. The dashboard is on **8085**. The default endpoint path is **/mcp**. The configuration autosaves. Click **Start and test** once it is saved. In **Launch batch**, select Codex CLI and the server. Use **Without MCP** for a baseline batch.

The launcher passes the configured port through the JVM `server.port` property and the `SERVER_PORT` and `PORT` environment variables. It requests a loopback bind. If your JAR uses another convention, put one argument per line in **Arguments**, using `{port}` and `{host}` where needed. If its port is fixed, run it yourself and use **Streamable HTTP** with the actual loopback URL. A configured port must be free.

For `java-skills-http-0.2.0.jar`, put `{port}` on the first line of **Arguments**.
This build expects a positional port and defaults to 8080 without it. The
endpoint is `http://127.0.0.1:8086/mcp`. The JAR currently in the checkout
requires Java 28. To use a separate JDK for managed MCP processes, set
`ALB_MCP_JAVA` to the absolute path of its `bin/java` when starting the
dashboard. You can also launch it manually using a suitable JDK and select
**Streamable HTTP** in the dashboard.

For managed JARs serving the 2026-07-28 tools protocol, the dashboard checks
tool discovery and provides a loopback compatibility endpoint for Codex
versions that still use the MCP initialization handshake. Run provenance
records the original JAR, endpoint, and fingerprint.
