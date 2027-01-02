![OIDF logo](https://gitlab.com/openid/conformance-suite/-/raw/master/src/main/resources/static/images/openid.png?ref_type=heads)

This is the OpenID Foundation conformance suite, which covers OpenID Connect,
FAPI1-Advanced, FAPI2, FAPI-CIBA and OpenID for Identity Assurance (ekyc).

The project is located at https://gitlab.com/openid/conformance-suite
and all issues / merge requests should be submitted there.

See the wiki for more info: https://gitlab.com/openid/conformance-suite/wikis/home

For user instructions for testing / certifying please see:

https://openid.net/certification/instructions/

To get started as a developer or running the conformance suite locally, see:

https://gitlab.com/openid/conformance-suite/wikis/Developers/Build-&-Run

For guidelines for submitting contributions, see:

https://gitlab.com/openid/conformance-suite/wikis/Developers/Contributing

OpenID Foundation would like to thank the follow people/organisations:

* OpenBanking Ltd, for donating the FAPI conformance suite that formed
the basis of this code

* Office of the National Coordinator for Health Information
Technology, for donating the prototype code that formed the basis of
the FAPI conformance suite and some further enhancements.

* Authlete, for providing ongoing access to test environments compliant with
OpenID Connect, FAPI-R, FAPI-RW, FAPI1, FAPI2, FAPI-CIBA, PAR and DPoP specifications.

* Authlete, for various contributions of code including additional
PAR and FAPI tests

* Kumar Jayanti, for contributing the initial PAR versions of the FAPI-RW tests

## Coding agents

`AGENTS.md` is the canonical project guidance for both Codex and Claude Code.
Use Claude Code 2.1.281 or later with native AGENTS.md support enabled. The
repository does not maintain `CLAUDE.md` import shims. In Claude's `/config`,
use the default Project instructions mode (`claude-md-or-agents-md`) when
no CLAUDE instructions are present. For personal repository instructions, use
`CLAUDE.local.md` (ignored by Git); ordinary `CLAUDE.md` files remain trackable.
A `CLAUDE.local.md`, `CLAUDE.md`, or `.claude/CLAUDE.md` in the working
directory or an ancestor suppresses native AGENTS.md loading in the default
mode. In that case select `claude-md-and-agents-md`. Check `/memory` to confirm
the applicable AGENTS.md files loaded; nested files may load only when the
agent opens files in those directories.

Codex reads AGENTS.md from the repository root down to its working directory
at startup. The root file itself exceeds the default 32 KiB instruction
budget; the tracked `.codex/config.toml` raises the budget to 131,072 bytes
in trusted checkouts. If project config is not loaded, explicitly read the
complete guidance rather than relying on the truncated context. Review the
project configuration before trusting a checkout.

The shared `openid-review` skill lives in `.agents/skills/openid-review/`.
Claude Code discovers it via the relative directory symlink at
`.claude/skills/openid-review`. Edit only the canonical skill. From a new checkout,
start a fresh session in the repository root:

- Codex: list skills with `/skills` and invoke `$openid-review origin/master`.
- Claude Code: invoke `/openid-review origin/master`.

Before editing or reviewing frontend files, explicitly read the applicable nested guidance
listed under Workflow Rules in the root AGENTS.md, even when starting at the
repository root. In nested working directories, verify that the root and local
guidance are loaded and the review skill is available exactly once. Use a
disposable branch with a documentation-only change for the smoke test; compare
review scope and severity grouping, not identical wording from the two models.

On Windows, Git must materialize directory symlinks (`core.symlinks=true` and
appropriate OS permissions, or a WSL checkout). If the link is a plain text
file instead of a directory link, Claude will not discover the shared skill.

Keep Claude-specific plugins in `.claude/settings.json` and Codex-specific
settings in `.codex/config.toml`; they are not interchangeable. The shared
`openid-review` workflow does not require the Claude plugin declarations.
Use `/plugin` to verify installation and enable only the plugins needed for
your workflow. Keep personal settings in the agent's own local configuration.
Other coding agents are not yet verified against this repository's layout.
