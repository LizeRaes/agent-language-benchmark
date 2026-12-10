# Language skills

Drop one Markdown file per skill into the language folder. Each selected skill
becomes its own run in a batch, next to a **Without a skill** baseline.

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
points at them. They show up as extra language columns: **Java**, **Java + skill**.
