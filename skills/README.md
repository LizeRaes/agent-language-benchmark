# Language skills

Drop a Markdown file or a folder containing `SKILL.md` into the language folder.
The **Skills / MCP / Tools** page shows a local folder that survives deployments.
Use **Refresh skills** to see new files before opening **Launch batch**. Each selected skill becomes its own run in a batch,
next to a **Without a skill** baseline.

## Filenames

```
skills/<language>/<skill-id>.md
```

`<language>` is `java`, `python`, or `typescript`.

`<skill-id>` must be lowercase kebab-case: start with a letter, then letters,
digits, or hyphens. Examples:

```
skills/java/virtual-threads.md
skills/java/records-and-pattern-matching.md
```

A folder also works when the skill needs extra files:

```
skills/java/virtual-threads/SKILL.md
skills/java/virtual-threads/examples.md
```

Ignored: `README.md`, `.gitkeep`, and names that do not match the pattern.

## File contents

Optional YAML frontmatter sets the label shown in the UI (`Java + Virtual threads`):

```markdown
---
name: Virtual threads
description: Prefer virtual threads for blocking I/O in Java 21+.
---

# Virtual threads

Write the guidance the coding agent should follow.
```

Without frontmatter, the skill id is the label.

Selected skills are copied into the agent workspace (`.agents/skills/`,
`.claude/skills/`, `.cursor/skills/`) before git init. Codex receives a
`$skill-name` reference and the path to `SKILL.md` in its prompt. Use a
lowercase kebab-case frontmatter `name` for the Codex reference.

## Automatic version tracking

At launch, the app records a SHA-256 `skillFingerprint` of the selected skill's
sanitized text and relative file paths, including supporting files in a skill
folder. It checks the fingerprint before execution and stops the attempt if the
inputs changed after it was queued. The fingerprint is available in the run's
execution provenance and JSON export. When comparing results, use the skill ID
and fingerprint together. Older runs without a fingerprint have an unknown
skill revision.

## Import from Git

1. Open **Skills / MCP / Tools**, select the target language, and click **Configure new skill**.
2. Select **HTTPS** or **SSH** and paste the corresponding clone URL from your Git host. HTTPS uses your configured Git credential helper. SSH uses your existing SSH configuration and agent. It accepts both `git@git.example.com:team/repository.git` and `ssh://git@git.example.com:2222/team/repository.git`. [Git clone URL syntax](https://git-scm.com/docs/git-clone#_git_urls)
3. Enter a repository-relative Markdown file or the folder containing `SKILL.md`. Leave it blank to discover a root or single nested bundle. Use `.` to select a root-level bundle explicitly.
4. Optionally specify a branch, tag, or full commit hash. A blank ref uses the default branch.
5. If the repository supplies Codex command rules, review the file and enter its repository-relative `.rules` path. The benchmark copies it to the selected run’s `.codex/rules/` alongside its skill. Codex still applies its workspace trust and approval settings.
6. Click **Import Git skill**. The imported revision appears in the skill picker with a short hash. The run records the full commit, source ID, path and content fingerprint.

Git imports save automatically. Choose a skill in the dropdown to edit its display name, including for a local file. **Remove** takes the selected revision out of the picker and keeps its pinned bundle available for runs already referencing it. Reimport the same revision to restore it.

If Git reports an SSH error, try `git ls-remote` with the same clone URL in Terminal. If SSH asks you to trust a new host, verify its fingerprint with your Git service first. For a public-key error, check that the host has your public key and that your SSH agent has the matching key loaded. The dashboard runs SSH without interactive prompts. [OpenSSH client configuration](https://man.openbsd.org/ssh_config#BatchMode)

Click **Fetch latest** beside a Git skill to resolve its saved ref again. Each commit remains independently selectable, so a queued batch continues to use its original snapshot when the branch moves. The repository URL and downloaded bundle live in the private runtime directory. Exported provenance uses the source ID.

For the JDK modernization skill, choose **JDK modernization** in the Java skill dropdown. That entry fills the OraHub
clone URL and `.agents/skills/java-modernize-to-jdk` bundle path. Once the
import succeeds, use it with **Modernize a Java 8 meter report to JDK 21**.

## Skill usage metrics

Run details and comparison metrics report observed skill actions alongside
agent time and tokens for Codex runs with a selected skill. A successful shell
item that reads the bundle or runs one of its scripts provides evidence of
access. Codex may load a skill natively without emitting either event, so a
zero means no shell access was observed.
