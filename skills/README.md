# Language skills

Drop a Markdown file or a folder containing `SKILL.md` into the language folder,
then refresh **Launch batch**. Each selected skill becomes its own run in a batch,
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
`.claude/skills/`, `.cursor/skills/`) before git init, and the run prompt
points at them.

## Automatic version tracking

At launch, the app records a SHA-256 `skillFingerprint` of the selected skill's
sanitized text and relative file paths, including supporting files in a skill
folder. It checks the fingerprint before execution and stops the attempt if the
inputs changed after it was queued. The fingerprint is available in the run's
execution provenance and JSON export. When comparing results, use the skill ID
and fingerprint together. Older runs without a fingerprint have an unknown
skill revision.

## Proposed Git import

Let users enter a Git repository URL and choose a discovered skill folder and its
language. Allow an optional branch, tag or commit. Resolve the default branch
when no ref is supplied. At batch launch, resolve the ref to a full commit SHA
and fetch that revision once into a private cache. Workers then install the
selected folder from the pinned snapshot, so all repetitions use the same files
even if the branch moves. A new batch can resolve the latest commit, and a rerun
can reuse the recorded commit.

Record the repository-relative skill path, full commit SHA, and content
fingerprint on each run. Include a sanitized source URL for public repositories
and an opaque source ID for repositories whose URL exposes private identifiers.
Keep the Git commit as source provenance and use the content fingerprint to
distinguish changes to the skill itself from unrelated commits elsewhere in the
repository. Use Git's existing authentication for private sources, and carry
forward only the selected skill files to the agent workspace. Git URL import is
planned.
