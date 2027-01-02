# Shared coding-agent skills

Maintain shared skill implementations, helpers and supporting files under
`.agents/skills/<skill-name>/`. Codex discovers these directly. Claude Code
uses the matching relative directory symlink under `.claude/skills/`. Edit
the canonical files rather than maintaining a second implementation.

Claude discovery requires Git to materialize symlinks. On Windows, use a WSL
checkout or enable `core.symlinks=true` with the necessary OS permissions. A
checkout that materializes a link as a plain text file will not expose that
skill to Claude automatically; the canonical skill files remain available.
